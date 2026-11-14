# TASK-009 — Persisted AI extraction operations

## Scope

Implemented TASK-008's POST/GET monthly revenue extraction contract, V4
persistence, DEMO/REAL server modes, durable PostgreSQL budget, 60-second
DB-time recovery and current-draft RUNNING projection. No dialogue, credit
analysis, manager workflow, UI, administrative REST endpoint or paid call was
added. V1–V3 remain unchanged.

## Transaction design

`ai_extractions` owns the operation, immutable snapshot reference and unique
application-scoped idempotency key. Its partial unique index protects one
RUNNING operation. `ai_budget` owns one persistent default $5 limit. New work
locks the application, then the budget row for REAL, and commits the operation,
key, reservation and `ai_status=RUNNING` together. The model runs after commit.
Finalization takes the same locks and one DB-time conditional SQL transition;
if the operation is no longer RUNNING or is past 60 seconds, no result, draft
state or accounting write occurs. Recovery takes the same locks and transitions
only an expired RUNNING operation to FAILED/PROCESSING_INTERRUPTED. A late
provider completion cannot affect a new operation. Waiting is bounded to 3s.

## Reservation and accounting

The pinned gpt-5.4-mini model has a 400,000-token context window. Using that
entire input ceiling and the adapter's 512 output-token limit for each of at
most two sends, at $0.75/$4.50 per million tokens, yields:

`2 * (400000 * 0.75 + 512 * 4.50) / 1000000 = $0.604608`.

This conservative reserve fits the local $5 limit and covers the full
10,000-UTF-16-unit source, fixed instruction/schema and request overhead. It
is not an expected cost. Standard rates and pricing version are stored on each
REAL operation. One send with complete usage settles an upward-rounded
estimate; a proven zero-send failure settles zero. Incomplete usage, including
two sends with counts only for the second, retains the whole reserve as UNKNOWN.
The limit is created only by V4; a documented SQL update changes it later
without resetting history. DEMO has no reservation or network request.

## Verification

- Corretto 21 `./mvnw.cmd -B clean verify`: 44 tests, zero failures, errors or
  skips. Includes real PostgreSQL/HTTP DEMO, REAL through a loopback stub of the
  official SDK adapter, controlled concurrency and late completion, and a
  populated V3→V4 migration with old POST/PUT replay.
- OpenAPI validator self-test: 10 checks passed. OpenAPI 3.1 and 50 Schema
  Objects valid. Combined 290 actual HTTP responses validated, including 202
  active and terminal operation payloads, with exact Location checks.
- `./tools/verify-task009-compose.ps1`: isolated project
  `bla-task009-2bbe609f` passed DEMO POST/GET/replay and persistence after
  restarting both services. Its own named volume was retained; no other
  project or volume was changed.
- A second application context in the migration test confirmed a changed
  server mode still replays the original DEMO operation, retains a manual
  budget-limit change and an UNKNOWN REAL reservation, and rejects new work
  when the retained amount exhausts the limit.

No real provider request, credential, merge or publication occurred. Independent
review and architect acceptance are pending.

## TASK-009-FIX-1 — Independent expiry recovery

Review found that a new POST or PUT could recover an expired operation and then
throw `ApiException` in the same transaction. The conflict rollback also undid
the recovery. Recovery now commits in a separate short transaction after valid
request parsing and field validation. A subsequent action acquires a new
application lock and rechecks its key, version, state and budget. PUT retains
completed-key replay before current-state checks. If expiry crosses the phase
boundary, the action rolls back and repeats the separate recovery phase.
`TransactionTemplate` makes these boundaries explicit; there is no
`REQUIRES_NEW` nested under an application lock and no blanket `noRollbackFor`.
Finalization still uses the same DB-time conditional transition and lock order.

HTTP/PostgreSQL regressions seed an expired REAL RUNNING operation, then reject
separate stale PUT, stale extraction POST and insufficient-budget REAL POST
requests. Immediately after each response, direct SQL confirms the old
FAILED/PROCESSING_INTERRUPTED result, IDLE draft and retained UNKNOWN reserve,
with no rejected key, operation or snapshot and no SDK-server request. A live
operation remains RUNNING/RESERVED on a rejected stale request. Existing success,
replay, concurrency and late-completion paths remain covered.

Verification on Corretto 21: `./mvnw.cmd -B clean verify` passed 46 tests with
no failures, errors or skips. The isolated OpenAPI validator passed 10 negative
regressions, OpenAPI 3.1 structure, 50 Schema Objects and 298 freshly captured
HTTP responses. `git diff --check` passed. No migration was changed and no
paid provider request was made. This fix is a separate executor commit; merge
and publication remain pending independent review and architect acceptance.

## TASK-009-FIX-2 — Bound interphase action attempts

The architect limited each HTTP request to three internal business-action
attempts when another expired operation appears between recovery and action.
POST and PUT now stop after the third failed attempt, commit one final separate
recovery, and return `409 OPERATION_IN_PROGRESS` with empty `fieldErrors` and a
safe retry message. No fourth action or provider call occurs. The existing
application-row lock timeout remains in force for every short transaction.

The HTTP/PostgreSQL regression suite injects an expired REAL RUNNING operation
through a separate committed connection at the exact action-lock boundary.
One injection permits POST and PUT to recover and succeed on their second
action attempt. Three successive injections cause finite 409 responses. Direct
SQL verifies each old operation becomes FAILED/PROCESSING_INTERRUPTED, the
draft returns to IDLE, UNKNOWN reserves stay accounted, and rejected actions
leave no new key, operation, snapshot or reservation. The local extractor's
call count is zero on exhausted requests. The tests use no clock sleep, paid
API call, public endpoint or production race switch.

Corretto 21 `./mvnw.cmd -B clean verify` passed 50 tests with no failures,
errors or skips. The isolated OpenAPI validator passed 10 self-tests, OpenAPI
3.1 structure, 50 Schema Objects and 306 freshly captured HTTP responses,
including the controlled race responses. `git diff --check` passed. No
migration or provider integration setting changed. This fix remains unmerged
and unpublished pending independent review and architect acceptance.
