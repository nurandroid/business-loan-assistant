package com.nurlan.loanassistant.facts;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nurlan.loanassistant.ai.*;
import com.nurlan.loanassistant.application.ApplicationRepository;
import java.math.*;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import static com.nurlan.loanassistant.facts.FactAnswerService.error;

/** Short application/budget transactions surround one synchronous, lock-free adapter call. */
@Service
public class FactAdvanceService {
    public static final BigDecimal RESERVE_USD=new BigDecimal("0.894912");
    static final org.slf4j.Logger DIAGNOSTICS=org.slf4j.LoggerFactory.getLogger(FactAdvanceService.class);
    private final JdbcTemplate jdbc;
    private final ApplicationRepository applications;
    private final FactAttemptRepository attempts;
    private final AiExtractionRepository operations;
    private final FactDialogueAdapter adapter;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final String mode;
    private final com.nurlan.loanassistant.credit.AnalysisFinalization analysisFinalization;
    private final ProviderSendLedger ledger;
    public FactAdvanceService(JdbcTemplate jdbc,ApplicationRepository applications,FactAttemptRepository attempts,
            AiExtractionRepository operations,FactDialogueAdapter adapter,ObjectMapper json,TransactionTemplate tx,
            @Value("${loan.ai.mode:DEMO}") String mode, com.nurlan.loanassistant.credit.AnalysisFinalization analysisFinalization, ProviderSendLedger ledger) {
        this.analysisFinalization=analysisFinalization;this.ledger=ledger;
        this.jdbc=jdbc;this.applications=applications;this.attempts=attempts;this.operations=operations;
        this.adapter=adapter;this.json=json;this.tx=tx;this.mode=mode;
        if(!Set.of("DEMO","REAL").contains(mode)) throw new IllegalArgumentException("Invalid AI mode");
    }
    private record Prepared(UUID operation,FactDialogueInput input,FactAnswerService.Saved replay) {}
    public FactAnswerService.Saved advance(UUID app,UUID attempt,UUID key,int version) {
        // Recovery commits even when the following version/state/budget checks fail.
        var replay=tx.execute(t -> {
            operations.lockApplication(app);checkKey(app,attempt,key,version);
            var rows=jdbc.queryForList("SELECT operation_id FROM fact_advance_keys WHERE application_id=? AND attempt_id=? AND idempotency_key=?",app,attempt,key);
            if(!rows.isEmpty()) {
                UUID op=(UUID)rows.getFirst().get("operation_id");
                if(running(op)) recoverLocked(app);
                return response(app,attempt,op);
            }
            recoverLocked(app);return null;
        });
        if(replay!=null) return replay;
        Prepared prepared=null;
        for(int i=0;i<3;i++) {
            prepared=tx.execute(t -> prepare(app,attempt,key,version));
            if(prepared!=null) break;
            tx.executeWithoutResult(t -> {operations.lockApplication(app);recoverLocked(app);});
        }
        if(prepared==null) throw error(HttpStatus.CONFLICT,"OPERATION_IN_PROGRESS");
        if(prepared.replay()!=null) return prepared.replay();
        FactDialogueResult result=null; String failure=null; ExtractionMetadata metadata=null;
        try {
            var input=prepared.input();
            Supplier<FactDialogueResult> call=() -> adapter.process(input);
            result=("REAL".equals(mode)?ProviderSends.bind(ledger.recorder(prepared.operation()),call):call.get()).validated(input);
            metadata=result.metadata();
        }
        catch(ExtractionException ex) {
            failure=ex.kind().name();metadata=ex.metadata();
            if(ex.kind()==ExtractionException.Kind.INVALID_RESPONSE) diagnose(prepared.operation(),ex.reason());
        }
        catch(RuntimeException ex) {failure="CONFIGURATION";}
        var pinned=prepared; var value=result;var code=failure;var usage=metadata;
        return tx.execute(t -> finish(app,attempt,pinned.operation(),pinned.input(),value,code,usage));
    }
    /**
     * Internal fixed event for a new dialogue INVALID_RESPONSE: server-generated operation id and an allowlisted
     * reason only. Never raw input, model output, exception text, cause or metadata. Not public API, not persisted;
     * uninstrumented failures carry UNCLASSIFIED. Replays return before this point and never emit it.
     */
    private static void diagnose(UUID operation,DialogueValidationReason reason) {
        try {DIAGNOSTICS.warn("fact_dialogue_invalid_response operation={} reason={}",operation,reason==null?DialogueValidationReason.UNCLASSIFIED:reason);}
        catch(RuntimeException ignored) {/* diagnostics must never change the operation outcome */}
    }
    private void checkKey(UUID app,UUID attempt,UUID key,int version) {
        var values=jdbc.queryForList("SELECT request_fingerprint FROM fact_advance_keys WHERE application_id=? AND attempt_id=? AND idempotency_key=?",app,attempt,key);
        if(!values.isEmpty() && !Integer.toString(version).equals(values.getFirst().get("request_fingerprint")))
            throw error(HttpStatus.CONFLICT,"IDEMPOTENCY_KEY_CONFLICT");
    }
    private Prepared prepare(UUID app,UUID attempt,UUID key,int version) {
        operations.lockApplication(app);checkKey(app,attempt,key,version);
        var saved=jdbc.queryForList("SELECT operation_id FROM fact_advance_keys WHERE application_id=? AND attempt_id=? AND idempotency_key=?",app,attempt,key);
        if(!saved.isEmpty()) {
            UUID op=(UUID)saved.getFirst().get("operation_id");
            if(operations.expired(op) && running(op)) return null;
            return new Prepared(null,null,response(app,attempt,op));
        }
        var current=applications.find(app).orElseThrow();
        var a=attempts.find(app,attempt).orElseThrow(() -> error(HttpStatus.NOT_FOUND,"FACT_ATTEMPT_NOT_FOUND"));
        if(current.dataVersion()!=version || a.dataVersion()!=version) throw error(HttpStatus.CONFLICT,"DATA_VERSION_CONFLICT");
        if(!"COLLECTING".equals(a.state())) throw error(HttpStatus.CONFLICT,"DIALOG_STATE_CONFLICT");
        var active=jdbc.queryForList("SELECT operation_id FROM ai_extractions WHERE application_id=? AND status='RUNNING'",app);
        if(!active.isEmpty()) {
            if(operations.expired((UUID)active.getFirst().get("operation_id"))) return null;
            throw error(HttpStatus.CONFLICT,"OPERATION_IN_PROGRESS");
        }
        if(!"DRAFT".equals(current.lifecycleStatus()) || !"IDLE".equals(current.aiStatus())) throw error(HttpStatus.CONFLICT,"INVALID_APPLICATION_STATE");
        boolean real="REAL".equals(mode);
        if(real && operations.lockBudget().subtract(operations.usedBudget()).compareTo(RESERVE_USD)<0)
            throw error(HttpStatus.CONFLICT,"AI_BUDGET_EXCEEDED");
        var history=a.dialogue().stream().filter(d -> d.answer()!=null).map(d -> new FactDialogueInput.Round(d.question().round(),d.question().text(),d.answer().text())).toList();
        // Topic storage (V12) selects the facts-only provider contract; an older schema keeps the original one.
        var contract=topicStorageAvailable()?FactDialogueContract.FACTS_ONLY:FactDialogueContract.QUESTION_AND_READINESS;
        var input=new FactDialogueInput(attempt,version,applications.findVersion(app,version).orElseThrow().businessDescription(),a.completedRounds(),history,contract);
        UUID op=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO ai_extractions(operation_id,application_id,data_version,idempotency_key,purpose,attempt_id,expected_round,
              mode,status,accounting_status,reserved_usd,pricing_version,input_usd_per_million,output_usd_per_million,
              model,instruction_version,schema_version,sends)
            VALUES(?,?,?,?,?,?,?,?,'RUNNING',?,?,?,?,?,?, ?,?,0)
            """,op,app,version,key,a.completedRounds()==0?"BUSINESS_FACTS_EXTRACTION":"CLARIFICATION_QUESTION",attempt,a.completedRounds(),mode,
            real?"RESERVED":"NOT_APPLICABLE",real?RESERVE_USD:null,real?"gpt-5.4-mini-dialogue-2026-11-14":null,
            real?new BigDecimal("0.75"):null,real?new BigDecimal("4.50"):null,real?OpenAiFactDialogueAdapter.MODEL:null,
            real?contract.instructionVersion():"v1",real?contract.schemaVersion():"v1");
        jdbc.update("INSERT INTO fact_advance_keys VALUES(?,?,?,?,?)",app,attempt,key,Integer.toString(version),op);
        jdbc.update("UPDATE application_drafts SET ai_status='RUNNING' WHERE id=?",app);
        return new Prepared(op,input,null);
    }
    private boolean running(UUID op) {return "RUNNING".equals(jdbc.queryForObject("SELECT status FROM ai_extractions WHERE operation_id=?",String.class,op));}
    /** Caller owns application lock. Does not touch a newer operation or publish a result. */
    public void recoverLocked(UUID app) {
        var rows=jdbc.queryForList("SELECT * FROM ai_extractions WHERE application_id=? AND status='RUNNING'",app);
        if(rows.isEmpty()) return;
        var row=rows.getFirst();UUID op=(UUID)row.get("operation_id");
        if(!operations.expired(op)) return;
        if("CREDIT_ANALYSIS".equals(row.get("purpose"))) {analysisFinalization.recoverLocked(app);return;}
        if(row.get("attempt_id")==null) {
            if("REAL".equals(row.get("mode"))) operations.lockBudget();
            operations.finish(app,op,"FAILED",null,new AiExtractionOperation.Error("PROCESSING_INTERRUPTED","Processing was interrupted"),null,
                "REAL".equals(row.get("mode"))?"UNKNOWN":"NOT_APPLICABLE",null,true);
            return;
        }
        if("REAL".equals(row.get("mode"))) operations.lockBudget();
        int changed=jdbc.update("""
            UPDATE ai_extractions SET status='FAILED',completed_at=clock_timestamp(),error_code='PROCESSING_INTERRUPTED',
            error_message='Processing was interrupted',accounting_status=CASE WHEN mode='REAL' THEN 'UNKNOWN' ELSE 'NOT_APPLICABLE' END,
            estimated_usd=NULL,sends=NULL WHERE operation_id=? AND status='RUNNING' AND clock_timestamp()>=created_at+interval '60 seconds'
            """,op);
        if(changed==1) {jdbc.update("UPDATE application_drafts SET ai_status='IDLE' WHERE id=?",app);saveResponse(app,(UUID)row.get("attempt_id"),op);}
    }
    private FactAnswerService.Saved finish(UUID app,UUID attempt,UUID op,FactDialogueInput input,FactDialogueResult value,String failure,ExtractionMetadata usage) {
        operations.lockApplication(app);
        if(!running(op)) return response(app,attempt,op);
        if(operations.expired(op)) {recoverLocked(app);return response(app,attempt,op);}
        var current=applications.find(app).orElseThrow();var a=attempts.find(app,attempt).orElseThrow();
        if(current.dataVersion()!=input.dataVersion() || a.dataVersion()!=input.dataVersion() || !"COLLECTING".equals(a.state()) || a.completedRounds()!=input.expectedRound())
            failure="PROCESSING_INTERRUPTED";
        boolean real="REAL".equals(mode);String accounting=real?"UNKNOWN":"NOT_APPLICABLE";BigDecimal estimate=null;
        if(real) {
            operations.lockBudget();
            var rates=jdbc.queryForMap("SELECT input_usd_per_million,output_usd_per_million,reserved_usd FROM ai_extractions WHERE operation_id=?",op);
            var settled=ProviderSendLedger.settle(ledger.sends(op),usage,(BigDecimal)rates.get("input_usd_per_million"),
                (BigDecimal)rates.get("output_usd_per_million"),(BigDecimal)rates.get("reserved_usd"));
            accounting=settled.accountingStatus();estimate=settled.estimatedUsd();
            usage=ProviderSendLedger.persisted(usage,settled);
        }
        boolean success=failure==null && value!=null;
        ClarificationPlanner.Plan plan=null;
        if(success && input.contract()==FactDialogueContract.FACTS_ONLY) {
            // The backend, not the model, decides the next topic or the summary; only the facts are the model's proposal.
            var asked=jdbc.queryForList("SELECT topic FROM fact_questions WHERE application_id=? AND attempt_id=?",String.class,app,attempt);
            plan=ClarificationPlanner.plan(value.result().facts(),asked,input.expectedRound());
            value=new FactDialogueResult(new FactModelResult(value.result().facts(),
                plan.summaryReady()?null:new FactModelResult.Question(plan.text()),
                plan.summaryReady() && ClarificationPlanner.summarySufficient(value.result().facts())),value.metadata());
        }
        int changed=jdbc.update("""
            UPDATE ai_extractions SET status=?,completed_at=clock_timestamp(),fact_result=?::jsonb,error_code=?,error_message=?,
              sends=?,input_tokens=?,output_tokens=?,duration_millis=?,accounting_status=?,estimated_usd=?
            WHERE operation_id=? AND application_id=? AND attempt_id=? AND expected_round=? AND data_version=?
              AND status='RUNNING' AND clock_timestamp()<created_at+interval '60 seconds'
            """,success?"SUCCEEDED":"FAILED",success?encode(value.result()):null,success?null:(failure==null?"INVALID_RESPONSE":failure),
            success?null:"Fact processing failed",usage==null || usage.sends()<0 || usage.sends()>2?null:usage.sends(),
            usage==null || usage.inputTokens()==null || usage.inputTokens()<0?null:usage.inputTokens(),
            usage==null || usage.outputTokens()==null || usage.outputTokens()<0?null:usage.outputTokens(),
            usage==null || usage.duration()==null || usage.duration().isNegative()?null:usage.duration().toMillis(),accounting,estimate,op,app,attempt,input.expectedRound(),input.dataVersion());
        if(changed==0) {recoverLocked(app);return response(app,attempt,op);}
        if(success) {
            boolean summary=plan==null?(input.expectedRound()>=ClarificationPlanner.MAX_ROUNDS || value.result().sufficient()):plan.summaryReady();
            jdbc.update("UPDATE fact_attempts SET facts=?::jsonb,processed_rounds=?,state=? WHERE application_id=? AND attempt_id=?",encode(value.result().facts()),input.expectedRound(),summary?"SUMMARY_READY":"AWAITING_ANSWER",app,attempt);
            if(!summary) {
                if(plan==null) jdbc.update("INSERT INTO fact_questions(application_id,attempt_id,round,question_id,question,operation_id) VALUES(?,?,?,?,?,?)",app,attempt,input.expectedRound()+1,UUID.randomUUID(),value.result().question().text(),op);
                else jdbc.update("INSERT INTO fact_questions(application_id,attempt_id,round,question_id,question,operation_id,topic) VALUES(?,?,?,?,?,?,?)",app,attempt,input.expectedRound()+1,UUID.randomUUID(),plan.text(),op,plan.topic().name());
            }
        }
        jdbc.update("UPDATE application_drafts SET ai_status='IDLE' WHERE id=?",app);
        return saveResponse(app,attempt,op);
    }
    /** Keep the pre-V12 service usable while an upgrade test exercises the old schema. */
    private boolean topicStorageAvailable() {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM information_schema.columns
              WHERE table_schema=current_schema() AND table_name='fact_questions' AND column_name='topic')
            """,Boolean.class));
    }
    private String encode(Object value) {try{return json.writeValueAsString(value);}catch(java.io.IOException e){throw new IllegalStateException("Cannot serialize fact result",e);}}
    private FactAnswerService.Saved saveResponse(UUID app,UUID attempt,UUID op) {
        String location="/api/applications/"+app+"/fact-attempts/"+attempt;
        String body=encode(attempts.find(app,attempt).orElseThrow());
        jdbc.update("INSERT INTO fact_advance_results VALUES(?,201,?,?)",op,location,body);
        return new FactAnswerService.Saved(201,location,body);
    }
    private FactAnswerService.Saved response(UUID app,UUID attempt,UUID op) {
        var saved=jdbc.query("SELECT * FROM fact_advance_results WHERE operation_id=?",(r,i)->new FactAnswerService.Saved(201,r.getString("response_location"),r.getString("response_body")),op);
        return saved.isEmpty()?new FactAnswerService.Saved(202,"/api/applications/"+app+"/fact-attempts/"+attempt,encode(attempts.find(app,attempt).orElseThrow())):saved.getFirst();
    }
}
