package com.nurlan.loanassistant.credit;
import com.nurlan.loanassistant.ai.*;
import java.math.*;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Caller holds application lock. Budget is locked before updating the operation. */
@Service
public class AnalysisFinalization {
    private final JdbcTemplate jdbc;
    private final AiExtractionRepository operations;
    private final AnalysisRepository analyses;
    public AnalysisFinalization(JdbcTemplate jdbc,AiExtractionRepository operations,AnalysisRepository analyses) {
        this.jdbc=jdbc;this.operations=operations;this.analyses=analyses;
    }
    public void recoverLocked(UUID app) {
        var running=operations.running(app);
        if(running.isPresent() && "CREDIT_ANALYSIS".equals(running.get().purpose()) && operations.expired(running.get().operationId()))
            finishLocked(app,running.get().operationId(),null,"PROCESSING_INTERRUPTED",null);
    }
    public AnalysisRepository.Saved finishLocked(UUID app,UUID id,AnalysisReport report,String failure,ExtractionMetadata usage) {
        var op=analyses.get(app,id).orElseThrow();
        if(!"RUNNING".equals(op.status()))return analyses.response(op);
        boolean expired=operations.expired(id);
        if(expired){failure="PROCESSING_INTERRUPTED";report=null;usage=null;}
        if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT d.data_version=o.data_version AND c.data_version=o.data_version FROM ai_extractions o JOIN application_drafts d ON d.id=o.application_id JOIN fact_confirmations c ON c.confirmation_id=o.confirmation_id AND c.application_id=o.application_id WHERE o.operation_id=?",Boolean.class,id))) {
            failure="PROCESSING_INTERRUPTED";report=null;
        }
        boolean real="REAL".equals(op.mode());String accounting=real?"UNKNOWN":"NOT_APPLICABLE";BigDecimal estimate=null;
        if(real) {
            operations.lockBudget();
            if(usage!=null && usage.sends()==0){accounting="SETTLED";estimate=BigDecimal.ZERO.setScale(6);}
            else if(usage!=null && usage.sends()==1 && usage.inputTokens()!=null && usage.outputTokens()!=null
                    && usage.inputTokens()>=0 && usage.inputTokens()<=400000 && usage.outputTokens()>=0 && usage.outputTokens()<=32768) {
                estimate=BigDecimal.valueOf(usage.inputTokens()).multiply(op.cost().inputUsdPerMillion())
                    .add(BigDecimal.valueOf(usage.outputTokens()).multiply(op.cost().outputUsdPerMillion()))
                    .divide(new BigDecimal("1000000"),6,RoundingMode.CEILING);accounting="SETTLED";
            }
        }
        boolean success=failure==null && report!=null;
        int changed=jdbc.update("""
            UPDATE ai_extractions SET status=?,completed_at=clock_timestamp(),analysis_result=?::jsonb,
              error_code=?,error_message=?,sends=?,input_tokens=?,output_tokens=?,duration_millis=?,accounting_status=?,estimated_usd=?
            WHERE operation_id=? AND application_id=? AND confirmation_id=? AND product_version=? AND data_version=?
              AND status='RUNNING' AND (CASE WHEN ? THEN clock_timestamp()>=created_at+interval '60 seconds'
                                      ELSE clock_timestamp()<created_at+interval '60 seconds' END)
            """,success?"SUCCEEDED":"FAILED",success?analyses.encode(report):null,success?null:failure==null?"INVALID_RESPONSE":failure,
            success?null:"Credit analysis failed",usage==null||usage.sends()<0||usage.sends()>2?null:usage.sends(),
            usage==null||usage.inputTokens()==null||usage.inputTokens()<0?null:usage.inputTokens(),
            usage==null||usage.outputTokens()==null||usage.outputTokens()<0?null:usage.outputTokens(),
            usage==null||usage.duration()==null||usage.duration().isNegative()?null:usage.duration().toMillis(),accounting,estimate,
            id,app,op.confirmationId(),op.loanTerms().productVersion(),op.dataVersion(),expired);
        if(changed==0){recoverLocked(app);return analyses.response(analyses.get(app,id).orElseThrow());}
        jdbc.update("UPDATE application_drafts SET ai_status='IDLE' WHERE id=?",app);
        return analyses.save(analyses.get(app,id).orElseThrow());
    }
}
