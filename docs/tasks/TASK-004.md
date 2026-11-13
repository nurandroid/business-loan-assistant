# TASK-004 — Application Draft API

## Scope and baseline

Implement the approved TASK-003 create/read contract, PostgreSQL storage,
validation, durable idempotency, safe errors and verification. Base main:
`bb74fce08542719f8e99344d48fe1eb66a8ef0c1`. Origin:
https://github.com/nurandroid/business-loan-assistant.git.
The initial working tree was clean. Branch: `task/004-application-draft-api`.
The review target is the commit containing this record; the executor's final
report supplies its exact SHA. This work is neither merged nor published.

## Delivered

- Controller, service, JDBC repository, request/response DTOs, strict parser,
  normalizing validator and common error handler.
- V2 migration with UUID identities, exact numeric money, timestamptz UTC output,
  fixed DRAFT / IDLE, version 1, RUB and null verdict. V1 is unchanged.
- POST 201 with Location, GET 200, persisted normalized representation.
- Persistent idempotency through a unique UUID key, deferred FK and one READ
  COMMITTED service transaction. Only the key INSERT has a local 10 ms lock
  timeout. An unfinished conflicting insert returns OPERATION_IN_PROGRESS;
  a completed equivalent key replays the same result; changed data conflicts.
- Validation before transaction; rollback removes both records after failure.
  No PROCESSING state, JVM coordination, hash key, recovery job or AI call.
- HTTP tests against PostgreSQL Testcontainers; full OpenAPI 3.1 validation,
  response-schema verification, CI steps and updated operating documentation.

See [architecture](../architecture.md) for the transaction/request path and
[verification](../api/verification.md) for commands and coverage boundaries.

## Local verification — 2026-11-13

The sandbox shell initially ignored the requested D: working directory and
started in C:\. Standard escalated commands with explicit Set-Location provided
repository and Docker access. No Git reinitialization was performed.

JDK verified at
`C:\Users\Gulfira\AppData\Local\Temp\codex-task001-amazon-corretto-21\jdk21.0.13_0`:
Amazon Corretto 21.0.13. JAVA_HOME and PATH changed only in command processes.
Docker Server 29.9.2 was available.

| Check | Command / result |
| --- | --- |
| Java 21 build and PostgreSQL tests | `.\mvnw.cmd -B clean verify` — BUILD SUCCESS, 8 test methods, 0 failures/errors/skips, including the original TASK-001 test |
| Isolated validator build | `docker build -t loan-assistant-openapi-validator tools/openapi` — passed |
| Specification only | `docker run --rm -v "${PWD}:/workspace:ro" loan-assistant-openapi-validator` — OpenAPI 3.1 VALID with openapi-spec-validator 0.7.2 |
| Specification and actual HTTP schemas | Same docker command with `--responses target/http-contract-samples.json` — VALID, 91 responses: 200 × 1, 201 × 23, 400 × 61, 404 × 1, 409 × 2, 415 × 1, 500 × 2 |
| Compose configuration | `docker compose -p bla-task004 -f compose.yaml config --quiet` — passed |
| Compose runtime | `APP_PORT=18084` (process environment), `docker compose -p bla-task004 -f compose.yaml up --build -d` — built and healthy |
| Persistence | POST 201 → GET 200 → `docker compose -p bla-task004 -f compose.yaml restart` (app and database) → same-key POST 201 → GET 200; response content and Location unchanged |
| Cleanup | `docker compose -p bla-task004 -f compose.yaml down` — stopped only the isolated project; `docker volume inspect bla-task004_postgres-data` confirmed its retained volume |
| Whitespace and scope | `git diff --cached --check`; V1 unchanged; no secret or unrelated capability added |

Compose used the initially free loopback port 18084 and its own named volume.
Persisted draft ID: `155d6455-4cd1-43d1-a1a7-ee1aedb142b7`.
Idempotency key: `02f75863-ac98-4e2b-8c1f-851f7f2ff8d9`.
Created at `2026-11-13T09:58:50.847606Z`.
The comparison included the full response, not just ID.
No existing volume was removed. Local generated evidence is under
`target/http-contract-samples.json`, `target/surefire-reports/` and
`target/task004-compose-result.json` (ignored build artifacts).

No OpenAPI defect was found. Only descriptive implementation status changed;
API field semantics, responses and constraints remain the TASK-003 contract.

## What the tests establish

Real HTTP/PostgreSQL checks cover correct creation, reading and initial states;
required/null fields; amount, term and age boundaries; strip normalization and
UTF-16 limits including emoji; duplicate/unknown JSON properties and incorrect
types; exact decimal values and no rounding; invalid/unknown UUIDs; key headers;
normalized equivalent replay, content conflict and reuse after invalid input.

A latch holds the first transaction after its key INSERT, then a second HTTP
request must return OPERATION_IN_PROGRESS. Release permits one application,
and retry replays it. A test-only repository spy fails before the draft INSERT
and after it; both cases leave no partial rows and permit a same-key retry.
There is no public failure endpoint or production failure configuration.

Schema validation covers types, required/extra fields, constants, numeric
constraints, UUID/date-time formats and response shape; the wrapper checks
content type and Location. Separate HTTP tests establish normalization,
UTF-16 counting, duplicate raw keys, correct errors and transaction behavior.

## Remaining limits and handoff

Only initial immutable drafts are implemented. There is no editing, subsequent
history, dialogue, confirmation, substantive analysis, manager action,
authorization, UI or OpenAI client. Full schema validation and selected HTTP
cases do not prove every possible input or transport failure.

The updated GitHub Actions job has not run remotely because this branch has not
been published. Independent review and the architect's acceptance are pending.
Use the resulting executor commit SHA for review; merging and publishing require
separate user authorization.
