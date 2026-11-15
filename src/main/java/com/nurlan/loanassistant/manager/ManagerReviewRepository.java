package com.nurlan.loanassistant.manager;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import static com.nurlan.loanassistant.manager.ManagerReview.*;

@Repository
public class ManagerReviewRepository {
    private static final String LINKS="""
        LEFT JOIN LATERAL (
          SELECT coalesce(jsonb_agg(jsonb_build_object('analysisOperationId',x.operation_id,'confirmationId',x.confirmation_id,
            'productVersion',x.product_version,'reviewStatus',coalesce(a.to_status,'NEW')) ORDER BY x.completed_at,x.operation_id),'[]'::jsonb) AS linked_reviews
          FROM fact_confirmation_live family JOIN ai_extractions x ON x.confirmation_id=family.confirmation_id
          LEFT JOIN LATERAL (SELECT to_status FROM manager_actions WHERE analysis_operation_id=x.operation_id ORDER BY action_order DESC LIMIT 1) a ON true
          WHERE family.root_confirmation_id=l.root_confirmation_id AND x.purpose='CREDIT_ANALYSIS' AND x.status='SUCCEEDED'
        ) links ON true
        """;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public ManagerReviewRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** One bounded projection query: no report, repayment plan or dialogue loading. */
    public List<Summary> list(String scope, String status, String confirmationScope) {
        return jdbc.query("""
                SELECT o.application_id,o.data_version,d.data_version AS current_version,
                  o.operation_id,o.confirmation_id,o.product_version,o.completed_at,
                  v.business_name,v.requested_amount,v.term_months,v.currency,
                  o.analysis_result->>'verdict' AS verdict,
                  coalesce(a.to_status,'NEW') AS review_status,a.created_at AS last_action_at,
                  l.immediate_successor_id,l.current_confirmation_id,links.linked_reviews::text
                FROM ai_extractions o
                JOIN application_drafts d ON d.id=o.application_id
                JOIN application_versions v ON v.id=o.application_id AND v.data_version=o.data_version
                JOIN fact_confirmation_live l ON l.confirmation_id=o.confirmation_id
                """+LINKS+"""
                LEFT JOIN LATERAL (SELECT to_status,created_at FROM manager_actions
                  WHERE analysis_operation_id=o.operation_id ORDER BY action_order DESC LIMIT 1) a ON true
                WHERE o.purpose='CREDIT_ANALYSIS' AND o.status='SUCCEEDED'
                  AND (?='all' OR o.data_version=d.data_version)
                  AND (?::text IS NULL OR coalesce(a.to_status,'NEW')=?)
                  AND (?='all' OR NOT EXISTS(SELECT 1 FROM fact_confirmations c WHERE to_jsonb(c)->>'supersedes_confirmation_id'=o.confirmation_id::text))
                ORDER BY o.completed_at,o.operation_id
                """, (r, i) -> new Summary(r.getObject("application_id", UUID.class), r.getInt("data_version"),
                r.getInt("current_version"), r.getInt("data_version") == r.getInt("current_version"),
                r.getObject("operation_id", UUID.class), r.getObject("confirmation_id", UUID.class),
                r.getString("product_version"), instant(r, "completed_at"), r.getString("business_name"),
                r.getBigDecimal("requested_amount"), r.getInt("term_months"), r.getString("currency"),
                r.getString("verdict"), r.getString("review_status"), instant(r, "last_action_at"),
                eligibility(r,r.getInt("data_version")==r.getInt("current_version"),r.getString("review_status"))), scope, status, status, confirmationScope);
    }

