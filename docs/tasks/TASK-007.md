# TASK-007 — Minimal OpenAI monthly revenue extractor

## Baseline and delivery

- Base main: 6e146ea713a779acbbb7467620751d5b7ed96d83; working tree was clean.
- Branch: task/007-openai-client; Java: Amazon Corretto 21.0.13 from the supplied Temp JDK.
- Verification date: 2026-11-13. The final commit SHA is reported separately;
  it is the commit containing this report.
- The executor made no paid API call, balance top-up, billing change, merge,
  push or remote CI run. The user subsequently reported the real smoke below.
- Status: offline checks complete; positive real smoke reported by the user on
  2026-11-13. It was not independently rerun or verified by the executor.
- Independent review and architect acceptance remain required before merge/publish.

## Approved SDK replacement

Maven dependency:get for com.openai:openai-java:4.104.0 failed because Central
could not find the artifact. Direct POM and JAR requests both returned HTTP 404;
Central metadata returned HTTP 200 and listed 4.101.0 as latest/release.
The user explicitly conveyed architect approval to use 4.101.0. pom.xml pins it.
See [integration](../ai/integration.md) for exact evidence URLs and references.

The downloaded 4.101.0 source has the required Responses, schema, strict,
reasoning, store and token-limit APIs. Actual SDK requests exercise them in the
HTTP stub tests. Boot dependency management retains Jackson 2.21.4/annotations
2.21, Kotlin 1.9.25, OkHttp 4.12.0 and Okio 3.6.0. No existing dependency override,
mass version update or Spring Boot change was necessary.

## Files and behavior

- pom.xml: pin official SDK 4.101.0.
- src/main/java/com/nurlan/loanassistant/ai/: internal extraction interface,
  SDK adapter, exact response validator, domain result/metadata, safe typed
  exceptions and a separate gated RevenueSmoke main.
- src/main/resources/ai/: independently versioned v1 instruction and JSON Schema.
- src/test/java/com/nurlan/loanassistant/ai/: actual-SDK HTTP stub, validator and
  smoke-gating tests, with no real key/provider needed.
- tools/smoke-task007.ps1: one explicit fixed-sample logical call through the
  same adapter, guarded by a switch and process OPENAI_API_KEY.
- .env.example: empty key name only; README and architecture/decisions/status
  updated. docs/ai/integration.md contains operation, safety and cost details.

The unchanged draft POST/GET/PUT, history, database migrations and workflow do
not invoke AI. No endpoint, migration, new application state, dialogue, verdict,
UI, worker, generic agent engine or application-linked metadata table was added.

Source text is nonblank and <=2000 UTF-16 units, kept separate from instructions.
Pinned model: gpt-5.4-mini-2026-03-17; reasoning none; strict text.format JSON Schema;
max_output_tokens 512; store/background false; no tools, stream or history.
The server rejects invalid fields/types/null pairs/evidence/kopecks and uses
BigDecimal directly without double/rounding. A source substring is not semantic
proof. Failures are typed integration errors, never null-result substitutes.
Unavailable usage is null, with final-response token counts when present.

## Retry and timeout configuration

SDK maxRetries=0; the sole explicit loop allows at most two send attempts.
Retry only network/read failures, HTTP 408/409/429/5xx, at most once. Do not retry
configuration, 400, 401/403, refusal, incomplete or invalid responses. Native
reconnects and redirects are disabled; hidden HTTP follow-ups are guarded,
including the OkHttp 503/Retry-After:0 case. No model fallback or corrective calls.

Per call: overall native timeout 12s, connect 3s, write 5s, read up to 12s.
Clamp all to the remaining 25s shared operation budget. Sub-ms remainder fails
instead of creating a zero/unlimited timeout. Native timeouts terminate actual
socket calls. Finally cancel all calls, close the SDK, evict connections and
shutdown the owned dispatcher. No future wrapper abandons a background request.
Local hanging-body verification asserts terminal failures and zero active calls
at return; no claim is made about provider-side cancellation or exactly-once billing.

## Offline verification

