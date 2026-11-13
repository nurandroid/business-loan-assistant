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
range first; recognize a completed matching key and replay its saved result
before comparing current dataVersion/state; for an unfinished matching key,
compare the request body and return the operation in progress, or
`IDEMPOTENCY_KEY_CONFLICT` if its body differs; otherwise validate application
existence, expire stale work, check current version and DRAFT/IDLE, enforce one
active operation and reserve cost, and persist the RUNNING operation/key before
commit. A completed replay never calls the model, including after later edits.
Invalid requests reserve no key. A different body for a used key conflicts.
After FAILED, a new key can start a new operation when ordinary preconditions
hold; earlier operations remain in history.

The minimal implementation uses a bounded synchronous provider call outside
database transactions. First commit the RUNNING operation, idempotency mapping,
application `aiStatus=RUNNING`, and (REAL only) budget reservation in one short
transaction. Then invoke TASK-007's bounded adapter. Finally persist the
terminal operation and release/settle its reservation in a second short
transaction. Initial creation returns `201 Created` with `Location` pointing to
the operation, including when the saved outcome is FAILED. A same-key retry
while RUNNING returns `202 Accepted`, the same operation representation and
Location, and never sends a second call. A completed retry returns `201` with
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
Before operation GET, a new extraction, or edit, an expired RUNNING operation
is finalized as FAILED with `PROCESSING_INTERRUPTED`; no automatic provider
retry occurs. A late provider completion cannot overwrite a terminal operation
or clear the RUNNING status of a newer operation. Exact SQL/locking mechanics
are implementation choices, with terminal compare-and-set and application
association required.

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

When provider usage is known, settle by replacing the reservation with a cost
estimate computed from reported usage and the locally configured, versioned
price schedule for the pinned model, including counted sends as applicable.
Save the pricing version and both rates on the operation so later price changes
do not rewrite history. Confirm the schedule before enabling REAL. This is an
estimate, not a provider invoice.
If a send may have reached the provider but usage is unavailable, retain the
reservation as accounted unknown cost; do not release it as zero. Release a
reservation only when it is known that no provider send occurred. Budget
exhaustion blocks before network I/O with a documented safe error. A top-up or
budget-setting control API is outside this task.

Expose per-operation accounting as `NOT_APPLICABLE` (DEMO), `RESERVED`,
`SETTLED`, or `UNKNOWN`, with nullable reserved/estimated USD amounts and the
input/output per-million prices pinned for that operation when REAL. Reservation
and settlement history is durable; estimates are not provider charges.

## Errors and statuses

Use the existing safe `{code,message,fieldErrors}` envelope for request and
resource errors. Add `AI_EXTRACTION_NOT_FOUND` to the existing GET not-found
family. Existing codes apply to malformed input, version conflict, key
conflict/in-progress and invalid application state. Budget exhaustion and
provider failure are operation outcomes: the newly stored operation returns
201 as FAILED. Return 415 for unsupported media type and existing safe 500 for
unexpected failures. See OpenAPI for statuses and schemas.

## Acceptance

- Only docs and OpenAPI change; no code, SQL, dependencies, tests, paid calls,
  or implementation are part of TASK-008.
- The OpenAPI document defines both endpoints, strict request, operation
  result/error representations, locations and response/error codes.
- Documented ordering makes range errors precede idempotency lookup, completed
  replay precede state/version checks, and RUNNING retries avoid duplicate calls.
- Budget persistence/concurrency/unknown usage and 60-second recovery semantics
  are explicit enough for independent implementation review.

## Verification record

`docker run --rm -v "${PWD}:/workspace:ro" loan-assistant-openapi-validator`
passed on 2026-11-13: OpenAPI 3.1 structure and 49 Schema Objects valid.
`git diff --check` passed. Changes are limited to Markdown documentation and
`docs/api/openapi.yaml`; Java/PostgreSQL/HTTP tests are not applicable because
this task defines a future contract without implementation. No paid API call was
made. Independent review is pending.
