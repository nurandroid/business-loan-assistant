# TASK-007 — Minimal OpenAI monthly revenue extractor

## Baseline and delivery

- Base main: 6e146ea713a779acbbb7467620751d5b7ed96d83; working tree was clean.
- Branch: task/007-openai-client; Java: Amazon Corretto 21.0.13 from the supplied Temp JDK.
- Verification date: 2026-11-13. The final commit SHA is reported separately;
  it is the commit containing this report.
- No paid API call, balance top-up, billing change, merge, push or remote CI run.
- Status: offline checks complete; ready for private key setup and one explicit
  real-model smoke. Real OpenAI behavior is **not yet verified**.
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

The user must configure the key privately and authorize the one real smoke;
never put the key in chat. Record the safe actual result and usage before
claiming real-model verification. The prepared offline commit can now undergo
independent review; neither this report nor passing tests grants acceptance.

TASK-007-END.