~~~powershell
Set-Location -LiteralPath 'D:\IdeaProject\business-loan-assistant'
$env:JAVA_HOME = Join-Path $env:TEMP 'codex-task001-amazon-corretto-21\jdk21.0.13_0'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
.\mvnw.cmd -B clean verify
docker build -t loan-assistant-openapi-validator tools/openapi
docker run --rm -v "${PWD}:/workspace:ro" loan-assistant-openapi-validator --self-test --responses target/http-contract-samples.json
.\tools\verify-task006-compose.ps1
git diff --check
~~~

- clean verify: BUILD SUCCESS; 33 tests, zero failures/errors/skips.
  Existing 17 PostgreSQL/HTTP/history/concurrency/rollback/migration tests remain green.
- New tests: 12 SDK/stub integration tests, 3 response-validator tests and one
  smoke-gating test. Requests assert model, exact schema/strict, split input and
  instruction, reasoning none, output cap and absence of tools/history/streaming.
- Cases: positive, exact large decimal, zero, unknown, annual-only, injection as
  data; invalid shape/types/precision/evidence/nulls; refusal/incomplete/failed;
  missing key, invalid input, safe messages and nullable/reported usage.
- HTTP 400/401/403 are not repeated even with x-should-retry:true. HTTP 500 can
  recover on the second send; repeated 429/500/503 stop at two sends, including
  Retry-After:0. Connection refusal also stops at two attempts.
- Hanging body: 300ms per-call / 450ms operation budget, two failed actual calls,
  zero active calls on return, elapsed <2s test tolerance. This exposed SDK body
  read timeouts wrapped as invalid-data exceptions; they are correctly classified
  using cause types without exposing cause contents. A native read timeout may
  close the socket before Call.isCanceled becomes true; terminal callFailed and
  zero-active events are the completion assertions.
- Captured output and generated verify/AI-test/Compose logs contain no fictional
  secret marker. Provider bodies echoing it and refusal/malformed data do not leak.
- OpenAPI: all 30 Schema Objects valid; all 252 fresh responses valid; 8 validator
  regressions pass. Existing OpenAPI and CI files remain unchanged.
- Compose: project bla-task006-2420bd74, loopback port 51024. Build/start, draft
  create/edit/history and restart all passed. POST, PUT and no-op replay bodies
  stayed identical after restarting both services; current version remained 3.
  Only scenario containers/network were removed; the isolated named volume
  bla-task006-2420bd74_postgres-data was retained. Normal startup needs no key.
- The PowerShell smoke script and Java entry point were checked without opt-in;
  both refused safely without a provider call. The runtime classpath was built.
- Java process-scoped JAVA_HOME/PATH only; no system setting or user data deletion.

Generated evidence: target-task007-verify.log, target-task007-ai-tests.log,
target-task007-openapi.log, target-task007-compose.log, target/http-contract-samples.json
and target/task006-compose-report.json. Logs/target are ignored artifacts.

## Manual smoke, estimate and handoff

Do not run during normal verify. After the user privately sets OPENAI_API_KEY in
the Java 21 process, the exact explicit command is:

~~~powershell
Set-Location -LiteralPath 'D:\IdeaProject\business-loan-assistant'
.\tools\smoke-task007.ps1 -EnablePaidCall
~~~

It invokes RevenueSmoke --enable-paid-call with the runtime classpath and the
same adapter, no Spring/database. The one fixed fictional positive sample is:
`Месячная выручка — 900000 рублей. Расходы — 600000 рублей`.
Expected amount 900000 and a valid supporting source quotation. Missing either
switch or key refuses before any provider request. The Java entry point has an
independent gate too. Tests exercise gate rejection without a paid request.

At official standard text prices $0.75/M input and $4.50/M output, reserve 4000
input tokens and all 512 output tokens for each of two sends, without caching:
`2 * (4000 * 0.75 + 512 * 4.50) / 1000000 = $0.010608`.
Reserve $0.011, below the $0.05 smoke target. This is a conservative estimate,
not an enforced general spending cap. Pricing/source and qualifications are in
[integration](../ai/integration.md). No budget top-up/settings action is needed
or authorized by this implementation task.

The user has reported the one real smoke below; no repeat paid call is needed.
For the Windows process-only policy and hidden-key/finally procedure, see
[integration](../ai/integration.md). The resulting commit awaits independent
review; neither this report nor passing tests grants architect acceptance.

## User-reported real smoke result — 2026-11-13

