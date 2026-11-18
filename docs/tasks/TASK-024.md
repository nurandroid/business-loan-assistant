# TASK-024 — Reliable per-send provider usage accounting

Base: `c36fcbd15cffafb82d1ae2562434dda75afc13af`. Status: architect accepted on 2026-11-17;
targeted PostgreSQL verification and full default test suite passed; CI not run. Closes the
"incomplete provider usage accounting" item in [technical debt](../technical-debt.md).
Design and rules: [decisions](../decisions.md),
[integration](../ai/integration.md).

## What changed

- Migration `V11__provider_send_ledger.sql`: table `ai_provider_sends` plus a guard trigger.
  Forward-only; no existing row, price or reservation is touched.
- `ProviderSends` (thread-bound recorder), `ProviderSendLedger` (writes, reads, shared
  `settle` rule), `OpenAiExtractionCall` (records before/after each send).
- `AiExtractionService`, `FactAdvanceService`, `AnalysisService`/`AnalysisFinalization`
  settle through the same rule. Prompts, model, limits, DEMO fixtures and API shapes are unchanged.

## Tests (all local; no real provider)

- `ProviderSendLedgerSettlementTest` (pure): one send, two-send sum, rounding up,
  failed-first/known-second, missing/partial/malformed/out-of-bound usage, reserve bound,
  count mismatch, zero proof rules, persisted metadata.
- `FactDialogueRaceIntegrationTest` (stub adapter through `StubSends`): single send, two sends
  settle the sum, partial usage and ledger-less metadata stay UNKNOWN, uncertain second send.
  Its `@BeforeEach` truncates operation accounting state in the isolated test database so
  UNKNOWN reservations from earlier methods cannot consume later tests' budget.
- `AiExtractionRealHttpIntegrationTest` (loopback SDK stub): per-send rows for a failed first
  send and known second send; remains UNKNOWN. Existing concurrency/phase-race/analysis stubs
  now write ledger rows. All PostgreSQL integration tests use Testcontainers. Verification on
  Java 25.0.3 with PostgreSQL 17.12 passed: all 12 `FactDialogueRaceIntegrationTest` tests and
  the selected six-class, 38-test TASK-024 set passed; Flyway applied migrations through V11.
  The shared-database fixture leak discovered during the first combined run was corrected in
  the test setup. Architect verification also passed offline test compilation
  (`mvnw.cmd -o -q test-compile`) and the pure settlement test
  (`mvnw.cmd -o -q -Dtest=ProviderSendLedgerSettlementTest test`), plus `git diff --check`.
  The targeted independent follow-up review returned **No findings** for the two corrected
  review findings. CI was not run; no paid REAL provider calls were made. Docker Compose project
  `bla-task023` and volume `bla-task023_postgres-data` were not used or changed.

## Full default-suite verification

On 2026-11-17, offline `mvnw.cmd -o test` passed on Java 25.0.3 with Testcontainers:
233 tests, zero failures, zero errors, zero skipped. The first full run exposed two
stale latest-schema assertions in `FactAttemptUpgradeIntegrationTest`; these now expect
V11 while retaining the historical-data and replay assertions. The default Maven suite
excludes browser `*E2ETest` tests. External CI was not run.

## Limits

No invoice/billing reconciliation, no paid REAL evaluation, no provider-side exactly-once claim.
