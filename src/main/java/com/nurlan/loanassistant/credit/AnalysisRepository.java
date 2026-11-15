package com.nurlan.loanassistant.credit;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nurlan.loanassistant.ai.*;
import java.sql.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AnalysisRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public AnalysisRepository(JdbcTemplate jdbc,ObjectMapper json) {this.jdbc=jdbc;this.json=json;}
    public Optional<AnalysisOperation> get(UUID app,UUID op) {
        return jdbc.query("SELECT o.*,p.terms::text AS loan_terms FROM ai_extractions o JOIN loan_product_versions p ON p.version=o.product_version WHERE o.application_id=? AND o.operation_id=? AND o.purpose='CREDIT_ANALYSIS'",this::map,app,op).stream().findFirst();
    }
    public Optional<AnalysisOperation> byKey(UUID app,UUID key) {
        return jdbc.query("SELECT o.*,p.terms::text AS loan_terms FROM ai_extractions o JOIN loan_product_versions p ON p.version=o.product_version WHERE o.application_id=? AND o.idempotency_key=? AND o.purpose='CREDIT_ANALYSIS'",this::map,app,key).stream().findFirst();
    }
    public List<AnalysisOperation> list(UUID app) {
        return jdbc.query("SELECT o.*,p.terms::text AS loan_terms FROM ai_extractions o JOIN loan_product_versions p ON p.version=o.product_version WHERE o.application_id=? AND o.purpose='CREDIT_ANALYSIS' ORDER BY o.created_at,o.operation_id",this::map,app);
    }
    public record Saved(int status,String location,String body) {}
    public Saved response(AnalysisOperation op) {
        var rows=jdbc.query("SELECT * FROM analysis_http_results WHERE operation_id=?",(r,i)->new Saved(r.getInt("response_status"),r.getString("response_location"),r.getString("response_body")),op.operationId());
        return rows.isEmpty()?new Saved(202,location(op),encode(op)):rows.getFirst();
    }
    public Saved save(AnalysisOperation op) {
        if("RUNNING".equals(op.status()))throw new IllegalStateException("Cannot save terminal replay for RUNNING");
        var saved=new Saved(201,location(op),encode(op));
        jdbc.update("INSERT INTO analysis_http_results VALUES(?,?,?,?)",op.operationId(),saved.status(),saved.location(),saved.body());return saved;
    }
    private String location(AnalysisOperation op) {return "/api/applications/"+op.applicationId()+"/analyses/"+op.operationId();}
    public String encode(Object value) {try{return json.writeValueAsString(value);}catch(java.io.IOException e){throw new IllegalStateException("Cannot serialize analysis",e);}}
    public <T>T decode(String value,Class<T> type) {try{return value==null?null:json.readValue(value,type);}catch(java.io.IOException e){throw new IllegalStateException("Invalid stored analysis",e);}}
    private AnalysisOperation map(ResultSet r,int index)throws SQLException {
        return new AnalysisOperation(r.getObject("operation_id",UUID.class),r.getObject("application_id",UUID.class),r.getObject("confirmation_id",UUID.class),r.getInt("data_version"),r.getString("purpose"),r.getString("mode"),r.getString("status"),
            r.getObject("created_at",OffsetDateTime.class).toInstant(),r.getObject("completed_at")==null?null:r.getObject("completed_at",OffsetDateTime.class).toInstant(),(Long)r.getObject("duration_millis"),
            decode(r.getString("loan_terms"),LoanTerms.class),decode(r.getString("repayment_plan"),RepaymentPlan.class),decode(r.getString("analysis_result"),AnalysisReport.class),
            r.getString("error_code")==null?null:new AiExtractionOperation.Error(r.getString("error_code"),r.getString("error_message")),
            new AiExtractionOperation.Metadata(r.getString("model"),r.getString("instruction_version"),r.getString("schema_version"),(Integer)r.getObject("sends"),(Long)r.getObject("input_tokens"),(Long)r.getObject("output_tokens")),
            new AiExtractionOperation.Cost(r.getString("accounting_status"),r.getBigDecimal("reserved_usd"),r.getBigDecimal("estimated_usd"),r.getString("pricing_version"),r.getBigDecimal("input_usd_per_million"),r.getBigDecimal("output_usd_per_million")));
    }
}
