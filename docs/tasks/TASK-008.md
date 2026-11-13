# TASK-008 — Application-linked AI extraction operation contract

## Goal and scope

Specify the first persisted AI operation for extracting an explicitly stated
monthly RUB revenue from one immutable application snapshot, using the
TASK-007 `MonthlyRevenueExtractor`. This task changes documentation and
OpenAPI only. It adds no implementation, migration, dependency or paid call.
The endpoint is a technical extraction step, not a credit verdict, completed
application, manager queue item, dialogue or general job system.

## Endpoints

- `POST /api/applications/{id}/ai-extractions` starts or replays an extraction.
- `GET /api/applications/{id}/ai-extractions/{operationId}` reads its current
  representation and never calls the model.

Both identifiers are UUIDs. The POST requires `Idempotency-Key` (UUID), scoped
to starting extraction for this application. Its strict JSON body contains
only required `dataVersion`, an integer from 1 through 2147483647. Malformed
JSON, duplicate/unknown properties, null, or a non-integer type is
`INVALID_REQUEST`. A numeric integer outside the range is
`VALIDATION_FAILED`, checked before key recognition. The server does not accept
source text or a mode field.

The operation owns a UUID and immutable `applicationId`, `dataVersion`, purpose
`MONTHLY_REVENUE_EXTRACTION`, and server-selected mode `DEMO` or `REAL`. Input
is `businessDescription` from that saved snapshot. A new operation is allowed
only for the current version of an existing `DRAFT`/`IDLE` application. Trying
to start an unprocessed historical version returns `DATA_VERSION_CONFLICT`.
Only one operation may be active for an application.

## Idempotency and processing order

For a syntactically valid UUID key: validate body syntax/types and dataVersion
range first; then recognize the key and compare its stored request body.
Different content always returns `IDEMPOTENCY_KEY_CONFLICT` and never authorizes
a new call. A completed matching key replays its saved result before checking
current version/state or available budget; replay never calls the model, even
after later edits or budget exhaustion.

For a matching RUNNING key, atomically check expiry using database time before
choosing the response. If age is under 60 seconds, return `202` with the same
operationId/Location and no second call. If expired, atomically finalize it as
FAILED/`PROCESSING_INTERRUPTED`, keep any unknown-cost reservation accounted,
and return `201` with that terminal representation. This same-key POST path
alone performs recovery; GET or another action is not required.

For a new key, check application existence, expire stale active work, then check
current version and DRAFT/IDLE state. Next enforce one active operation and
atomically check/reserve REAL budget with creation of the operation/key. If
available budget cannot cover the full
maximum reservation, return `409 AI_BUDGET_EXCEEDED` with the existing safe
error envelope and empty `fieldErrors`; do not save the new operation or key,
create a reservation, change application state, or call the provider. After
available budget changes, the same previously rejected key is reusable. Budget
administration is manual; no budget-management API is included. Invalid requests
reserve no key. After FAILED, a different key can start a new operation when
ordinary preconditions hold; earlier operations remain in history.

The minimal implementation uses a bounded synchronous provider call outside
database transactions. First commit the RUNNING operation, idempotency mapping,
application `aiStatus=RUNNING`, and (REAL only) budget reservation in one short
transaction. Then invoke TASK-007's bounded adapter. Finally persist the
terminal operation and settle its reservation in a second short transaction.
Initial creation returns `201 Created` with `Location` pointing to
the operation, including when the saved outcome is FAILED. A same-key retry
while RUNNING returns `202 Accepted`, the same operation representation and
Location, only while it has not expired; an expired same-key retry returns
recovered terminal `201` as specified above. A completed retry returns `201` with
the saved terminal representation. A GET returns `200` with current state.
RUNNING representation may change; a terminal result is immutable.

## State and recovery

The operation transitions once from `RUNNING` to `SUCCEEDED` or `FAILED`. The
application remains `DRAFT`; while its active operation runs, its current
representation has `aiStatus=RUNNING`, which makes the existing DRAFT/IDLE-only
PUT reject edits. On terminal completion the application returns to IDLE.
Extracted values/evidence live only on the operation and do not update the
application or append a dataVersion. Older snapshots and saved POST/PUT results
remain unchanged. No create/edit/read endpoint starts extraction implicitly.

An operation is active for at most 60 seconds measured using database time.
Before operation GET, any new extraction, edit, and a matching RUNNING-key POST,
an expired RUNNING operation is finalized as FAILED with
`PROCESSING_INTERRUPTED`; no automatic provider retry occurs. A late completion
transaction uses one atomic currentness check that protects all its writes:
terminal operation result, application aiStatus, and budget reservation
release/settlement. It may commit only if the same associated operation is still
RUNNING and its database-time deadline has not passed. If expired or already
terminal, it changes none of those rows or the budget reservation and cannot
affect a later operation. A possible-send reservation with unknown cost stays
accounted. No background billing reconciliation is added. Exact SQL/locking
mechanics remain implementation choices, subject to these atomic invariants.

## Representation and result

The representation includes `operationId`, `applicationId`, `dataVersion`,
purpose, mode, status, `createdAt`, nullable `completedAt`, nullable duration
milliseconds, nullable result and nullable safe error. It records model,
instruction/schema versions, send count and nullable input/output token counts
when available. `SUCCEEDED` has a result with nullable `monthlyRevenueRub`
and nullable evidence; both are null for unknown/ambiguous revenue and both
are populated for an extracted value. Explicit zero is a value. A populated
amount is exact RUB `BigDecimal`, nonnegative, and has no fractional kopecks;
never round or pass through binary floating point. Evidence must be a nonblank
verbatim continuous substring of the snapshot source. This checks provenance,
not semantic correctness. `FAILED` has a stable safe error code/message and
no result. Never expose credentials, raw provider HTTP data, exception details,
or stack traces. Unknown token counts and unknown cost are null/unknown, never
zero.

