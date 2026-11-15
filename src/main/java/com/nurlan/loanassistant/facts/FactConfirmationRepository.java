package com.nurlan.loanassistant.facts;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Immutable snapshots and live chain identity are deliberately separate. */
@Repository
public class FactConfirmationRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public FactConfirmationRepository(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    public record Snapshot(UUID id,UUID applicationId,UUID attemptId,int dataVersion,int rounds,UUID operationId,
            UUID supersedes,String body,JsonNode facts) {}
    public Optional<Snapshot> find(UUID app,UUID attempt,UUID id) {
        return chain(app,attempt).stream().filter(c->c.id().equals(id)).findFirst();
    }
    public List<Snapshot> chain(UUID app,UUID attempt) {
        return jdbc.query("""
            WITH RECURSIVE chain AS (
              SELECT c.*,0 AS depth FROM fact_confirmations c WHERE application_id=? AND attempt_id=? AND supersedes_confirmation_id IS NULL
              UNION ALL SELECT c.*,p.depth+1 FROM fact_confirmations c JOIN chain p ON c.supersedes_confirmation_id=p.confirmation_id)
            SELECT * FROM chain ORDER BY depth
            """,(r,n)->new Snapshot(r.getObject("confirmation_id",UUID.class),app,attempt,r.getInt("data_version"),r.getInt("processed_rounds"),
                r.getObject("operation_id",UUID.class),r.getObject("supersedes_confirmation_id",UUID.class),r.getString("response_body"),decode(r.getString("facts"))),app,attempt);
    }
    public boolean superseded(UUID id) {
        // to_jsonb also supports the populated pre-V10 upgrade test stages.
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM fact_confirmations c WHERE to_jsonb(c)->>'supersedes_confirmation_id'=?::text)",Boolean.class,id));
    }
    private JsonNode decode(String s){try{return json.readTree(s);}catch(java.io.IOException e){throw new IllegalStateException("Invalid saved confirmation",e);}}
}
