package com.nurlan.loanassistant.credit;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** INSERT uniqueness coordinates concurrent starts; equality compares JSON numbers by value. */
@Component
public class LoanProductRegistry {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    public LoanProductRegistry(JdbcTemplate jdbc, ObjectMapper json, TransactionTemplate tx) {
        this.jdbc=jdbc; this.json=json; this.tx=tx;
    }
    public void register(LoanTerms terms) {
        tx.executeWithoutResult(t -> {
            String value=encode(terms);
            jdbc.update("INSERT INTO loan_product_versions VALUES(?,?::jsonb) ON CONFLICT DO NOTHING",terms.productVersion(),value);
            if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT terms=?::jsonb FROM loan_product_versions WHERE version=?",
                    Boolean.class,value,terms.productVersion())))
                throw new IllegalStateException("productVersion is already bound to different terms");
        });
    }
    public LoanTerms get(String version) {
        return jdbc.query("SELECT terms::text FROM loan_product_versions WHERE version=?", (r,i) -> {
            try {return json.readValue(r.getString(1),LoanTerms.class);}
            catch(java.io.IOException e) {throw new IllegalStateException("Invalid stored product",e);}
        },version).stream().findFirst().orElseThrow();
    }
    private String encode(Object value) {
        try {return json.writeValueAsString(value);} catch(java.io.IOException e) {throw new IllegalStateException(e);}
    }
}
