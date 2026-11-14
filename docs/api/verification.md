# Application Draft API Verification

## Reproducible checks

Run with JDK 21 and Docker from the repository root:

~~~bash
./mvnw -B clean verify
docker build -t loan-assistant-openapi-validator tools/openapi
docker run --rm -v "$PWD:/workspace:ro" loan-assistant-openapi-validator --self-test --responses target/http-contract-samples.json --responses target/http-ai-samples.json --responses target/http-ai-real-samples.json --responses target/http-ai-race-samples.json --responses target/http-fact-attempt-samples.json --responses target/http-fact-upgrade-samples.json
~~~

In Windows PowerShell, use `.\mvnw.cmd -B clean verify` and the mount
`-v "${PWD}:/workspace:ro"`. Omit both `--self-test` and `--responses` to validate only the specification.
All checks, including negative CLI regressions, run in GitHub Actions. No global Windows Python installation changes.

The isolated Python 3.12.8 image pins direct dependencies:
`openapi-spec-validator==0.7.2`, `openapi-schema-validator==0.6.3`, `jsonschema[format]==4.23.0`, `PyYAML==6.0.2`.
See [requirements](../../tools/openapi/requirements.txt).
JSON specifications are decoded with `parse_float=Decimal`; YAML floating-point
tokens, including exponent-only forms such as `1e-06`, are also loaded as
`Decimal`. Quoted values remain strings, so schema validation rejects a string
where a numeric keyword such as `multipleOf` is required. The validator regression
suite covers both numeric spellings and the quoted-string case.
Official documentation consulted:
- [Full OpenAPI 3.1 validation](https://openapi-spec-validator.readthedocs.io/en/latest/).
- [JSON Schema validation and explicit format checking](https://python-jsonschema.readthedocs.io/en/stable/validate/).
- [PostgreSQL lock timeout](https://www.postgresql.org/docs/17/runtime-config-client.html#GUC-LOCK-TIMEOUT).
- [Deferred constraints](https://www.postgresql.org/docs/17/sql-set-constraints.html).

## Coverage and limits

OpenAPI structure and references are checked by openapi-spec-validator. A separate
OAS31Validator.check_schema pass checks every Schema Object root at OpenAPI
schema positions: components, request/response content, parameters, headers,
encodings, callbacks, path items and webhooks. Metaschema validation recursively
checks nested properties, items, composition and definitions. Examples, defaults,
const values and extension payloads are data, not additional schema locations.

The selected default is the OpenAPI 3.1 base dialect (Draft 2020-12 plus OAS
annotations). An explicitly selected Draft 2020-12 root is also supported; other
root dialects fail explicitly. This project uses the default OAS dialect.
See [OAS 3.1 dialect](https://spec.openapis.org/oas/v3.1.0#schema-object) and
[Schema Object checking](https://openapi-schema-validator.readthedocs.io/en/stable/validation.html).
The structural validator alone did not reject every malformed nested schema;
the additional metaschema pass closes the TASK-004 review finding.

JUnit captures actual HTTP responses in `target/http-contract-samples.json`,
`target/http-ai-samples.json`, `target/http-ai-real-samples.json` and
`target/http-ai-race-samples.json`.
For each, the Python validator selects the OpenAPI operation and status, resolves
the response schema and checks required fields, types, extra fields, constants,
ranges, multipleOf, UUID/date-time formats, JSON content type and exact Location.
Each capture's body is the original HTTP text stored as a JSON string, not a
Jackson JsonNode. Python parses that text with parse_float=Decimal; decimal
arithmetic uses sufficient local precision to avoid division rounding.
Missing/empty captures, undocumented statuses and absent required status coverage
(200, 201, 400, 404, 409, 415, 500) fail the check.

Separate HTTP assertions cover strip-before-validation, UTF-16/emoji boundaries,
blankness, U+0000 and unpaired-surrogate rejection, valid-pair preservation,
required/null fields, exact BigDecimal parsing and no rounding, numeric
bounds, JSON types, unknown/duplicate keys, UUID/header rules and correct error
codes. JSON Schema cannot express duplicate raw keys or post-strip UTF-16 limits.

Real PostgreSQL tests establish saved initial states, create/read/replay equality,
content conflicts, invalid-input key reuse, and no duplicate/partial records.
Latches hold a request after key insertion while another receives
OPERATION_IN_PROGRESS; no sleep-based races are used. A test-only repository spy
throws before the draft INSERT and after it, proving rollback and successful
same-key retry in both cases. There is no production failure endpoint or switch.

The capture is generated evidence, not a committed fixture. These checks combine
response-schema validation with independent HTTP behavior tests, not exhaustive
model checking. Compose verifies persistence across real process restarts.

## Automated validator regressions

The normal CI invocation includes `--self-test`. It runs eight unittest cases
from `tools/openapi/test_validate.py`, with actual CLI subprocesses and temporary
copies of the specification and captures. A valid original must exit 0; invalid
component request types, nested component schemas, inline request schemas and
inline response schemas must exit nonzero. A data-shaped example/default/const
containing schema-like keys must still pass.

The Java test exports `target/precision-regression-samples.json` through the same
capture helper and ObjectMapper exporter as actual HTTP samples. It contains a
valid real 300000.01 response and a test-only copy whose raw amount is changed
to 300000.000000000001. Python confirms exact Decimal values; schema validation
and the CLI accept the former and reject the latter with multipleOf failure.
The production API is never made to emit an invalid amount. Missing generated
fixtures or any failed regression fail the command and CI.

Run the full command after clean verify. To run only these regression tests:

~~~bash
docker run --rm --entrypoint python -v "$PWD:/workspace:ro" loan-assistant-openapi-validator /validator/test_validate.py -v
~~~

## Compose restart scenario

Choose a separate project name and an unused local port. PowerShell example:

~~~powershell
$env:APP_PORT = '18084'
docker compose -p bla-task004 up --build -d
# Wait for http://localhost:18084/actuator/health to report UP.
$key = [guid]::NewGuid().ToString()
$headers = @{ 'Idempotency-Key' = $key }
$body = '{"businessName":"North Star Bakery","industry":"Food production","businessAgeMonths":0,"requestedAmount":300000.00,"termMonths":6,"loanPurpose":"Initial equipment","businessDescription":"A new bakery. Details later."}'
$first = Invoke-WebRequest http://localhost:18084/api/applications -Method Post -ContentType application/json -Headers $headers -Body $body
$first.StatusCode # 201
$location = [string]$first.Headers.Location
$read = Invoke-WebRequest ("http://localhost:18084" + $location)
$read.StatusCode # 200
docker compose -p bla-task004 restart
# Wait for health UP again.
$replay = Invoke-WebRequest http://localhost:18084/api/applications -Method Post -ContentType application/json -Headers $headers -Body $body
$replay.StatusCode # 201
$replay.Headers.Location # must equal $location
$replay.Content -eq $first.Content # True, including ID and createdAt
$after = Invoke-WebRequest ("http://localhost:18084" + $location)
$after.Content -eq $first.Content # True
docker compose -p bla-task004 down
Remove-Item Env:APP_PORT
~~~

Never use `--volumes` for this check. The named volume
`bla-task004_postgres-data` is retained. Keep the original key for replay.
Actual local results are recorded in [TASK-004](../tasks/TASK-004.md).

## TASK-006 versioning verification

The same Java 21 clean verify and OpenAPI commands above now cover PUT and
historical GET. Actual bodies remain raw strings; Python parses decimals without
an intermediate float. The validator distinguishes historical paths from current
GET and requires success/error samples for PUT and historical GET. Its eighth
regression makes the history response schema deliberately incompatible and
proves that history captures select that operation, while current GET still passes.

The HTTP suite exercises:
- Current/history reads and immutable version content with original createdAt.
- Normalized no-op, stale no-op, and reusable keys after stale rejection.
- expectedDataVersion 0, -1, 1, 2147483647 and 2147483648, plus null/missing/types.
  Out-of-range values fail before completed-key replay; in-range stale values conflict.
- POST after one/multiple edits, PUT after later edits, and no-op replay after edits.
- Expected-version and content idempotency conflicts and cross-application/POST scopes.
- Strict parsing, post-strip UTF-16 validation, invalid Unicode and exact amounts.
- Missing application/version and malformed UUID/version/header/media types.
- Same-key in-progress behavior and different-key expected-version races.
  Latches hold the first transaction; pg_stat_activity confirms the second row-lock
  wait before release. Content changes make the waiter stale; a no-op permits it.
- A held external PostgreSQL row lock proves the three-second wait is bounded,
  reservation rolls back and the same key can subsequently succeed.
- Repository spies fail after current replacement, snapshot insertion and operation
  completion. All partial records roll back and same-key retries succeed. Creation
  also rolls back after snapshot insertion. No production failure switch exists.

DraftVersionMigrationIntegrationTest creates a database using Flyway target 2,
inserts an application with exact kopecks, Unicode/newline text and a microsecond
timestamp plus its creation key, then starts the real application to apply V3.
SQL compares every original column to the backfilled snapshot. HTTP POST, PUT,
POST replay and historical GET prove preservation after editing. A direct attempted
snapshot UPDATE is rejected by PostgreSQL.

Run the isolated restart scenario from the repository root in PowerShell:

~~~powershell
./tools/verify-task006-compose.ps1
~~~

It chooses a fresh Compose project (and therefore volume) and a free loopback
port, builds the application, creates version 1 and a no-op, edits to versions 2
and 3, and reads current/history. It restarts both services with the same volume,
then compares raw POST/PUT/no-op responses with their original operation results
and confirms current GET remains version 3. It runs down without --volumes and
restores APP_PORT. No existing project is selected. Generated keys, bodies,
responses and retained-volume name are in target/task006-compose-report.json;
the executor's run is recorded in TASK-006.md.

## TASK-009 operation checks

The TASK-009 suite covers strict POST parsing, DEMO outcomes and saved replay,
REAL with a loopback stub of the production SDK adapter, one and two sends,
known and missing usage, provider failures, budget rejection/key reuse,
current-versus-snapshot AI status, all four recovery points, and late
completion after a new launch. PostgreSQL row state and controlled barriers
establish atomic budget reservation across applications. A populated V3 database
is upgraded to V4, old POST/PUT results are replayed, and a second application
context verifies persisted limit, UNKNOWN accounting and mode-stable replay.
The isolated `tools/verify-task009-compose.ps1` scenario checks DEMO persistence
after restarting both services in its own retained volume.

The implementation tests verify these behaviors against PostgreSQL and actual
HTTP responses, without a paid provider call:

- Repeat the same POST key after 60 seconds, with no intervening GET: it returns
  201 FAILED/PROCESSING_INTERRUPTED, retains unknown cost, and sends no second
  provider request. Before expiry the same path returns 202 and the same
  operationId/Location.
- Exercise two possible provider sends where usage is available only on the
  second response. The whole conservative logical-call reservation remains
  accounted UNKNOWN; last-response usage alone cannot settle it.
- Let an operation expire, start a later operation, then release the old
  provider completion. Its finalization changes neither old terminal result,
  current application state, nor either operation's budget reservation.
- With insufficient budget, POST returns 409 `AI_BUDGET_EXCEEDED` and empty
  `fieldErrors`, with no operation/key/reservation/application-state write and
  no network call. After a manual budget increase, the identical key succeeds.
  A previously completed replay still succeeds with exhausted budget.
- Validate response examples/schemas proving current GET accepts RUNNING while
  creation POST, replacement PUT saved/replayed results and historical GET
  reject RUNNING and continue to require IDLE.

## TASK-012 captures and persistence checks

FactAttemptHttpIntegrationTest captures actual create/list/get, validation,
conflict and rollback responses in target/http-fact-attempt-samples.json.
FactAttemptUpgradeIntegrationTest captures V4 compatibility, V5 upgrade and
new-context restart requests in target/http-fact-upgrade-samples.json. CI includes
both alongside every previous capture set. The validator selects the specific
attempt route and validates the attempt Location; its new regression requires
all three real operation shapes and rejects missing fields and wrong Locations.

PostgreSQL tests coordinate create/create and both create/PUT commit orders with
latches plus observed database lock waits, and check one collection snapshot
during a concurrent PUT. Deferred constraint triggers force commit failure for
creation and PUT; all effects roll back and keys can be reused. Separate checks
cover bounded waits, held budget lock, no provider invocation with a fictional
configured key, RUNNING reads without recovery, old PUT replay and write rollback.
V4 rows and immutable snapshots/keys/terminal monthly results are compared before
and after V5; exact old and attempt replays survive closing and recreating Spring
contexts on the same PostgreSQL database. No extra Compose smoke is required.
