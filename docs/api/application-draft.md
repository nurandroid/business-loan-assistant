# Application Draft API Contract

Status: implemented by TASK-004. See [verification](verification.md) for automated and Compose checks.

## Scope

The API creates and reads an initial application draft. It does not start a dialogue or AI analysis. A draft is not in the manager's completed-application queue. Currency is fixed to RUB. There is no currency input.

Authentication is not provided for the local demonstration. A demonstrative role switch is not an access-control mechanism.

## Create a draft

`POST /api/applications` accepts `application/json` and requires one UUID `Idempotency-Key` header. Duplicate header values, malformed UUIDs, missing headers, malformed JSON, duplicate JSON property names, unknown properties, nulls, wrong JSON types, and values outside representable numeric types are rejected. Unknown JSON fields are forbidden.

All request fields are required:

| Field | Rule |
| --- | --- |
| `businessName` | String, trimmed at both ends, non-empty, at most 200 UTF-16 code units after trimming |
| `industry` | String, trimmed at both ends, non-empty, at most 200 UTF-16 code units after trimming |
| `businessAgeMonths` | 32-bit integer, 0 through 2,147,483,647 |
| `requestedAmount` | JSON number from 300,000 through 5,000,000 RUB inclusive and a multiple of 0.01 |
| `termMonths` | Integer from 6 through 36 inclusive |
| `loanPurpose` | String, trimmed at both ends, non-empty, at most 1,000 UTF-16 code units after trimming |
| `businessDescription` | String, trimmed at both ends, non-empty, at most 10,000 UTF-16 code units after trimming |

The server normalizes strings with Java `String.strip()`, which removes leading and trailing characters recognized by `Character.isWhitespace`. It preserves interior text and does not promise to remove every character that may look like whitespace. After normalization, the server checks non-emptiness and length with Java `String.length()`, in UTF-16 code units. Thus a supplementary character such as an emoji counts as two units. These are server-side checks; ordinary JSON Schema string length constraints cannot fully express validation after this normalization. The input OpenAPI schemas therefore do not set `minLength` or `maxLength` for these strings. `businessDescription` need not contain financial indicators. Their absence is not a validation error. Business age and purpose are not automatic Java rejection rules; age zero is valid for draft creation.

All four string fields (`businessName`, `industry`, `loanPurpose`, and
`businessDescription`) must contain neither U+0000 nor unpaired UTF-16
surrogates. A high surrogate must be immediately followed by a low surrogate;
a low surrogate cannot occur alone. Valid pairs, including emoji, are allowed.
These checks reject input before the service transaction and JDBC, returning
`400 VALIDATION_FAILED` with the affected field in `fieldErrors`. The key is
not reserved and can be reused with valid data. If the parser rejects malformed
JSON (for example, an invalid Unicode escape), the result remains
`400 INVALID_REQUEST`.

This architect-approved input clarification does not change `String.strip()`
normalization. No internal character is replaced or removed, no Unicode
normalization is applied, and other control characters are not generally banned.

The request amount is a JSON number (not a quoted string), parsed directly as Java `BigDecimal` without an intermediate `double`. The server checks `stripTrailingZeros().scale() <= 2`, with no silent rounding. This is equivalent to requiring the numeric value to be a multiple of one kopeck: `300000`, `300000.00`, and `300000.000` are valid and equivalent for idempotency; `300000.001` is rejected. OpenAPI `multipleOf: 0.01` expresses this numeric constraint; the count of printed trailing zeroes is not limited.

On success, return `201 Created`, `Location: /api/applications/{id}`, and the persisted representation shown below. The response has `dataVersion: 1`, `lifecycleStatus: DRAFT`, `aiStatus: IDLE`, `aiVerdict: null`, `currency: RUB`, and a UTC RFC 3339 `createdAt`. `dataVersion` is the business-data snapshot version, not a JPA optimistic-lock version. Future editing and historical reads are specified separately in the [planned versioning contract](application-versioning.md).

## Idempotency and atomicity

The key is unique for the create-application operation within one application instance and is stored in PostgreSQL without automatic expiry. A request with the same key and equivalent normalized request data returns the same persisted application, same id, same `Location`, and status `201`. Equivalence ignores JSON property order, trimmed edge whitespace, and equivalent decimal notation.

Reusing a completed key with different normalized data returns `409 IDEMPOTENCY_KEY_CONFLICT`. For concurrent requests with the same key, this contract chooses `409 OPERATION_IN_PROGRESS` for the request that cannot return the completed result immediately. Once the first operation completes, a retry returns its stored result.

Invalid requests do not reserve keys. A technical failure must not leave a second application or a permanently occupied key. Completed actions must still be recognized after application restart. The database must enforce key uniqueness and atomically commit the completed idempotency outcome with exactly one created application. Failure/rollback must leave neither a partial application nor an unrecoverable key reservation. This contract specifies guarantees only; schema, locking, and algorithm belong to the implementation task.

## Read a draft

