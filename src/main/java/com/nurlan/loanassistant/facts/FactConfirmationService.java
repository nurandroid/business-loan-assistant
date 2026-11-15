package com.nurlan.loanassistant.facts;

import com.fasterxml.jackson.databind.*;
import com.nurlan.loanassistant.application.ApplicationRepository;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import static com.nurlan.loanassistant.facts.FactAnswerService.error;

/** No provider, recovery or budget dependency: confirmation is one short atomic action. */
@Service
public class FactConfirmationService {
    private final JdbcTemplate jdbc;
    private final ApplicationRepository applications;
    private final FactAttemptRepository attempts;
    private final ObjectMapper json;
    private final FactConfirmationValidator validator=new FactConfirmationValidator();
    public FactConfirmationService(JdbcTemplate jdbc,ApplicationRepository applications,FactAttemptRepository attempts,ObjectMapper json) {
        this.jdbc=jdbc;this.applications=applications;this.attempts=attempts;this.json=json;
    }
    @Transactional
    public FactAnswerService.Saved confirm(UUID app,UUID attempt,UUID key,JsonNode body) {
        var request=validator.parse(body);
        var old=attempts.find(app,attempt);
        old.ifPresent(a->validator.references(request,json.valueToTree(a.facts())));
        var replay=replay(app,attempt,key,request.normalized());if(replay!=null)return replay;
        var current=applications.lock(app).orElseThrow(()->error(HttpStatus.NOT_FOUND,"APPLICATION_NOT_FOUND"));
        replay=replay(app,attempt,key,request.normalized());if(replay!=null)return replay;
        var a=attempts.find(app,attempt).orElseThrow(()->error(HttpStatus.NOT_FOUND,"FACT_ATTEMPT_NOT_FOUND"));
        if(current.dataVersion()!=request.version()||a.dataVersion()!=request.version())throw error(HttpStatus.CONFLICT,"DATA_VERSION_CONFLICT");
        if(!"DRAFT".equals(current.lifecycleStatus())||!"IDLE".equals(current.aiStatus()))throw error(HttpStatus.CONFLICT,"INVALID_APPLICATION_STATE");
        if(!"SUMMARY_READY".equals(a.state())||a.processedRounds()!=a.completedRounds()||a.facts()==null)throw error(HttpStatus.CONFLICT,"DIALOG_STATE_CONFLICT");
        var operations=jdbc.queryForList("SELECT operation_id FROM ai_extractions WHERE application_id=? AND attempt_id=? AND data_version=? AND expected_round=? AND status='SUCCEEDED' AND fact_result->'facts'=?::jsonb ORDER BY created_at DESC,operation_id DESC",app,attempt,a.dataVersion(),a.processedRounds(),encode(a.facts()));
        if(operations.isEmpty())throw error(HttpStatus.CONFLICT,"DIALOG_STATE_CONFLICT");
        var result=validator.reconcile(request,json.valueToTree(a.facts()),attempt);
        UUID id=UUID.randomUUID();var at=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class);
        String location="/api/applications/"+app+"/fact-attempts/"+attempt+"/confirmations/"+id;
        var output=json.createObjectNode().put("confirmationId",id.toString()).put("applicationId",app.toString()).put("attemptId",attempt.toString())
            .put("dataVersion",a.dataVersion()).put("processedRounds",a.processedRounds()).put("confirmedAt",at.toInstant().toString());
        output.set("facts",result.facts());String saved=encode(output);
        jdbc.update("""
            INSERT INTO fact_confirmations(confirmation_id,application_id,attempt_id,data_version,processed_rounds,
              operation_id,confirmed_at,actor,changed_facts,normalized_request,facts,idempotency_key,response_location,response_body)
            VALUES(?,?,?,?,?,?,?,'ENTREPRENEUR_DEMO',?::jsonb,?,?::jsonb,?,?,?)
            """,id,app,attempt,a.dataVersion(),a.processedRounds(),operations.getFirst().get("operation_id"),at,
            encode(result.changed()),request.normalized(),encode(result.facts()),key,location,saved);
        jdbc.update("UPDATE fact_attempts SET state='CONFIRMED' WHERE application_id=? AND attempt_id=?",app,attempt);
        return new FactAnswerService.Saved(201,location,saved);
    }
    private FactAnswerService.Saved replay(UUID app,UUID attempt,UUID key,String normalized) {
        var rows=jdbc.query("SELECT normalized_request,response_location,response_body FROM fact_confirmations c WHERE application_id=? AND attempt_id=? AND idempotency_key=? AND to_jsonb(c)->>'supersedes_confirmation_id' IS NULL",
            (r,n)->{if(!r.getString(1).equals(normalized))throw error(HttpStatus.CONFLICT,"IDEMPOTENCY_KEY_CONFLICT");return new FactAnswerService.Saved(201,r.getString(2),r.getString(3));},app,attempt,key);
        return rows.isEmpty()?null:rows.getFirst();
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public String get(UUID app,UUID attempt,UUID id) {
        applications.find(app).orElseThrow(()->error(HttpStatus.NOT_FOUND,"APPLICATION_NOT_FOUND"));
        attempts.find(app,attempt).orElseThrow(()->error(HttpStatus.NOT_FOUND,"FACT_ATTEMPT_NOT_FOUND"));
        return jdbc.query("SELECT response_body FROM fact_confirmations WHERE application_id=? AND attempt_id=? AND confirmation_id=?",(r,n)->r.getString(1),app,attempt,id)
            .stream().findFirst().orElseThrow(()->error(HttpStatus.NOT_FOUND,"FACT_CONFIRMATION_NOT_FOUND"));
    }
    private String encode(Object value) {try{return json.writeValueAsString(value);}catch(java.io.IOException e){throw new IllegalStateException("Cannot serialize confirmation",e);}}
}
