# Application Draft API Verification

## Reproducible checks

Run with JDK 21 and Docker from the repository root:

~~~bash
./mvnw -B clean verify
docker build -t loan-assistant-openapi-validator tools/openapi
docker run --rm -v "$PWD:/workspace:ro" loan-assistant-openapi-validator --self-test --responses target/http-contract-samples.json
~~~

In Windows PowerShell, use `.\mvnw.cmd -B clean verify` and the mount
`-v "${PWD}:/workspace:ro"`. Omit both `--self-test` and `--responses` to validate only the specification.
All checks, including negative CLI regressions, run in GitHub Actions. No global Windows Python installation changes.

The isolated Python 3.12.8 image pins direct dependencies:
`openapi-spec-validator==0.7.2`, `openapi-schema-validator==0.6.3`, `jsonschema[format]==4.23.0`, `PyYAML==6.0.2`.
See [requirements](../../tools/openapi/requirements.txt).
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

JUnit captures actual HTTP responses in `target/http-contract-samples.json`.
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

The normal CI invocation includes `--self-test`. It runs seven unittest cases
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