The user reported executing the real smoke on 2026-11-13 and supplied the
following safe output. This records a **user-run result**, not an independent
execution or verification by the executor. No paid call was repeated to prepare
this documentation update.

~~~text
Smoke passed: monthlyRevenueRub=900000.
model=gpt-5.4-mini-2026-03-17
instructionVersion=v1
schemaVersion=v1
duration=PT6.4688021S
sends=1
inputTokens=245
outputTokens=35
~~~

Using the stated standard prices of $0.75 per million input tokens and $4.50
per million output tokens, the estimated cost for the reported usage is:

`(245 * 0.75 + 35 * 4.50) / 1000000 = $0.00034125`.

This is a token-based estimate, **not a confirmed billing charge**. The executor
did not independently inspect the provider response, evidence quotation or billing.
This one reported positive smoke does not establish semantic correctness for
other inputs or replace independent review and architect acceptance.

The user reported entering the key with hidden input and removing
OPENAI_API_KEY from the process environment in a finally block. When Windows
blocked scripts, the user used
`Set-ExecutionPolicy -Scope Process -ExecutionPolicy RemoteSigned`.
That change applies only to the current PowerShell process; no global execution
policy disabling is recommended. The key must never be recorded in documentation
or chat. No repeat paid call is required for this documentation change.

## TASK-007-FIX-1 — Disable environment-enabled SDK HTTP logging

- Review target/base: 63990e78b7f85658201f5d2b79f3ecb84d6681ab; continued on
  task/007-openai-client with an initially clean tree. Correction date: 2026-11-13.
- The independent reviewer identified one mandatory P2: OPENAI_LOG=debug could
  enable SDK request/response logging despite safe application exceptions.
- Explicit `logLevel(LogLevel.OFF)` is now set when constructing the real SDK
  client, in the shared path for production and loopback test adapters. This
  overrides the SDK's environment-derived default; it is enforced in code.
- Model, instruction/schema, extraction mechanics, retries and timeouts did not
  change. The user's earlier real smoke remains a user-reported result and was
  not repeated. No paid API call, merge, push or history rewriting was performed.

Changed files:
- src/main/java/com/nurlan/loanassistant/ai/OpenAiMonthlyRevenueExtractor.java
- src/test/java/com/nurlan/loanassistant/ai/OpenAiLoggingProcessTest.java
- docs/ai/integration.md
- docs/tasks/TASK-007.md

### Reproduction and validation

OpenAiLoggingProcessTest starts a separate JVM with OPENAI_LOG=debug. The probe
calls the SDK's actual LogLevel.fromEnv() and requires DEBUG, proving the fresh
process reads the variable. Before launch the child environment is cleared;
only OS/temp paths (if present), OPENAI_LOG and a fixed fictional OPENAI_API_KEY
are supplied. No real parent key or Java/proxy/SDK environment setting is forwarded.
The child uses only the loopback adapter and its fixed fictional key.

The parent loopback server receives user text containing a unique source marker
and returns HTTP 401 with a distinct error.message marker. The test verifies one
request, exact source and fictional Authorization. Separate stdout/stderr checks
require both markers and the fictional key to be absent. The only stdout is
`ERROR=AUTHENTICATION_PERMISSION;SENDS=1;CAUSE=false`; stderr is blank. The child
must exit successfully within a bounded deadline and is forcibly cleaned up if needed.

Before adding LogLevel.OFF, the regression failed because a sensitive fixture
appeared in stderr. After the correction, the same regression passes as part of
Java 21 clean verify: **34 tests, zero failures/errors/skips, BUILD SUCCESS**.
The existing PostgreSQL, HTTP, migration, timeout, retry and smoke-gating tests
remain green. `git diff --check` passes. Generated logs are ignored:
`target-task007-fix1-before.log` and `target-task007-fix1-verify.log`.

~~~powershell
.\mvnw.cmd -B '-Dtest=OpenAiLoggingProcessTest' test
.\mvnw.cmd -B clean verify
git diff --check
~~~

OpenAPI files, response exporters and response schemas were not changed; the
separate OpenAPI validation was therefore not repeated for this logging fix.
The new correction commit is reported separately for independent repeat review;
reviewer/architect acceptance is not implied by passing checks.

TASK-007-FIX-1-END.
TASK-007-END.
