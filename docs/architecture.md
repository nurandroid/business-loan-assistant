# Architecture

## Runtime and database ownership

One Java 21 / Spring Boot 3.5.16 application runs with PostgreSQL 17.12.
Compose publishes the application on loopback and keeps PostgreSQL private.
A named volume retains data. Datasource settings come from environment variables.

Flyway V1 creates `project_metadata`; V2 adds `application_drafts` and
`application_creation_keys`. V1 is unchanged. Hibernate retains
`ddl-auto=validate`; the draft repository uses parameterized JDBC SQL.
Flyway and PostgreSQL constraints own these tables; Hibernate does not validate
JDBC-only table mappings.

## Implemented request path (TASK-004)

Strict Jackson parsing produces a `CreateApplicationRequest` DTO. It rejects
unknown/duplicate properties, wrong types, non-int32 integers, and trailing
tokens. Decimal tree mode parses amounts directly as BigDecimal without double.

`ApplicationController` checks a single canonical UUID key, then invokes
`ApplicationRequestValidator`. Strings are stripped before blankness and UTF-16
length checks. Requiredness, numeric bounds and kopeck precision are validated;
money is canonicalized to scale 2 without rounding. All validation precedes
the transaction, so invalid requests cannot reserve keys.

`ApplicationService` coordinates creation and replay. `ApplicationRepository`
uses JDBC on the transaction-bound connection and maps persisted response DTOs.
GET validates its UUID and reads the saved representation.
`ApiExceptionHandler` returns safe contract errors. No operation invokes AI.

## Transaction and idempotency

The public service create method is one READ COMMITTED transaction. It attempts
`INSERT ... ON CONFLICT DO NOTHING` into the UUID-keyed creation table,
referencing a new application UUID. A deferred foreign key requires the draft
to exist at commit. The draft is inserted and read back before the service
returns; Spring commits before the controller emits 201 and Location.

Only the reservation INSERT uses transaction-local `lock_timeout = '10ms'`.
A same-key uncommitted insert blocks on PostgreSQL uniqueness and reaches
SQLSTATE 55P03, translated to `409 OPERATION_IN_PROGRESS`. Spring rolls back
that transaction. Successful reservation SQL is followed by resetting the
timeout to zero. This bounds lock waiting, not total HTTP latency.

For a committed key, the INSERT does nothing. The next READ COMMITTED statement
loads the original draft and compares all seven normalized fields, including
money at scale 2. Equal data replays its ID, timestamp, representation, Location
and 201; different data conflicts. This immutable saved draft is the durable
operation result. Keys do not expire.

Unique UUID keys and the deferred FK coordinate across processes and restarts.
Rollback removes both records, even after either write. No committed PROCESSING
state, JVM lock, hash collision or recovery worker is needed.
The only stored states are DRAFT / IDLE, version 1, RUB, and null verdict.

## Verification and future scope

The original PostgreSQL foundation test remains intact. New real-HTTP tests use
PostgreSQL Testcontainers, latches for overlap, and a test-only repository spy
for rollback. JUnit captures actual responses; isolated Docker tooling checks
full OpenAPI 3.1 validity and response schemas, formats, exact decimals and
Location. GitHub Actions runs both checks. See [verification](api/verification.md).

Only the health Actuator endpoint is exposed. There is no editing, subsequent
version history, clarification, confirmation, analysis, manager action,
authorization, UI or OpenAI integration. No OpenAI key is required.
Those workflows remain planned in [requirements](requirements.md) and
[decisions](decisions.md).

## Planned draft versioning (TASK-005)

TASK-005 specifies but does not implement `PUT /api/applications/{id}` and
`GET /api/applications/{id}/versions/{dataVersion}`. The stable application ID
owns sequential immutable snapshots of the seven input fields. Creation is
version 1; content edits advance the version, normalized no-ops do not, and
`createdAt` remains unchanged. PUT uses expected-version concurrency and
durable, operation-scoped idempotency. Its mutation, snapshot and saved result
must be atomic. A future migration backfills version 1 from existing TASK-004
drafts and preserves creation-key replay. See
[versioning contract](api/application-versioning.md); existing migration files
remain unchanged.
