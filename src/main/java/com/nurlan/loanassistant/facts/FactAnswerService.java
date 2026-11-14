package com.nurlan.loanassistant.facts;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nurlan.loanassistant.application.ApiException;
import com.nurlan.loanassistant.application.ApplicationRepository;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Accepting an answer never starts provider work. All writes share the application lock. */
@Service
public class FactAnswerService {
    private final JdbcTemplate jdbc;
    private final FactAttemptRepository attempts;
    private final ApplicationRepository applications;
    private final ObjectMapper json;
    public FactAnswerService(JdbcTemplate jdbc, FactAttemptRepository attempts,
            ApplicationRepository applications, ObjectMapper json) {
        this.jdbc=jdbc; this.attempts=attempts; this.applications=applications; this.json=json;
    }
    public record Saved(int status, String location, String body) {}
    @Transactional
    public Saved answer(UUID app, UUID attemptId, UUID key, int round, UUID questionId, String original) {
        String normalized=FactAnswerValidator.normalize(original);
        String fingerprint=round+":"+questionId+":"+normalized;
        var replay=replay(app,attemptId,key,fingerprint);
        if(replay!=null) return replay;
        var current=applications.lock(app).orElseThrow(() -> error(HttpStatus.NOT_FOUND,"APPLICATION_NOT_FOUND"));
        replay=replay(app,attemptId,key,fingerprint);
        if(replay!=null) return replay;
        var attempt=attempts.find(app,attemptId).orElseThrow(() -> error(HttpStatus.NOT_FOUND,"FACT_ATTEMPT_NOT_FOUND"));
        if(current.dataVersion()!=attempt.dataVersion() || !"AWAITING_ANSWER".equals(attempt.state())
                || round!=attempt.completedRounds()+1 || !"IDLE".equals(current.aiStatus()))
            throw error(HttpStatus.CONFLICT,"DIALOG_STATE_CONFLICT");
        var question=attempt.dialogue().stream().filter(d -> d.question().round()==round && d.question().questionId().equals(questionId)
                && d.answer()==null).findFirst().orElseThrow(() -> error(HttpStatus.CONFLICT,"DIALOG_STATE_CONFLICT"));
        String location="/api/applications/"+app+"/fact-attempts/"+attemptId;
        // Answer and immutable replay result commit together.
        jdbc.update("""
                INSERT INTO fact_answers(application_id,attempt_id,round,question_id,question,operation_id,
                    original_answer,normalized_answer,idempotency_key,request_fingerprint)
                VALUES(?,?,?,?,?,?,?,?,?,?)
                """, app,attemptId,round,questionId,question.question().text(),question.operationId(),original,normalized,key,fingerprint);
        jdbc.update("UPDATE fact_attempts SET completed_rounds=?,state='COLLECTING' WHERE application_id=? AND attempt_id=?",round,app,attemptId);
        String body;
        try { body=json.writeValueAsString(attempts.find(app,attemptId).orElseThrow()); }
        catch(java.io.IOException ex) { throw new IllegalStateException("Cannot serialize answer",ex); }
        jdbc.update("INSERT INTO fact_answer_results VALUES(?,?,?,201,?,?)",app,attemptId,key,location,body);
        return new Saved(201,location,body);
    }
    private Saved replay(UUID app, UUID attempt, UUID key, String fingerprint) {
        var rows=jdbc.query("SELECT a.request_fingerprint,r.* FROM fact_answers a JOIN fact_answer_results r USING(application_id,attempt_id,idempotency_key) WHERE a.application_id=? AND a.attempt_id=? AND a.idempotency_key=?",
            (r,i) -> {
                if(!fingerprint.equals(r.getString("request_fingerprint"))) throw error(HttpStatus.CONFLICT,"IDEMPOTENCY_KEY_CONFLICT");
                return new Saved(r.getInt("response_status"),r.getString("response_location"),r.getString("response_body"));
            },app,attempt,key);
        return rows.isEmpty()?null:rows.getFirst();
    }
    static ApiException error(HttpStatus status,String code) { return new ApiException(status,code,"Fact dialogue request cannot be completed"); }
}