`GET /api/applications/{id}` is implemented by TASK-004 and returns `200` with the persisted current draft representation (version 1 in the current implementation). A syntactically valid UUID that does not identify an application returns `404 APPLICATION_NOT_FOUND`. A malformed UUID returns `400 INVALID_REQUEST`. After the planned versioning work is implemented, this endpoint returns the latest snapshot; see the [versioning contract](application-versioning.md).

## Error representation

All errors use this JSON shape:

```json
{
  "code": "VALIDATION_FAILED",
  "message": "Request validation failed",
  "fieldErrors": [
    { "field": "businessName", "message": "must not be blank" }
  ]
}
```

`fieldErrors` is an empty array for errors not tied to fields. Only `code` is a stable machine contract; English message wording is not stable. Responses never expose stack traces, SQL, or secrets.

| HTTP | Code | Meaning |
| --- | --- | --- |
| 400 | `INVALID_REQUEST` | Syntax, JSON type/shape, unknown or duplicate property, malformed UUID, or missing/invalid/duplicate idempotency header |
| 400 | `VALIDATION_FAILED` | Requiredness, blank string, length, range, or decimal precision |
| 404 | `APPLICATION_NOT_FOUND` | Valid UUID does not exist |
| 409 | `IDEMPOTENCY_KEY_CONFLICT` | Completed key reused with different normalized data |
| 409 | `OPERATION_IN_PROGRESS` | Same-key operation has not completed |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | Request media type is not supported |
| 500 | `INTERNAL_ERROR` | Unexpected internal failure |

## Examples

Create request (header omitted here for readability):

```http
POST /api/applications HTTP/1.1
Content-Type: application/json
Idempotency-Key: 6f6a7890-1234-4abc-8def-0123456789ab

{
  "businessName": "North Star Bakery",
  "industry": "Food production",
  "businessAgeMonths": 0,
  "requestedAmount": 300000.00,
  "termMonths": 6,
  "loanPurpose": "Purchase of initial equipment",
  "businessDescription": "A new bakery preparing to begin operations. Financial details will be clarified later."
}
```

String edge normalization example: a request value such as `"  North Star Bakery  "` is stored as `"North Star Bakery"`. For the 200-unit `businessName` boundary, 198 ASCII `a` characters followed by one emoji have length 200 after trimming and pass; 199 ASCII `a` characters followed by one emoji have length 201 and fail. This illustrates UTF-16 `String.length()` counting the emoji as two units. Trimming follows `Character.isWhitespace`, not visual appearance alone.

Amount precision examples: `300000`, `300000.00`, and `300000.000` are accepted and compare as the same amount for idempotency. `300000.001` is rejected; the server does not round it.

Successful response:

```http
HTTP/1.1 201 Created
Location: /api/applications/6f6a7890-1234-4abc-8def-0123456789ab
Content-Type: application/json

{
  "id": "6f6a7890-1234-4abc-8def-0123456789ab",
  "dataVersion": 1,
  "lifecycleStatus": "DRAFT",
  "aiStatus": "IDLE",
  "aiVerdict": null,
  "currency": "RUB",
  "businessName": "North Star Bakery",
  "industry": "Food production",
  "businessAgeMonths": 0,
  "requestedAmount": 300000.00,
  "termMonths": 6,
  "loanPurpose": "Purchase of initial equipment",
  "businessDescription": "A new bakery preparing to begin operations. Financial details will be clarified later.",
  "createdAt": "2026-11-13T09:30:00Z"
}
```

Read request and response:

```http
GET /api/applications/6f6a7890-1234-4abc-8def-0123456789ab HTTP/1.1
```

```http
HTTP/1.1 200 OK
Content-Type: application/json

{
  "id": "6f6a7890-1234-4abc-8def-0123456789ab",
  "dataVersion": 1,
  "lifecycleStatus": "DRAFT",
  "aiStatus": "IDLE",
  "aiVerdict": null,
  "currency": "RUB",
  "businessName": "North Star Bakery",
  "industry": "Food production",
  "businessAgeMonths": 0,
  "requestedAmount": 300000.00,
  "termMonths": 6,
  "loanPurpose": "Purchase of initial equipment",
  "businessDescription": "A new bakery preparing to begin operations. Financial details will be clarified later.",
  "createdAt": "2026-11-13T09:30:00Z"
}
```

Validation error:

```http
HTTP/1.1 400 Bad Request
Content-Type: application/json

{
  "code": "VALIDATION_FAILED",
  "message": "Request validation failed",
  "fieldErrors": [
    { "field": "requestedAmount", "message": "must be between 300000 and 5000000 RUB" },
    { "field": "termMonths", "message": "must be between 6 and 36" }
  ]
}
```

Conflict error:

```http
HTTP/1.1 409 Conflict
Content-Type: application/json

{
  "code": "IDEMPOTENCY_KEY_CONFLICT",
  "message": "Idempotency key was already used for different data",
  "fieldErrors": []
}
```

Unknown application:

```http
HTTP/1.1 404 Not Found
Content-Type: application/json

{
  "code": "APPLICATION_NOT_FOUND",
  "message": "Application was not found",
  "fieldErrors": []
}
```
