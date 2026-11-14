package com.nurlan.loanassistant.facts;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nurlan.loanassistant.application.ApiException;
import com.nurlan.loanassistant.application.ApplicationRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FactAttemptService {
    private final FactAttemptRepository attempts;
    private final ApplicationRepository applications;
    private final ObjectMapper json;
    public FactAttemptService(FactAttemptRepository attempts, ApplicationRepository applications, ObjectMapper json) {
        this.attempts = attempts;
        this.applications = applications;
        this.json = json;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public FactAttemptRepository.Creation create(UUID id, UUID key, int version) {
        var saved = attempts.byKey(id, key);
        if (saved.isPresent()) return replay(saved.get(), version);
        // Same application lock as PUT; never acquire a budget lock or run recovery.
        var current = applications.lock(id).orElseThrow(FactAttemptService::missingApplication);
        saved = attempts.byKey(id, key);
        if (saved.isPresent()) return replay(saved.get(), version);
        if (current.dataVersion() != version)
            throw new ApiException(HttpStatus.CONFLICT, "DATA_VERSION_CONFLICT", "Data version is stale");
        if (!"DRAFT".equals(current.lifecycleStatus()) || !"IDLE".equals(current.aiStatus()))
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_APPLICATION_STATE", "Application cannot be processed");
        var attempt = attempts.insert(id, version);
        try {
            attempts.saveCreation(id, key, attempt, json.writeValueAsString(attempt));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Cannot serialize fact attempt", ex);
        }
        return attempts.byKey(id, key).orElseThrow();
    }

    private FactAttemptRepository.Creation replay(FactAttemptRepository.Creation saved, int version) {
        if (saved.dataVersion() != version)
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_CONFLICT", "Key was used for different data");
        return saved;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<FactAttempt> list(UUID id) {
        requireApplication(id);
        return attempts.list(id);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public FactAttempt get(UUID id, UUID attemptId) {
        requireApplication(id);
        return attempts.find(id, attemptId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                "FACT_ATTEMPT_NOT_FOUND", "Fact attempt was not found"));
    }

    private void requireApplication(UUID id) {
        applications.find(id).orElseThrow(FactAttemptService::missingApplication);
    }
    private static ApiException missingApplication() {
        return new ApiException(HttpStatus.NOT_FOUND, "APPLICATION_NOT_FOUND", "Application was not found");
    }
}
