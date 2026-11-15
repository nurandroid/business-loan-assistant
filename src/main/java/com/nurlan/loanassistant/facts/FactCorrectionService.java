package com.nurlan.loanassistant.facts;

import com.fasterxml.jackson.databind.*;
import com.nurlan.loanassistant.application.*;
import com.nurlan.loanassistant.credit.AnalysisCapability;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import static com.nurlan.loanassistant.facts.FactAnswerService.error;

/** FACT_CORRECTION keys are application-wide and exist only with a committed node. */
@Service
public class FactCorrectionService {
    private final JdbcTemplate jdbc;
    private final ApplicationRepository applications;
    private final FactAttemptRepository attempts;
    private final FactConfirmationRepository confirmations;
    private final AnalysisCapability capability;
    private final ObjectMapper json;
    private final FactConfirmationValidator validator=new FactConfirmationValidator();
    public FactCorrectionService(JdbcTemplate jdbc,ApplicationRepository applications,FactAttemptRepository attempts,
            FactConfirmationRepository confirmations,AnalysisCapability capability,ObjectMapper json) {
        this.jdbc=jdbc;this.applications=applications;this.attempts=attempts;this.confirmations=confirmations;this.capability=capability;this.json=json;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public FactAnswerService.Saved correct(UUID app,UUID attempt,UUID baseId,UUID key,JsonNode body) {
        var r=validator.parseCorrection(body);
        var immutable=confirmations.find(app,attempt,baseId);immutable.ifPresent(c->validator.references(r,c.facts()));
        String identity=attempt+"/"+baseId+"/"+r.normalized();
        var replay=replay(app,key,identity);if(replay!=null)return replay;
        var current=applications.lock(app).orElseThrow(()->error(HttpStatus.NOT_FOUND,"APPLICATION_NOT_FOUND"));
        replay=replay(app,key,identity);if(replay!=null)return replay;
        var base=immutable.orElseGet(()->base(app,attempt,baseId));
        live(current,base,r.version());
        var result=validator.correct(r,base.facts(),attempt);
        if(result.changed().isEmpty())throw error(HttpStatus.CONFLICT,"NO_FACT_CHANGES");
        UUID id=UUID.randomUUID();var at=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class);
        String location="/api/applications/"+app+"/fact-attempts/"+attempt+"/confirmations/"+id;
        var output=json.createObjectNode().put("confirmationId",id.toString()).put("applicationId",app.toString())
            .put("attemptId",attempt.toString()).put("dataVersion",base.dataVersion()).put("processedRounds",base.rounds())
            .put("confirmedAt",at.toInstant().toString()).put("supersedesConfirmationId",baseId.toString());
        output.set("facts",result.facts());String saved=encode(output);
        jdbc.update("""
            INSERT INTO fact_confirmations(confirmation_id,application_id,attempt_id,data_version,processed_rounds,operation_id,
              confirmed_at,actor,changed_facts,normalized_request,facts,idempotency_key,response_location,response_body,supersedes_confirmation_id)
            VALUES(?,?,?,?,?,?,?,'ENTREPRENEUR_DEMO',?::jsonb,?,?::jsonb,?,?,?,?)
            """,id,app,attempt,base.dataVersion(),base.rounds(),base.operationId(),at,encode(result.changed()),identity,
            encode(result.facts()),key,location,saved,baseId);
        return new FactAnswerService.Saved(201,location,saved);
    }
    public record Preview(UUID baseConfirmationId,List<String> changedFacts,boolean hasChanges,AnalysisCapability.Capability analysisCapability) {}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Preview preview(UUID app,UUID attempt,UUID baseId,JsonNode body) {
        var r=validator.parseCorrection(body);var base=base(app,attempt,baseId);
        var result=validator.correct(r,base.facts(),attempt);
        live(applications.find(app).orElseThrow(),base,r.version());
        return new Preview(baseId,result.changed(),!result.changed().isEmpty(),capability.check(app,attempt,base.dataVersion(),base.rounds(),result.facts()));
    }
    private void live(ApplicationDraft current,FactConfirmationRepository.Snapshot base,int expected) {
        if(current.dataVersion()!=expected||base.dataVersion()!=expected)throw error(HttpStatus.CONFLICT,"DATA_VERSION_CONFLICT");
        if(confirmations.superseded(base.id()))throw error(HttpStatus.CONFLICT,"CONFIRMATION_SUPERSEDED");
        if(!"DRAFT".equals(current.lifecycleStatus()))throw error(HttpStatus.CONFLICT,"INVALID_APPLICATION_STATE");
        // RUNNING is deliberately permitted. No recovery or budget interaction.
    }
    private FactConfirmationRepository.Snapshot base(UUID app,UUID attempt,UUID id) {
        applications.find(app).orElseThrow(()->error(HttpStatus.NOT_FOUND,"APPLICATION_NOT_FOUND"));
        attempts.find(app,attempt).orElseThrow(()->error(HttpStatus.NOT_FOUND,"FACT_ATTEMPT_NOT_FOUND"));
        return confirmations.find(app,attempt,id).orElseThrow(()->error(HttpStatus.NOT_FOUND,"FACT_CONFIRMATION_NOT_FOUND"));
    }
    private FactAnswerService.Saved replay(UUID app,UUID key,String identity) {
        var rows=jdbc.query("""
            SELECT normalized_request,response_status,response_location,response_body FROM fact_confirmations
            WHERE application_id=? AND idempotency_key=? AND supersedes_confirmation_id IS NOT NULL
            """,(r,n)->{if(!identity.equals(r.getString(1)))throw error(HttpStatus.CONFLICT,"IDEMPOTENCY_KEY_CONFLICT");
                return new FactAnswerService.Saved(r.getInt(2),r.getString(3),r.getString(4));},app,key);
        return rows.isEmpty()?null:rows.getFirst();
    }
    private String encode(Object o){try{return json.writeValueAsString(o);}catch(java.io.IOException e){throw new IllegalStateException("Cannot serialize correction",e);}}
}