GET only finds an operation belonging to the path application. Missing
application remains `APPLICATION_NOT_FOUND`; absent operation or one belonging
to a different application is `AI_EXTRACTION_NOT_FOUND`.

## Demo and real modes

Mode is selected by server configuration: DEMO by default; REAL only by an
explicit server setting. It is saved on every operation and included in its
response/history. Demo has prepared responses for these exact documented
inputs: `Месячная выручка — 900000 рублей. Расходы — 600000 рублей` returns
900000 with that full sentence as evidence; `Выручка пока не указана.` returns
null amount and null evidence. Unsupported text produces a safe FAILED
operation with no invented amount. Demo does not claim an LLM call and consumes
no real budget. REAL uses the existing TASK-007 adapter. Failure in REAL stays
FAILED; it never silently falls back to DEMO.

## Input size and spending guard

The snapshot description limit is 10000 UTF-16 code units. Future integration
must raise TASK-007's current 2000-unit adapter limit to 10000 and send the
complete saved description without truncation. Recalculate the conservative
per-send input-token reservation for the maximum source, instruction, schema,
and request overhead before enabling REAL operations.

The persistent local REAL-operation budget defaults to USD 5. Store budget,
settled estimates and outstanding reservations in PostgreSQL so restart does
not reset accounting. DEMO reserves nothing. Before any provider send, check
and reserve the whole conservative maximum atomically with the operation. A
database-wide serialization mechanism must ensure concurrent operations for
different applications cannot jointly exceed the cap. An idempotent retry uses
the existing reservation and never reserves again. The maximum reservation
must cover the adapter's two sends and output-token limit.

The one reservation covers the entire logical call, including up to two sends.
Replace it with an estimated cost and release any unused remainder only when
usage is known for every send that may have reached the provider. TASK-007's
usage metadata describes the last received response, not necessarily the whole
logical call. With two sends, that metadata alone cannot prove the cost of the
first; known usage on the second does not settle the reservation. Until complete
per-send accounting exists, retain the entire conservative reservation whenever
any possible send has unknown cost. Do not design per-send ledger tables or a
more complex send-accounting system in this task. Unknown is not zero. Release
the reservation only when no send could have occurred. Save the pricing version
and both rates on the operation so later price changes do not rewrite history.
This is an estimate, not a provider invoice. No background billing
reconciliation is added.

Expose per-operation accounting as `NOT_APPLICABLE` (DEMO), `RESERVED`,
`SETTLED`, or `UNKNOWN`, with nullable reserved/estimated USD amounts and the
input/output per-million prices pinned for that operation when REAL. Reservation
and settlement history is durable. `UNKNOWN` retains the full logical-call
reservation. Estimates are not provider charges.

## Errors and statuses

Use the existing safe `{code,message,fieldErrors}` envelope for request and
resource errors. Add `AI_EXTRACTION_NOT_FOUND` to the existing GET not-found
family and `AI_BUDGET_EXCEEDED` to the existing 409 conflict response, with
`fieldErrors: []`. An insufficient-budget request saves no operation/key and
creates no reservation; its rejected key remains reusable. Completed matching
replays return their saved result regardless of budget. Provider failure is a
saved operation outcome: it returns 201 as FAILED. Return 415 for unsupported
media type and existing safe 500 for unexpected failures. See OpenAPI for
statuses and schemas.

## Draft response schemas

The current-draft GET uses a schema permitting `aiStatus` IDLE or RUNNING.
Creation POST and replacement PUT saved/replayed responses, plus historical
version GET, use a schema requiring `aiStatus` IDLE. Creation/edit replay
responses remain the original saved representation; active processing never
rewrites them or historical snapshots.

## Acceptance

- Only docs and OpenAPI change; no code, SQL, dependencies, tests, paid calls,
  or implementation are part of TASK-008.
- The OpenAPI document defines both endpoints, strict request, operation
  result/error representations, locations and response/error codes.
- Documented ordering makes range errors precede idempotency lookup, completed
  replay precede state/version/budget checks, expired RUNNING same-key POSTs
  recover without GET/model calls, and content conflicts never call a model.
- Insufficient budget returns 409 without operation/key/reservation/state writes;
  a previously rejected key is reusable after a manual budget change.
- Budget persistence/concurrency/unknown usage and 60-second recovery semantics
  are explicit enough for independent implementation review.
- Late finalization is all-or-nothing across operation, application and budget;
  partial send usage does not settle the full-call reservation.
- Current GET alone accepts RUNNING; saved/replayed and historical responses
  require IDLE.
- Future HTTP checks cover post-expiry same-key POST without GET, two sends with
  usage only on the second, late completion after expiry and a new launch,
  insufficient-budget rejection/key reuse, and current-vs-saved/history schemas.

## Verification record

The original TASK-008 check passed OpenAPI 3.1 structure and 49 Schema Objects
on 2026-11-13. TASK-008-FIX-1 passed the full project OpenAPI validator
(OpenAPI 3.1, 50 Schema Objects), `git diff --check`, and a schema-aware check
of all embedded examples. The schema check also confirmed that a RUNNING draft
passes `CurrentApplicationDraft` and fails `ApplicationDraft`. Java/build,
Compose, runtime/PostgreSQL tests and paid API calls were not run. Changes remain
limited to Markdown documentation and OpenAPI; implementation behavior is
future work.
