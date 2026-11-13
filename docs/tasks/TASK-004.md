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


## Review corrections — TASK-004-FIX-1 (2026-11-13)

Starting commit: `3d4b9315abbb2434c8e2642b14403e0d05ef97b4`.
The branch was `task/004-application-draft-api` and its tree was clean.
Corrections are a separate descendant commit, without history rewriting, merge
or publication. The exact resulting SHA is in the executor's final report.

### P2: Lossless string persistence

All seven fields retain their strict JSON type rules. The contract has four
string fields (businessName, industry, loanPurpose, businessDescription).
Each now rejects U+0000 and unpaired high/low UTF-16 surrogates before the service
transaction and JDBC, returning 400 VALIDATION_FAILED with the affected field.
Valid surrogate pairs remain allowed. Malformed JSON escapes still produce
400 INVALID_REQUEST. No interior replacement/removal, Unicode normalization or
general control-character ban was introduced.

Real HTTP regressions cover all four fields, NUL, isolated high and low
surrogates at interior/boundary positions, consecutive high surrogates, a valid
emoji pair, equivalent replay and preservation of other controls/decomposed
Unicode. Every rejected value leaves draft and key counts unchanged, and a
correct request reuses its key successfully. The text contract and OpenAPI
descriptions record the architect-approved input clarification.

### P2: Schema Object validation

The previous structural OpenAPI check missed some malformed nested schemas.
It remains in place, supplemented with OAS31Validator.check_schema at actual
OpenAPI schema roots, recursively validating nested schema keywords. Roots
include component schemas and inline schemas in request/response content,
parameters, headers/encodings, callbacks, path items and webhooks. Example,
default, const and extension payloads are not treated as schemas.

The default dialect is OAS 3.1 (Draft 2020-12 plus OAS annotations); explicit
Draft 2020-12 roots are supported, and other root dialects fail explicitly.
The newly direct dependency openapi-schema-validator is pinned to 0.6.3.
CLI regressions mutate temporary copies, proving rejection of invalid component
types, nested component schemas, inline request and inline response schemas.
The original spec and data-shaped examples pass. Errors return nonzero;
CI invokes these regressions via --self-test.

### P2: Lossless response capture

The shared Java capture helper now stores the original body as a JSON string,
without reading numeric tokens into a DoubleNode. Python parses that raw body
with Decimal and checks schemas using sufficient local arithmetic precision.
A Java regression exports a real 300000.01 response and a test-only copy with
300000.000000000001 through the same capture/export path. Python confirms both
exact values, accepts the first, and rejects the second on multipleOf, including
through the CLI. The production API and BigDecimal amount path are unchanged.

### Correction verification

| Command | Local result |
| --- | --- |
| `.\mvnw.cmd -B clean verify` with verified Corretto 21.0.13 and PostgreSQL 17.12 Testcontainers | BUILD SUCCESS; 10 test methods, 0 failures/errors/skips, including TASK-001 |
| `docker build -t loan-assistant-openapi-validator tools/openapi` | Passed; isolated Python environment |
| `docker run --rm -v "D:\IdeaProject\business-loan-assistant:/workspace:ro" loan-assistant-openapi-validator --self-test --responses target/http-contract-samples.json` | 7 unittest regressions passed; structure and 17 Schema Object roots VALID; 153 actual responses VALID |
| `git diff --check` | Passed |
| Diff of transaction service/repository, JSON production parsing, migrations, Dockerfile and compose.yaml against the starting commit | Unchanged |

Response statuses: 200 × 1, 201 × 60, 400 × 86, 404 × 1, 409 × 2,
415 × 1, 500 × 2. The separate precision fixture contains test data and is
not included among the 153 actual HTTP responses.

Changed files:
- `src/main/java/com/nurlan/loanassistant/application/ApplicationRequestValidator.java`
- `src/test/java/com/nurlan/loanassistant/ApplicationDraftHttpIntegrationTest.java`
- `tools/openapi/validate.py` and new `tools/openapi/test_validate.py`
- `tools/openapi/requirements.txt` and `tools/openapi/Dockerfile`
- `.github/workflows/verify.yml`
- `docs/api/application-draft.md`, `docs/api/openapi.yaml`,
  `docs/api/verification.md`, `docs/tasks/TASK-004.md` and `README.md`

The coordination mechanism and database schema were preserved, including V1.
No new migration was needed. Compose persistence and the independent
two-instance experiment were not repeated, as allowed by the correction task;
their implementation/configuration did not change. Remote GitHub Actions has
not run because no publication was requested. Repeat independent review must
target the new correction commit. Scope remains initial drafts only.
