package com.nurlan.loanassistant.ai;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Durable per-send ledger shared by monthly/business-facts extraction, fact clarification and credit analysis.
 * Writes use their own auto-commit statements (never inside an application/budget transaction), take no
 * application or budget lock, and are rejected by SQL unless the operation is still RUNNING and unexpired.
 */
@Component
public class ProviderSendLedger {
    static final long MAX_INPUT_TOKENS = 400000;
    static final long MAX_OUTPUT_TOKENS = 32768;
    private static final BigDecimal MILLION = new BigDecimal("1000000");
    private final JdbcTemplate jdbc;

    public ProviderSendLedger(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** Outcome of settling one operation. Totals are null unless every send has complete usage. */
    public record Settlement(String accountingStatus, BigDecimal estimatedUsd, Integer sends, Long inputTokens, Long outputTokens) {}

    public ProviderSends.Recorder recorder(UUID operationId) {
        return new ProviderSends.Recorder() {
            @Override public boolean begin(int sendNo) {
                try {
                    return jdbc.update("""
                            INSERT INTO ai_provider_sends(operation_id, send_no, outcome)
                            SELECT operation_id, ?, 'STARTED' FROM ai_extractions
                            WHERE operation_id = ? AND status = 'RUNNING' AND mode = 'REAL'
                              AND clock_timestamp() < created_at + interval '60 seconds'
                            """, sendNo, operationId) == 1;
                } catch (DataAccessException ex) { return false; }
            }
            @Override public void responded(int sendNo, Long in, Long out) {
                try {
                    jdbc.update("""
                            UPDATE ai_provider_sends SET outcome = 'RESPONDED', completed_at = clock_timestamp(),
                                input_tokens = ?, output_tokens = ? WHERE operation_id = ? AND send_no = ? AND outcome = 'STARTED'
                            """, in != null && in >= 0 ? in : null, out != null && out >= 0 ? out : null, operationId, sendNo);
                } catch (DataAccessException ignored) {
                    // Late callback for a terminal operation (rejected by the guard trigger): accounting is already final.
                }
            }
        };
    }

    public List<ProviderSends.Send> sends(UUID operationId) {
        return jdbc.query("SELECT send_no, outcome, input_tokens, output_tokens FROM ai_provider_sends WHERE operation_id = ? ORDER BY send_no",
                (r, n) -> new ProviderSends.Send(r.getInt("send_no"), "RESPONDED".equals(r.getString("outcome")),
                        (Long) r.getObject("input_tokens"), (Long) r.getObject("output_tokens")), operationId);
    }

    /** Metadata to persist: send count from the ledger and summed usage (null unless every send is complete). */
    public static ExtractionMetadata persisted(ExtractionMetadata m, Settlement s) {
        if (m == null) return null;
        return new ExtractionMetadata(m.model(), m.instructionVersion(), m.schemaVersion(), m.duration(),
                s.sends() == null ? m.sends() : s.sends(), s.inputTokens(), s.outputTokens());
    }

    /** Pure rule: settle only when every possible send has complete, in-bound usage; otherwise keep UNKNOWN. */
    public static Settlement settle(List<ProviderSends.Send> sends, ExtractionMetadata metadata,
                                    BigDecimal inputRate, BigDecimal outputRate, BigDecimal reserve) {
        // The persisted count is always the actual ledger count; metadata.sends only matters for proving zero.
        Integer count = sends.size();
        Settlement unknown = new Settlement("UNKNOWN", null, count, null, null);
        // Zero is proven only by the adapter (failure before any possible send) AND an empty ledger.
        if (sends.isEmpty()) {
            return metadata != null && metadata.sends() == 0
                    ? new Settlement("SETTLED", BigDecimal.ZERO.setScale(6), 0, null, null) : unknown;
        }
        if (metadata == null || metadata.sends() != sends.size() || inputRate == null || outputRate == null || reserve == null) return unknown;
        long in = 0, out = 0;
        for (int i = 0; i < sends.size(); i++) {
            var s = sends.get(i);
            if (s.sendNo() != i + 1 || !s.responded() || s.inputTokens() == null || s.outputTokens() == null
                    || s.inputTokens() < 0 || s.inputTokens() > MAX_INPUT_TOKENS
                    || s.outputTokens() < 0 || s.outputTokens() > MAX_OUTPUT_TOKENS) return unknown;
            in += s.inputTokens();
            out += s.outputTokens();
        }
        BigDecimal cost = BigDecimal.valueOf(in).multiply(inputRate).add(BigDecimal.valueOf(out).multiply(outputRate))
                .divide(MILLION, 6, RoundingMode.CEILING);
        if (cost.compareTo(reserve) > 0) return new Settlement("UNKNOWN", null, count, in, out);
        return new Settlement("SETTLED", cost, sends.size(), in, out);
    }
}