    public Eligibility eligibility(UUID confirmation,boolean current,String status) {
        return jdbc.queryForObject("SELECT l.immediate_successor_id,l.current_confirmation_id,links.linked_reviews::text FROM fact_confirmation_live l "+LINKS+" WHERE l.confirmation_id=?",
            (r,n)->eligibility(r,current,status),confirmation);
    }
    private Eligibility eligibility(ResultSet r,boolean current,String status)throws SQLException {
        UUID immediate=r.getObject("immediate_successor_id",UUID.class),last=r.getObject("current_confirmation_id",UUID.class);
        var common=new java.util.ArrayList<String>();if(!current)common.add("DATA_VERSION_CONFLICT");if(immediate!=null)common.add("CONFIRMATION_SUPERSEDED");
        var take=new java.util.ArrayList<>(common);var close=new java.util.ArrayList<>(common);
        if(!"NEW".equals(status))take.add("REVIEW_STATE_CONFLICT");if("CLOSED".equals(status))close.add("REVIEW_STATE_CONFLICT");
        List<LinkedReview> linked;
        try{linked=json.readValue(r.getString("linked_reviews"),json.getTypeFactory().constructCollectionType(List.class,LinkedReview.class));}
        catch(java.io.IOException ex){throw new SQLException("Invalid review projection",ex);}
        return new Eligibility(immediate!=null,immediate,immediate==null?null:last,take.isEmpty(),close.isEmpty(),List.copyOf(take),List.copyOf(close),linked);
    }

    public List<Action> history(UUID app, UUID op) {
        return jdbc.query("SELECT * FROM manager_actions WHERE application_id=? AND analysis_operation_id=? ORDER BY action_order",
                this::map, app, op);
    }

    public String status(UUID app, UUID op) {
        return jdbc.query("SELECT to_status FROM manager_actions WHERE application_id=? AND analysis_operation_id=? ORDER BY action_order DESC LIMIT 1",
                (r, i) -> r.getString(1), app, op).stream().findFirst().orElse("NEW");
    }

    public record Replay(Action identity, Saved saved) {}
    public Optional<Replay> replay(UUID app, UUID key) {
        return jdbc.query("""
                SELECT a.*,r.response_status,r.response_location,r.response_body
                FROM manager_action_results r JOIN manager_actions a USING(action_id)
                WHERE r.application_id=? AND r.idempotency_key=?
                """, (r, i) -> new Replay(map(r, i), saved(r)), app, key).stream().findFirst();
    }

    public Optional<Saved> action(UUID app, UUID op, UUID action) {
        return jdbc.query("SELECT * FROM manager_action_results WHERE application_id=? AND analysis_operation_id=? AND action_id=?",
                (r, i) -> saved(r), app, op, action).stream().findFirst();
    }

    public Saved insert(UUID app, UUID op, int version, UUID confirmation, String product,
            String action, String from, String to, String comment, UUID key) {
        var value = jdbc.queryForObject("""
                INSERT INTO manager_actions(action_id,application_id,analysis_operation_id,data_version,
                  confirmation_id,product_version,action,from_status,to_status,comment)
                VALUES(?,?,?,?,?,?,?,?,?,?) RETURNING *
                """, this::map, UUID.randomUUID(), app, op, version, confirmation, product, action, from, to, comment);
        String location = "/api/manager/applications/" + app + "/reviews/" + op + "/actions/" + value.actionId();
        String body;
        try { body = json.writeValueAsString(value); }
        catch (java.io.IOException ex) { throw new IllegalStateException("Cannot serialize manager action", ex); }
        jdbc.update("""
                INSERT INTO manager_action_results(application_id,idempotency_key,analysis_operation_id,
                  action_id,response_status,response_location,response_body) VALUES(?,?,?,?,201,?,?)
                """, app, key, op, value.actionId(), location, body);
        return new Saved(201, location, body);
    }

    private Saved saved(ResultSet r) throws SQLException {
        return new Saved(r.getInt("response_status"), r.getString("response_location"), r.getString("response_body"));
    }

    private Action map(ResultSet r, int index) throws SQLException {
        return new Action(r.getObject("action_id", UUID.class), r.getObject("application_id", UUID.class),
                r.getObject("analysis_operation_id", UUID.class), r.getInt("data_version"),
                r.getObject("confirmation_id", UUID.class), r.getString("product_version"), r.getString("action"),
                r.getString("from_status"), r.getString("to_status"), r.getString("comment"), r.getString("actor"), instant(r, "created_at"));
    }

    private static java.time.Instant instant(ResultSet r, String column) throws SQLException {
        var at = r.getObject(column, OffsetDateTime.class);
        return at == null ? null : at.toInstant();
    }
}
