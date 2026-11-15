# Manager review workflow (TASK-018)

A review identifies one **SUCCEEDED CREDIT_ANALYSIS operation**, including pre-V9
analyses. It fixes applicationId, dataVersion, analysisOperationId, confirmationId
and productVersion from the saved analysis. All three verdicts are eligible.
Multiple successful reports for an application are separate reviews with independent
reviewStatus. No latest-confirmation/report or active-product substitution occurs.

reviewStatus is independent of lifecycleStatus, aiStatus, verdict and dataVersion.
MANAGER_DEMO is a server-selected demo actor, not authentication. CLOSE ends manager
consideration; it is not credit approval or refusal. No assignment, reopening,
comment editing, new AI behavior, UI or real employees are included.

## Reads

- `GET /api/manager/reviews?scope=current|all&status=NEW|IN_PROGRESS|CLOSED` returns
  a full array. Defaults: current dataVersion, all statuses. Sort: analysisCompletedAt
  ASC, analysisOperationId ASC. Empty result: 200 []. Unknown/repeated query names:
  400 INVALID_REQUEST; invalid/empty values: 400 VALIDATION_FAILED with fieldErrors.
  Names and values are case-sensitive. Business fields come from application_versions.
  One SQL projection loads no full dialogue/report and avoids N+1.
- `GET /api/manager/applications/{id}/reviews/{operationId}` returns applicationVersion,
  the complete attempt via confirmation.attemptId, confirmation, saved analysis
  (report, loanTerms, repaymentPlan), reviewStatus, ordered actions, currentDataVersion
  and isCurrentDataVersion. All queries use one read-only REPEATABLE_READ snapshot.
  attempt.facts remains the AI proposal; confirmation.facts remains the accepted/corrected
  facts, for example proposal 900000 versus confirmation 700000.
- `GET /api/manager/applications/{id}/reviews/{operationId}/actions/{actionId}` returns
  the original immutable action body after later CLOSE, PUT and restart.

All routes are application-scoped. Unknown application: APPLICATION_NOT_FOUND.
No scoped successful CREDIT_ANALYSIS (also RUNNING/FAILED/other purpose): REVIEW_NOT_FOUND.
No action in an existing scoped review: MANAGER_ACTION_NOT_FOUND. These errors are
404. GET creates no rows, calls no AI/recovery, registers no product and recalculates
no schedule. Historical materials remain readable.

## Commands and input

`POST /api/manager/applications/{id}/reviews/{operationId}/take` allows NEW → IN_PROGRESS.
`POST .../close` allows NEW → CLOSED or IN_PROGRESS → CLOSED. No other transition is
allowed. Expected-state mismatch and forbidden transitions return REVIEW_STATE_CONFLICT.

Both require exactly one UUID Idempotency-Key, application/json and a strict object:

```json
{"expectedDataVersion":1,"expectedReviewStatus":"NEW","comment":"Ready to review"}
```

expectedDataVersion is a positive int32. expectedReviewStatus is NEW, IN_PROGRESS or
CLOSED. TAKE accepts omitted/null/blank comment as null. CLOSE requires a nonblank
string. Comments allow at most 2000 UTF-16 code units in the **original** before Java
strip(), prohibit NUL and unpaired surrogates, and allow valid pairs. The normalized
strip() result retains internal content without truncation. JSON Schema maxLength
counts code points; the server additionally enforces UTF-16 units. Client actor/time,
verdict, rate, confirmationId and productVersion are rejected.

Malformed JSON, unknown/duplicate fields, invalid types/UUIDs: 400 INVALID_REQUEST.
Invalid ranges/enums/comments: 400 VALIDATION_FAILED with fieldErrors. Static input
validation precedes replay. Existing 415 and safe 500 handling remains unchanged;
errors do not expose SQL, internal exceptions or user texts.

Success is 201 with the saved action object and Location
`/api/manager/applications/{id}/reviews/{operationId}/actions/{actionId}`.
It represents this command's result, not freshly assembled review materials.

## Replay and concurrency

Namespace: applicationId + MANAGER_ACTION + key, shared by TAKE/CLOSE and all
operationIds in an application. Identity includes operationId, action,
expectedDataVersion, expectedReviewStatus and normalized comment. Matching replay
returns the saved **201, Location and exact body** before live version/state checks,
including after subsequent CLOSE, PUT or restart. Another valid identity with the
same key returns IDEMPOTENCY_KEY_CONFLICT. Rejected actions consume no key.

Each new action uses one short READ_COMMITTED transaction: completed replay lookup,
existing application row lock (3-second bound), replay recheck, scoped successful
analysis/current version, expected version and status/transition checks, then atomic
action/key/HTTP-result insertion. Lock timeout returns OPERATION_IN_PROGRESS. No AI
budget lock, recovery, provider call or active-product check participates. Another
RUNNING AI operation on the same current version does not block manager actions.

PUT and actions serialize on the same row. If meaningful PUT commits first, new
actions return DATA_VERSION_CONFLICT. If an action commits first, a subsequent
otherwise permitted PUT retains it as historical. No-op PUT preserves currentness.
Historical reads and replay remain available, but new historical actions are forbidden.
An active product change does not invalidate a report on the current dataVersion.
A new successful report starts NEW and never inherits another report's status.

## Persistence and verification

V9 adds manager_actions and manager_action_results. No mutable aggregate is needed:
no action means NEW, TAKE means IN_PROGRESS, CLOSE means CLOSED. PostgreSQL assigns
createdAt; a unique action_order determines history even with tied timestamps.
FKs, unique/check constraints and an insert guard validate the exact successful
analysis binding and previous state. Both tables reject UPDATE/DELETE. A deferred
reverse constraint requires a completed 201 replay row at commit; replay insertion
validates its Location/body against the action. V1–V8 and prior snapshots,
confirmations, reports, repayment plans, budgets and HTTP results remain untouched.

ManagerReviewHttpIntegrationTest covers the public contract, Unicode, all verdicts,
full materials, read snapshots, exact replay, deterministic PostgreSQL lock races,
PUT serialization, rollback and database guards. ManagerReviewUpgradeIntegrationTest
covers populated V8→V9 preservation, restart/replay, changed product and multiple
independent reports. Fresh target/http-manager-review-samples.json captures join
verify.ps1 and GitHub Actions; validator self-tests reject missing/extra fields,
wrong transitions and wrong Location. Tests use local DEMO/mock adapters, never paid AI.
