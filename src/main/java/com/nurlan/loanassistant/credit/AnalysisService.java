package com.nurlan.loanassistant.credit;
import com.fasterxml.jackson.databind.*;
import com.nurlan.loanassistant.ai.*;
import com.nurlan.loanassistant.application.*;
import com.nurlan.loanassistant.facts.FactAdvanceService;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AnalysisService {
    private final JdbcTemplate jdbc;private final ApplicationRepository applications;private final AiExtractionRepository operations;
    private final AnalysisRepository analyses;private final AnalysisFinalization finalization;private final FactAdvanceService recovery;
    private final ProviderSendLedger ledger;private final AnalysisAdapter adapter;private final LoanTerms active;private final LoanProductRegistry products;
    private final AnnuityCalculator calculator;private final ObjectMapper json;private final TransactionTemplate tx;private final String mode;
    public AnalysisService(JdbcTemplate jdbc,ApplicationRepository applications,AiExtractionRepository operations,
            AnalysisRepository analyses,AnalysisFinalization finalization,FactAdvanceService recovery,AnalysisAdapter adapter,
            LoanTerms active,LoanProductRegistry products,AnnuityCalculator calculator,ObjectMapper json,TransactionTemplate tx,
            @Value("${loan.ai.mode:DEMO}")String mode,ProviderSendLedger ledger) {
        this.ledger=ledger;
        this.jdbc=jdbc;this.applications=applications;this.operations=operations;this.analyses=analyses;this.finalization=finalization;
        this.recovery=recovery;this.adapter=adapter;this.active=active;this.products=products;this.calculator=calculator;this.json=json;this.tx=tx;this.mode=mode;
    }
    public record Request(int expectedDataVersion,UUID confirmationId,String expectedProductVersion) {}
    private record Prepared(UUID id,AnalysisInput input,AnalysisRepository.Saved replay) {}
    private void match(AnalysisOperation op,Request r) {
        if(op.dataVersion()!=r.expectedDataVersion() || !op.confirmationId().equals(r.confirmationId()) || !op.loanTerms().productVersion().equals(r.expectedProductVersion()))
            throw error(HttpStatus.CONFLICT,"IDEMPOTENCY_KEY_CONFLICT");
    }
    public AnalysisRepository.Saved start(UUID app,UUID key,Request r) {
        var replay=tx.execute(t->{operations.lockApplication(app);var prior=analyses.byKey(app,key);
            if(prior.isPresent()){match(prior.get(),r);if("RUNNING".equals(prior.get().status()))recovery.recoverLocked(app);return analyses.response(analyses.byKey(app,key).orElseThrow());}
            recovery.recoverLocked(app);return null;});
        if(replay!=null)return replay;
        Prepared prepared=null;
        for(int i=0;i<3;i++) {
            prepared=tx.execute(t->prepare(app,key,r));if(prepared!=null)break;
            tx.executeWithoutResult(t->{operations.lockApplication(app);recovery.recoverLocked(app);});
        }
        if(prepared==null)throw error(HttpStatus.CONFLICT,"OPERATION_IN_PROGRESS");
        if(prepared.replay()!=null)return prepared.replay();
        AnalysisReport report=null;ExtractionMetadata usage=null;String failure=null;
        try {var in=prepared.input();java.util.function.Supplier<AnalysisResult> call=()->adapter.analyze(in);
            var result="REAL".equals(mode)?ProviderSends.bind(ledger.recorder(prepared.id()),call):call.get();usage=result.metadata();report=AnalysisResponseValidator.check(result.report(),prepared.input(),usage);}
        catch(DemoAnalysisAdapter.Unsupported e){failure="DEMO_UNSUPPORTED_INPUT";}
        catch(ExtractionException e){failure=e.kind().name();usage=e.metadata();}
        catch(RuntimeException e){failure="CONFIGURATION";}
        var op=prepared.id();var value=report;var metadata=usage;var code=failure;
        return tx.execute(t->{operations.lockApplication(app);return finalization.finishLocked(app,op,value,code,metadata);});
    }
    private Prepared prepare(UUID app,UUID key,Request r) {
        operations.lockApplication(app);var old=analyses.byKey(app,key);
        if(old.isPresent()) {match(old.get(),r);if("RUNNING".equals(old.get().status())&&operations.expired(old.get().operationId()))return null;
            return new Prepared(null,null,analyses.response(old.get()));}
        var current=applications.find(app).orElseThrow();
        var rows=jdbc.queryForList("SELECT response_body FROM fact_confirmations WHERE application_id=? AND confirmation_id=?",app,r.confirmationId());
        if(rows.isEmpty())throw error(HttpStatus.NOT_FOUND,"FACT_CONFIRMATION_NOT_FOUND");
        JsonNode c;try{c=json.readTree((String)rows.getFirst().get("response_body"));}catch(java.io.IOException e){throw new IllegalStateException(e);}
        if(current.dataVersion()!=r.expectedDataVersion() || c.path("dataVersion").asInt()!=r.expectedDataVersion())throw error(HttpStatus.CONFLICT,"DATA_VERSION_CONFLICT");
        if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM fact_confirmations c WHERE to_jsonb(c)->>'supersedes_confirmation_id'=?::text)",Boolean.class,r.confirmationId())))throw error(HttpStatus.CONFLICT,"CONFIRMATION_SUPERSEDED");
        if(!active.productVersion().equals(r.expectedProductVersion()))throw error(HttpStatus.CONFLICT,"PRODUCT_VERSION_CONFLICT");
        var running=operations.running(app);if(running.isPresent()){if(operations.expired(running.get().operationId()))return null;throw error(HttpStatus.CONFLICT,"OPERATION_IN_PROGRESS");}
        if(!"DRAFT".equals(current.lifecycleStatus())||!"IDLE".equals(current.aiStatus()))throw error(HttpStatus.CONFLICT,"INVALID_APPLICATION_STATE");
        if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM ai_extractions WHERE confirmation_id=? AND product_version=? AND status='SUCCEEDED' AND purpose='CREDIT_ANALYSIS')",Boolean.class,r.confirmationId(),r.expectedProductVersion())))throw error(HttpStatus.CONFLICT,"ANALYSIS_ALREADY_COMPLETED");
        var terms=products.get(active.productVersion());var version=applications.findVersion(app,r.expectedDataVersion()).orElseThrow();
        var plan=calculator.calculate(version.requestedAmount(),version.termMonths(),terms);
        boolean real="REAL".equals(mode);
        var input=new AnalysisInput(version.request(),new AnalysisInput.Confirmation(r.confirmationId(),UUID.fromString(c.path("attemptId").asText()),r.expectedDataVersion(),c.path("processedRounds").asInt(),c.path("confirmedAt").asText(),c.get("facts")),terms,plan);
        if(!real && !adapter.supports(input))throw error(HttpStatus.CONFLICT,"DEMO_UNSUPPORTED_INPUT");
        if(real && operations.lockBudget().subtract(operations.usedBudget()).compareTo(FactAdvanceService.RESERVE_USD)<0)throw error(HttpStatus.CONFLICT,"AI_BUDGET_EXCEEDED");
        UUID op=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO ai_extractions(operation_id,application_id,data_version,idempotency_key,purpose,confirmation_id,product_version,repayment_plan,
              mode,status,accounting_status,reserved_usd,pricing_version,input_usd_per_million,output_usd_per_million,model,instruction_version,schema_version,sends)
            VALUES(?,?,?,?,'CREDIT_ANALYSIS',?,?,?::jsonb,?,'RUNNING',?,?,?,?,?,?,'v1',?,0)
            """,op,app,r.expectedDataVersion(),key,r.confirmationId(),terms.productVersion(),analyses.encode(plan),mode,
            real?"RESERVED":"NOT_APPLICABLE",real?FactAdvanceService.RESERVE_USD:null,real?"gpt-5.4-mini-analysis-2026-11-15":null,
            real?new BigDecimal("0.75"):null,real?new BigDecimal("4.50"):null,real?OpenAiMonthlyRevenueExtractor.MODEL:null,
            real?com.nurlan.loanassistant.ai.OpenAiAnalysisAdapter.SCHEMA_VERSION:"v1");
        jdbc.update("UPDATE application_drafts SET ai_status='RUNNING' WHERE id=?",app);
        return new Prepared(op,input,null);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public List<AnalysisOperation> list(UUID app){exists(app);return analyses.list(app);}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public AnalysisOperation get(UUID app,UUID op){exists(app);return analyses.get(app,op).orElseThrow(()->error(HttpStatus.NOT_FOUND,"ANALYSIS_NOT_FOUND"));}
    private void exists(UUID app){applications.find(app).orElseThrow(()->error(HttpStatus.NOT_FOUND,"APPLICATION_NOT_FOUND"));}
    static ApiException error(HttpStatus status,String code){return new ApiException(status,code,"Analysis request cannot be completed");}
}
