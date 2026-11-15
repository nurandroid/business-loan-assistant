package com.nurlan.loanassistant.manager;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nurlan.loanassistant.application.*;
import com.nurlan.loanassistant.credit.*;
import com.nurlan.loanassistant.facts.FactAttemptRepository;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import static com.nurlan.loanassistant.manager.ManagerReview.*;

/** No provider, recovery, budget or active-product dependency. */
@Service
public class ManagerReviewService {
    private final ApplicationRepository applications;
    private final AnalysisRepository analyses;
    private final FactAttemptRepository attempts;
    private final ManagerReviewRepository reviews;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public ManagerReviewService(ApplicationRepository applications, AnalysisRepository analyses,
            FactAttemptRepository attempts, ManagerReviewRepository reviews, JdbcTemplate jdbc, ObjectMapper json) {
        this.applications = applications;
        this.analyses = analyses;
        this.attempts = attempts;
        this.reviews = reviews;
        this.jdbc = jdbc;
        this.json = json;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Summary> list(String scope, String status, String confirmationScope) { return reviews.list(scope, status, confirmationScope); }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Materials get(UUID app, UUID op) {
        var current = application(app);
        var analysis = analysis(app, op);
        var confirmation = jdbc.queryForObject("SELECT response_body FROM fact_confirmations WHERE application_id=? AND confirmation_id=?",
                String.class, app, analysis.confirmationId());
        try {
            var c = json.readTree(confirmation);
            var attempt = attempts.find(app, UUID.fromString(c.path("attemptId").asText())).orElseThrow();
            var history = reviews.history(app, op);
            return new Materials(applications.findVersion(app, analysis.dataVersion()).orElseThrow(), attempt,
                    c, analysis, history.isEmpty() ? "NEW" : history.getLast().toStatus(), history,
                    current.dataVersion(), current.dataVersion() == analysis.dataVersion(),
                    reviews.eligibility(analysis.confirmationId(),current.dataVersion()==analysis.dataVersion(),history.isEmpty()?"NEW":history.getLast().toStatus()));
        } catch (java.io.IOException ex) { throw new IllegalStateException("Invalid stored confirmation", ex); }
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Saved action(UUID app, UUID op, UUID action) {
        application(app);
        analysis(app, op);
        return reviews.action(app, op, action).orElseThrow(() -> error(HttpStatus.NOT_FOUND, "MANAGER_ACTION_NOT_FOUND"));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Saved act(UUID app, UUID op, UUID key, String action, Command command) {
        var replay = replay(app, op, key, action, command);
        if (replay != null) return replay;
        var current = applications.lock(app).orElseThrow(() -> error(HttpStatus.NOT_FOUND, "APPLICATION_NOT_FOUND"));
        replay = replay(app, op, key, action, command);
        if (replay != null) return replay;
        var analysis = analysis(app, op);
        if (analysis.dataVersion() != command.expectedDataVersion() || current.dataVersion() != command.expectedDataVersion())
            throw error(HttpStatus.CONFLICT, "DATA_VERSION_CONFLICT");
        if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM fact_confirmations c WHERE to_jsonb(c)->>'supersedes_confirmation_id'=?::text)",Boolean.class,analysis.confirmationId())))
            throw error(HttpStatus.CONFLICT,"CONFIRMATION_SUPERSEDED");
        String status = reviews.status(app, op);
        if (!status.equals(command.expectedReviewStatus()) || "CLOSED".equals(status)
                || ("TAKE".equals(action) && !"NEW".equals(status)))
            throw error(HttpStatus.CONFLICT, "REVIEW_STATE_CONFLICT");
        return reviews.insert(app, op, analysis.dataVersion(), analysis.confirmationId(), analysis.loanTerms().productVersion(),
                action, status, "TAKE".equals(action) ? "IN_PROGRESS" : "CLOSED", command.comment(), key);
    }

    private Saved replay(UUID app, UUID op, UUID key, String action, Command command) {
        var prior = reviews.replay(app, key);
        if (prior.isEmpty()) return null;
        var a = prior.get().identity();
        if (!a.analysisOperationId().equals(op) || !a.action().equals(action)
                || a.dataVersion() != command.expectedDataVersion() || !a.fromStatus().equals(command.expectedReviewStatus())
                || !Objects.equals(a.comment(), command.comment()))
            throw error(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_CONFLICT");
        return prior.get().saved();
    }

    private ApplicationDraft application(UUID app) {
        return applications.find(app).orElseThrow(() -> error(HttpStatus.NOT_FOUND, "APPLICATION_NOT_FOUND"));
    }
    private AnalysisOperation analysis(UUID app, UUID op) {
        return analyses.get(app, op).filter(a -> "SUCCEEDED".equals(a.status()))
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "REVIEW_NOT_FOUND"));
    }
    static ApiException error(HttpStatus status, String code) {
        return new ApiException(status, code, "Manager review request cannot be completed");
    }
}
