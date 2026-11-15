# TASK-016 — reviewed facts and immutable confirmation

The entrepreneur can review a SUMMARY_READY proposal, submit a complete corrected fact set and explicitly confirm it. POST/GET confirmation and live confirmationId discovery are implemented. Credit analysis, manager actions, authentication, UI and saved edit drafts are outside scope.

## Decisions

A separate validator/reconciler treats client candidates exclusively as references to the same fact in the final saved proposal. It rejects client USER_EDIT and fabricated provenance. Reconciliation retains supporting evidence and adds exactly one server edit per changed fact. Numbers compare by value, candidate sets ignore order, and original strings remain exact. See business-facts-dialog.md for normalization, limits and claim rules. The model validator/provider schema and resource/accounting parameters are unchanged.

The proposal is never overwritten. V7 creates one immutable confirmation per attempt, with source-operation FK, normalized input, reviewed facts, changed fact names, ENTREPRENEUR_DEMO actor, PostgreSQL confirmation time and exact replay bytes. The actor is a local action role, not a verified person. Rejected evidence remains readable in proposal/operation history. A guarded atomic transaction uses the shared application lock and preserves counters/version. CONFIRMED is terminal; later draft versions leave confirmations historical.

GET attempt/list exposes optional confirmationId only for CONFIRMED; old stored response bodies are not rewritten. GET confirmation returns the original saved response, scoped by application and attempt. Confirmation has no dependency on provider, recovery or AI budget.

## Validation

New validator unit tests cover reconciliation, zero/NONE/UNKNOWN, reference integrity, conflicts, numeric/candidate/UUID normalization, exact strings, Unicode and bounds. HTTP/PostgreSQL tests cover success, replay, corrections, fifth-answer conflict resolution, proposal/history preservation, discovery, live version/readiness, strict parsing, no-op PUT, concurrency and immutable guards. Existing upgrade assertions now expect V7. HTTP captures are wired into the existing local and CI OpenAPI validator.

Actual executed commands, results and any limitations belong to the external verification report accompanying the review package. This document does not assert a successful run before those checks finish. No paid provider calls are required; DEMO and loopback/fake adapters supply verification data.
Final local verification on 2026-11-15: tools/verify.ps1 passed with a fresh clean target, 129 Java tests (zero failures/errors/skips), 18 validator self-tests, 104 validated Schema Objects and 1010 actual HTTP responses across all captures. Thirteen required captures/fixtures were refreshed. No paid provider calls were made. A prior run exposed test-context reuse; another exposed missing confirmation route/Location handling in the existing validator. Both were fixed before the final successful full run. Independent external review is still required.
