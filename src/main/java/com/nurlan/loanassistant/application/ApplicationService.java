package com.nurlan.loanassistant.application;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ApplicationService {
    private final ApplicationRepository repository;
    public ApplicationService(ApplicationRepository repository) { this.repository = repository; }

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
        return get(id);
    }

    @Transactional(readOnly = true)
    public ApplicationDraft get(UUID id) {
        return repository.find(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                "APPLICATION_NOT_FOUND", "Application was not found"));
    }
}
