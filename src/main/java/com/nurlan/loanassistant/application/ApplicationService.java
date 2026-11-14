package com.nurlan.loanassistant.application;

import com.nurlan.loanassistant.ai.AiExtractionService;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ApplicationService {
    private final ApplicationRepository repository;
    private final AiExtractionService extractions;
    private final TransactionTemplate transactions;
    public ApplicationService(ApplicationRepository repository, AiExtractionService extractions,
            TransactionTemplate transactions) {
        this.repository = repository;
        this.extractions = extractions;
        this.transactions = transactions;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ApplicationDraft create(UUID key, CreateApplicationRequest normalized) {
        UUID id = UUID.randomUUID();
        boolean reserved = repository.reserve(key, id);
        repository.resetLockTimeout();
        if (!reserved) {
            ApplicationDraft previous = repository.findByKey(key);
            if (!previous.request().equals(normalized))
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_CONFLICT",
                        "Idempotency key was already used for different data");
            return previous;
        }
        repository.insert(id, normalized);
        repository.snapshot(id);
        return get(id);
    }

    public ApplicationDraft update(UUID id, UUID key, UpdateApplicationRequest input) {
        int expected = input.expectedDataVersion().intValueExact();
        var completed = repository.findCompletedEdit(id, key);
        if (completed.isPresent()) {
            var saved = completed.get();
            if (saved.expectedVersion() != expected || !saved.result().request().equals(input.fields()))
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_CONFLICT",
                        "Idempotency key was already used for different data");
            return saved.result();
        }
        for (int attempt = 1; attempt <= AiExtractionService.MAX_ACTION_ATTEMPTS; attempt++) {
            // No application lock is retained when the edit/key reservation begins.
            extractions.recoverExpired(id);
            try {
                return transactions.execute(tx -> updateAction(id, key, input));
            } catch (ExpiredBetweenPhases ignored) {
                // Roll back the edit key. On the last attempt, commit recovery
                // once more without starting another business action.
                if (attempt == AiExtractionService.MAX_ACTION_ATTEMPTS) {
                    extractions.recoverExpired(id);
                    throw AiExtractionService.retryAfterConcurrentChange();
                }
            }
        }
        throw AiExtractionService.retryAfterConcurrentChange();
    }

    private static final class ExpiredBetweenPhases extends RuntimeException {}

    private ApplicationDraft updateAction(UUID id, UUID key, UpdateApplicationRequest input) {
        int expected = input.expectedDataVersion().intValueExact();
        boolean reserved = repository.reserveEdit(id, key, expected);
        repository.resetLockTimeout();
        if (!reserved) {
            var saved = repository.findEdit(id, key);
            if (saved.expectedVersion() != expected || !saved.result().request().equals(input.fields()))
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_CONFLICT",
                        "Idempotency key was already used for different data");
            return saved.result();
        }
        ApplicationDraft current = repository.lock(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                "APPLICATION_NOT_FOUND", "Application was not found"));
        if ("RUNNING".equals(current.aiStatus()) && extractions.expiredRunning(id))
            throw new ExpiredBetweenPhases();
        if (!"DRAFT".equals(current.lifecycleStatus()) || !"IDLE".equals(current.aiStatus()))
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_APPLICATION_STATE", "Application cannot be edited");
        if (expected != current.dataVersion())
            throw new ApiException(HttpStatus.CONFLICT, "DATA_VERSION_CONFLICT", "Data version is stale");
        if (!current.request().equals(input.fields())) {
            // A maximum-version change cannot be represented by the positive int32 contract.
            if (expected == Integer.MAX_VALUE)
                throw new ApiException(HttpStatus.CONFLICT, "DATA_VERSION_CONFLICT", "Data version limit reached");
            repository.replace(id, input.fields(), expected + 1);
            repository.snapshot(id);
            repository.supersedeFactAttempts(id);
        }
        ApplicationDraft result = get(id);
        repository.completeEdit(id, key, result.dataVersion());
        return result;
    }

    @Transactional(readOnly = true)
    public ApplicationDraft version(UUID id, int version) {
        get(id);
        return repository.findVersion(id, version).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                "APPLICATION_VERSION_NOT_FOUND", "Application version was not found"));
    }

    @Transactional(readOnly = true)
    public ApplicationDraft get(UUID id) {
        return repository.find(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                "APPLICATION_NOT_FOUND", "Application was not found"));
    }
}
