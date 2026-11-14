# Application Draft Versioning Contract

Status: TASK-005 contract implemented by TASK-006.
The existing POST and GET remain implemented by TASK-004. Shared field
normalization and error details are defined in the [initial draft contract](application-draft.md).

## Version model

The application UUID remains stable. `dataVersion` is a positive int32 sequence
for immutable snapshots of the seven input fields: businessName, industry,
businessAgeMonths, requestedAmount, termMonths, loanPurpose and
businessDescription. Creation establishes version 1. Each content change
creates exactly the next version; prior snapshots never change. A normalized
replacement equal to the current seven fields is a no-op and does not advance
the version. `createdAt` remains the time the application was created.

Only DRAFT / IDLE applications can be edited. Every snapshot representation
uses its own fields and version, the original application `createdAt`, RUB,
DRAFT, IDLE and a null verdict. This describes the draft snapshot, not a future
current-process state. There is no version-list endpoint, report, or AI attempt.

## Replace the current draft

`PUT /api/applications/{id}` is implemented. It requires one
UUID `Idempotency-Key` and `application/json`. The body is a full replacement:
all seven required non-null input fields from POST plus required
`expectedDataVersion`, a required JSON integer from 1 through 2,147,483,647
inclusive. A syntactically valid integer value outside this range, including
`0`, `-1`, and `2147483648`, returns `400 VALIDATION_FAILED` with a
`fieldErrors` entry for `expectedDataVersion`. An int32 overflow for this field
is a range validation failure, not `INVALID_REQUEST`. Malformed JSON and a
wrong JSON type for this field remain `400 INVALID_REQUEST`. Partial updates,
unknown or duplicate JSON properties, and nulls are rejected. The implementation
parses the JSON numeric value separately from checking its
range; binding directly to Java `Integer` before range validation must not
turn an out-of-range integer into `INVALID_REQUEST`. The other seven fields
retain exactly the TASK-004 behavior and rules, unchanged.

OpenAPI `UpdateApplicationRequest.expectedDataVersion` constrains the accepted
value to integer 1 through 2,147,483,647. The HTTP error contract above also
defines how syntactically valid integer values outside the schema range are
reported.

On success, `200` returns the saved application representation in the existing
shape. A no-op returns the existing current representation and version. A
content change returns the newly saved version. `createdAt` does not change.

The UUID key is scoped to an edit operation on one application. A UUID used by
POST or by a PUT for another application identifies a different operation.
PUT processing follows this order:

1. Parse JSON and validate its structure and field types. Malformed JSON and a
   wrong `expectedDataVersion` type return `400 INVALID_REQUEST`.
2. Normalize fields and perform all field validation, including checking
   `expectedDataVersion` is an integer in the inclusive range
   1–2,147,483,647. Range failures return `400 VALIDATION_FAILED` on that
   field. This check occurs before looking up the idempotency key.
3. Recognize the operation by `Idempotency-Key`: return a completed matching
   result, report a content conflict, or report an unfinished operation.
4. For a new operation only, check the application's current state and compare
   `expectedDataVersion` with its current `dataVersion`.
5. Atomically save the operation result, applying a new snapshot only when
   normalized content changed.

Consequently, `expectedDataVersion: 2147483648` returns
`400 VALIDATION_FAILED` even when its key was used by a completed operation.
A completed retry with a valid `expectedDataVersion` returns its saved result
even if the current version has changed since the operation completed. The
same key with a different normalized body or expected version returns `409
IDEMPOTENCY_KEY_CONFLICT`; an unfinished same-key operation returns `409
OPERATION_IN_PROGRESS`.

When an extraction expires between PUT's recovery and edit phases, the edit
transaction rolls back its key and retries after a separate committed recovery.
There are at most three internal edit attempts per HTTP request. If all three
meet concurrent expiry, one final recovery commits without another edit attempt;
PUT returns `409 OPERATION_IN_PROGRESS` with empty `fieldErrors` and a safe
message asking the client to retry. This does not alter completed PUT replay.

For a new operation, a stale version returns `409 DATA_VERSION_CONFLICT`
without changing data or reserving the key. This check applies even to a
no-op. Thus two different keys changing the same expected version cannot lose
an update or create duplicate next versions: after the first change succeeds,
the other is stale. If the first is a no-op, the version remains current and
the other can still apply.

