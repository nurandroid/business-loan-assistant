package com.nurlan.loanassistant.ai;

import com.nurlan.loanassistant.application.ApiException;
import com.nurlan.loanassistant.application.ApplicationRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AiExtractionService {
    // Full published context window, not a prediction of the actual request size.
    public static final BigDecimal RESERVE_USD = new BigDecimal("0.604608");
    public static final int MAX_ACTION_ATTEMPTS = 3;
    private static final BigDecimal MILLION = new BigDecimal("1000000");
    private static final String DEMO_KNOWN = "Месячная выручка — 900000 рублей. Расходы — 600000 рублей";
    private static final String DEMO_UNKNOWN = "Выручка пока не указана.";
    private final AiExtractionRepository operations;
    private final ApplicationRepository applications;
    private final MonthlyRevenueExtractor extractor;
    private final TransactionTemplate transactions;
    private final String mode;
    private final com.nurlan.loanassistant.facts.FactAdvanceService factAdvance;

    public AiExtractionService(AiExtractionRepository operations, ApplicationRepository applications,
            MonthlyRevenueExtractor extractor, TransactionTemplate transactions,
            @Value("${loan.ai.mode:DEMO}") String mode, com.nurlan.loanassistant.facts.FactAdvanceService factAdvance) {
        this.factAdvance=factAdvance;
        this.operations = operations;
        this.applications = applications;
        this.extractor = extractor;
        this.transactions = transactions;
        if (!mode.equals("DEMO") && !mode.equals("REAL")) throw new IllegalArgumentException("Invalid AI mode");
        this.mode = mode;
    }

    public record Start(AiExtractionOperation operation, boolean newOperation) {}

    public Start start(UUID id, UUID key, int version) {
        // Key/content recognition precedes recovery. This transaction commits any
        // expired operation before a new action can fail on version, state or budget.
        Start replay = transactions.execute(tx -> {
            operations.lockApplication(id);
            var prior = operations.byKey(id, key);
            if (prior.isPresent()) {
                var saved = prior.get();
                if (saved.dataVersion() != version) throw new ApiException(HttpStatus.CONFLICT,
                        "IDEMPOTENCY_KEY_CONFLICT", "Idempotency key was already used for different data");
                if ("RUNNING".equals(saved.status())) recoverLocked(id);
                return new Start(operations.byKey(id, key).orElseThrow(), false);
            }
            recoverLocked(id);
            return null;
        });
        if (replay != null) return replay;

        Start prepared = null;
        for (int attempt = 1; attempt <= MAX_ACTION_ATTEMPTS; attempt++) {
            prepared = transactions.execute(tx -> {
                operations.lockApplication(id);
                // Another request may have claimed this key or changed the draft
                // after the recovery transaction released its row lock.
                var prior = operations.byKey(id, key);
                if (prior.isPresent()) {
                    var saved = prior.get();
                    if (saved.dataVersion() != version) throw new ApiException(HttpStatus.CONFLICT,
                            "IDEMPOTENCY_KEY_CONFLICT", "Idempotency key was already used for different data");
                    if ("RUNNING".equals(saved.status()) && operations.expired(saved.operationId()))
                        return new Start(null, false);
                    return new Start(saved, false);
                }
                var current = applications.find(id).orElseThrow();
                if (current.dataVersion() != version) throw new ApiException(HttpStatus.CONFLICT,
                        "DATA_VERSION_CONFLICT", "Data version is stale");
                if ("RUNNING".equals(current.aiStatus())) {
                    if (expiredRunning(id)) return new Start(null, false);
                    throw new ApiException(HttpStatus.CONFLICT, "OPERATION_IN_PROGRESS", "Operation is in progress");
                }
                if (!"DRAFT".equals(current.lifecycleStatus()) || !"IDLE".equals(current.aiStatus()))
                    throw new ApiException(HttpStatus.CONFLICT, "INVALID_APPLICATION_STATE", "Application cannot be processed");
                UUID operationId = UUID.randomUUID();
                BigDecimal reserve = null;
                if (mode.equals("REAL")) {
                    BigDecimal limit = operations.lockBudget();
                    if (limit.subtract(operations.usedBudget()).compareTo(RESERVE_USD) < 0)
                        throw new ApiException(HttpStatus.CONFLICT, "AI_BUDGET_EXCEEDED", "Available AI budget is insufficient");
                    reserve = RESERVE_USD;
                }
                operations.insert(operationId, id, version, key, mode, reserve);
                return new Start(operations.byId(id, operationId).orElseThrow(), true);
            });
            if (prepared.operation() != null) break;
            // Expiry crossed the phase boundary. Commit recovery separately,
            // then re-read all preconditions under a fresh action lock.
            recoverExpired(id);
            if (attempt == MAX_ACTION_ATTEMPTS) throw retryAfterConcurrentChange();
        }
        if (prepared == null) throw retryAfterConcurrentChange();
        if (!prepared.newOperation()) return prepared;
        AiExtractionOperation op = prepared.operation();
        String source = applications.findVersion(id, version).orElseThrow().businessDescription();
        AiExtractionOperation.Result result = null;
        AiExtractionOperation.Error error = null;
        ExtractionMetadata metadata = null;
        try {
            if (mode.equals("DEMO")) {
                if (DEMO_KNOWN.equals(source)) result = new AiExtractionOperation.Result(new BigDecimal("900000"), source);
                else if (DEMO_UNKNOWN.equals(source)) result = new AiExtractionOperation.Result(null, null);
                else error = new AiExtractionOperation.Error("DEMO_UNSUPPORTED_INPUT", "Demo input is not supported");
                metadata = new ExtractionMetadata(null, null, null, Duration.ZERO, 0, null, null);
            } else {
                ExtractionResult extracted = extractor.extract(source);
                result = new AiExtractionOperation.Result(extracted.monthlyRevenueRub(), extracted.evidence());
                metadata = extracted.metadata();
            }
        } catch (ExtractionException ex) {
            error = new AiExtractionOperation.Error(ex.kind().name(), "Monthly revenue extraction failed");
            metadata = ex.metadata();
        } catch (RuntimeException ex) {
            error = new AiExtractionOperation.Error("CONFIGURATION", "Monthly revenue extraction failed");
        }
        final var finalResult = result;
        final var finalError = error;
        final var finalMetadata = metadata;
        AiExtractionOperation finished = transactions.execute(tx -> {
            operations.lockApplication(id);
            var current = operations.byId(id, op.operationId()).orElseThrow();
            if (!"RUNNING".equals(current.status()) || operations.expired(op.operationId())) {
                // A terminal late monthly call must not recover a different fact operation.
                if ("RUNNING".equals(current.status())) recoverLocked(id);
                return operations.byId(id, op.operationId()).orElseThrow();
            }
            String accounting = "NOT_APPLICABLE";
            BigDecimal estimate = null;
            if (mode.equals("REAL")) {
                operations.lockBudget();
                if (finalMetadata != null && finalMetadata.sends() == 0) {
                    accounting = "SETTLED";
                    estimate = BigDecimal.ZERO.setScale(6);
                } else if (finalMetadata != null && finalMetadata.sends() == 1
                        && finalMetadata.inputTokens() != null && finalMetadata.outputTokens() != null) {
                    accounting = "SETTLED";
                    estimate = new BigDecimal(finalMetadata.inputTokens()).multiply(new BigDecimal("0.75"))
                            .add(new BigDecimal(finalMetadata.outputTokens()).multiply(new BigDecimal("4.50")))
                            .divide(MILLION, 6, RoundingMode.CEILING);
                    if (estimate.compareTo(RESERVE_USD) > 0) {
                        accounting = "UNKNOWN";
                        estimate = null;
                    }
                } else accounting = "UNKNOWN";
            }
            if (!operations.finish(id, op.operationId(), finalError == null ? "SUCCEEDED" : "FAILED",
                    finalResult, finalError, finalMetadata, accounting, estimate, false)) recoverLocked(id);
            return operations.byId(id, op.operationId()).orElseThrow();
        });
        return new Start(finished, true);
    }

    public AiExtractionOperation get(UUID id, UUID operationId) {
        transactions.executeWithoutResult(tx -> {
            operations.lockApplication(id);
            // A monthly GET must never recover a fact operation.
            if(operations.running(id).filter(op -> "MONTHLY_REVENUE_EXTRACTION".equals(op.purpose())).isPresent()) recoverLocked(id);
        });
        return transactions.execute(tx -> {
            operations.lockApplication(id);
            return operations.byId(id, operationId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                    "AI_EXTRACTION_NOT_FOUND", "AI extraction operation was not found"));
        });
    }

    public void recoverExpired(UUID id) {
        transactions.executeWithoutResult(tx -> {
            operations.lockApplication(id);
            recoverLocked(id);
        });
    }

    public static ApiException retryAfterConcurrentChange() {
        return new ApiException(HttpStatus.CONFLICT, "OPERATION_IN_PROGRESS",
                "Operation is in progress; please retry the request");
    }

    /** The caller holds the application row lock. */
    public boolean expiredRunning(UUID id) {
        return operations.running(id).filter(op -> operations.expired(op.operationId())).isPresent();
    }

    /** Called with the application row locked, including from the edit transaction. */
    public void recoverLocked(UUID id) {
        if(operations.running(id).filter(op -> !"MONTHLY_REVENUE_EXTRACTION".equals(op.purpose())).isPresent()) {
            factAdvance.recoverLocked(id);
            return;
        }
        var running = operations.running(id);
        if (running.isEmpty() || !operations.expired(running.get().operationId())) return;
        var op = running.get();
        if ("REAL".equals(op.mode())) operations.lockBudget();
        operations.finish(id, op.operationId(), "FAILED", null,
                new AiExtractionOperation.Error("PROCESSING_INTERRUPTED", "Processing was interrupted"),
                null, "REAL".equals(op.mode()) ? "UNKNOWN" : "NOT_APPLICABLE", null, true);
    }
}