An edit outside DRAFT / IDLE returns `409 INVALID_APPLICATION_STATE`. A
missing application returns `404 APPLICATION_NOT_FOUND`. Input and key errors
retain TASK-004's `code`, `message`, `fieldErrors` envelope and status rules.
Unexpected failures use the existing safe `500 INTERNAL_ERROR` shape.

## Read one immutable version

`GET /api/applications/{id}/versions/{dataVersion}` is implemented.
A valid positive int32 version returns `200` with that snapshot in the
existing application representation. Malformed UUID or version syntax returns
`400 INVALID_REQUEST`. A missing application returns `404 APPLICATION_NOT_FOUND`;
an existing application without that version returns `404
APPLICATION_VERSION_NOT_FOUND`. `GET /api/applications/{id}` returns
the current, latest snapshot.

## Durability and migration requirements

The current draft, any new immutable snapshot, and the completed PUT response
must commit atomically. A failed transaction must leave no partial snapshot or
permanently occupied key. Completed outcomes survive application restart, and
replays return their saved response rather than recomputing it from current
data. Lock waits must be bounded; this contract does not select SQL, lock
ordering, timeout values, or a concurrency algorithm.

V3 gives every existing TASK-004 application a historical
version-1 snapshot containing exactly its stored seven fields and original
`createdAt`, without data loss. It must preserve existing creation-key records
and ensure every completed POST retry continues to return its original version-1
fields and `dataVersion: 1`, even after later edits. Existing migrations are
immutable; see V3__draft_versioning.sql for the SQL migration.

## Verification coverage

TASK-006 automated tests verify:

- Create version 1, edit to version 2, and read both current and historical versions.
- Normalized no-op does not add a version; a stale expected version conflicts even for a no-op.
- Two keys targeting one expected version cannot lose an update or duplicate a version; a first no-op leaves the expected version usable.
- A completed PUT retry after later edits returns its original saved response.
- A completed no-op PUT, followed by a content-changing PUT under another key,
  then a retry of the original no-op key returns the originally saved no-op
  response (the older version), not a response recomputed from current data.
- A completed POST retry after editing still returns original fields and version 1.
- `expectedDataVersion` boundaries: `0`, `-1`, and `2147483648` return
  `VALIDATION_FAILED` on `expectedDataVersion`; `1` and `2147483647` pass range
  validation. Verify range validation separately from the operation's later
  result: for an allowed value that is stale against the current draft, the
  request proceeds to `DATA_VERSION_CONFLICT`; when current, it proceeds to
  apply or no-op successfully. Also verify malformed JSON and a wrong JSON type
  return `INVALID_REQUEST`.
- A completed operation key with `expectedDataVersion: 2147483648` still returns
  `400 VALIDATION_FAILED` before completed-key lookup.
- A completed retry with an in-range `expectedDataVersion` returns its saved
  response after another operation has advanced the current version.
- Existing TASK-004 field validation, normalization, and errors remain
  unchanged while the expected-version range is checked.
- Same-key/different-body conflict; rollback/failure leaves no partial version or stuck key; outcomes survive restart.
- Upgrade a database containing TASK-004 applications and confirm lossless version-1 snapshots and unchanged POST replay behavior.

The current GET and POST retain TASK-004 semantics with durable version-1 POST replay.

## Application-linked extraction (TASK-008 contract)

TASK-008 adds a documentation-only contract for explicit extraction from the
current immutable version. The client supplies that version and an
application-scoped idempotency key; input text comes from the stored snapshot.
A completed retry replays before current-version/state checks. While a new
operation is RUNNING, the current draft reports `aiStatus=RUNNING` and the
existing DRAFT/IDLE edit precondition blocks PUT. The operation result is stored
apart from snapshots; historical versions and saved POST/PUT results retain
their original content and state. See [TASK-008](../tasks/TASK-008.md) and the
[OpenAPI contract](openapi.yaml). No implementation is included here.

The OpenAPI schemas enforce this split: current GET uses `CurrentApplicationDraft`
and permits IDLE/RUNNING; create POST, replacement PUT saved/replayed responses,
and historical GET use `ApplicationDraft` with `aiStatus: IDLE`. Extraction
cannot rewrite any saved POST/PUT response or historical snapshot.

See [architecture](../architecture.md) for storage/lock details and [verification](verification.md) for executable checks.
