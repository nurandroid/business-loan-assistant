# Monthly revenue extraction integration (TASK-007)

The future multi-fact and clarification operation contract is in
[business facts and dialogue](../api/business-facts-dialog.md). It preserves
the existing monthly revenue operation and its saved results.

## Boundary and delivery status

This is a technical extraction step for short fictional text, not the final
application schema or a credit verdict. There is no AI REST endpoint, database
change, state transition, dialogue or automatic analysis. Normal Spring startup,
draft HTTP operations and CI never call OpenAI, even if OPENAI_API_KEY exists.
The adapter has no Spring registration. Only explicit manual smoke or loopback
HTTP tests construct it. The user reported a successful real positive smoke on
2026-11-13; the executor has not independently rerun or verified that result.

`MonthlyRevenueExtractor` is the internal interface; `ExtractionResult`,
`ExtractionMetadata` and `ExtractionException` contain no SDK types.
`OpenAiMonthlyRevenueExtractor` isolates the official SDK and HTTP transport.
There is no prepared-response production mode in this task.

## SDK availability and compatibility

The requested `com.openai:openai-java:4.104.0` was unavailable on 2026-11-13:
Maven dependency:get failed; both its POM and JAR returned HTTP 404 from Maven
Central. Central metadata listed 4.101.0 as latest/release. The user explicitly
reported architect approval to replace the version with **4.101.0**. pom.xml pins
that version; no SDK substitution beyond this approved change was made.

Availability evidence URLs:
- https://repo.maven.apache.org/maven2/com/openai/openai-java/4.104.0/openai-java-4.104.0.pom
- https://repo.maven.apache.org/maven2/com/openai/openai-java/4.104.0/openai-java-4.104.0.jar
- https://repo.maven.apache.org/maven2/com/openai/openai-java/maven-metadata.xml
- https://repo.maven.apache.org/maven2/com/openai/openai-java/4.101.0/openai-java-4.101.0.pom

The downloaded 4.101.0 source and actual HTTP tests establish support for Responses,
text.format JSON Schema/strict, reasoning effort none, store and output limits.
Maven resolves Boot-managed Jackson 2.21.4 (annotations 2.21), Kotlin 1.9.25,
OkHttp 4.12.0 and Okio 3.6.0. No existing dependency versions or BOM properties
were changed. Java 21 compilation and the real-SDK stub suite pass; full
PostgreSQL/HTTP/OpenAPI regression results are recorded in TASK-007.md.

Official references checked on 2026-11-13:
- [Java API library](https://developers.openai.com/api/reference/java)
- [GPT-5.4 mini](https://developers.openai.com/api/docs/models/gpt-5.4-mini)
- [Structured Outputs](https://developers.openai.com/api/docs/guides/structured-outputs)

## Request and result

Input must be nonblank and at most 2000 Java String.length UTF-16 units. It is
preserved verbatim. The separately versioned instruction is sent through
`instructions`; the source is sent through `input` as user data. Embedded commands
cannot amend the rules. Monthly RUB revenue must be explicit: never substitute
profit, expenses, another currency/period or annual-to-monthly arithmetic.
Ambiguous or absent revenue gives two null fields; explicit zero is a value.

Pinned settings:
- model: gpt-5.4-mini-2026-03-17; reasoning.effort: none;
- text.format: json_schema, name monthly_revenue_v1, strict true;
- max_output_tokens: 512; store false; background false;
- no tools, streaming, conversation or previous_response_id.

Resources are `ai/monthly-revenue-instruction-v1.txt` and
`ai/monthly-revenue-schema-v1.json`. Their versions change independently when
content changes. Both result fields are required, nullable, and the schema
rejects additional properties. This schema covers only this initial extraction.

The dedicated server parser rejects unknown/duplicate/missing properties, wrong
types, trailing JSON, negative amounts, fractional kopecks, inconsistent nulls,
blank evidence and evidence not found verbatim as a continuous source substring.
JSON numbers go directly to BigDecimal, including values above double's exact
integer range; there is no double conversion or rounding. Trailing zeros are
allowed by numeric value. Citation presence verifies provenance mechanically;
it does **not** prove semantic extraction correctness.

Success has the amount/evidence plus safe model, instruction/schema versions,
elapsed duration, send-attempt count and nullable input/output token counts.
Unavailable usage is null, not zero. Counts describe reported usage of the final
response, not a billing guarantee for failed earlier attempts. Metadata is not
persisted or linked to an application.

## Failures, retries and timeouts

Technical errors are distinct from credit outcomes:
CONFIGURATION, REFUSAL, INCOMPLETE, INVALID_RESPONSE, AUTHENTICATION_PERMISSION,
RATE_LIMIT, TIMEOUT_CONNECTION and PROVIDER. No technical failure becomes an
unknown/null extraction. Original provider exceptions, headers, bodies and source
text are omitted from public exceptions and logs. API 400 is PROVIDER; 401/403
are AUTHENTICATION_PERMISSION; 429 is RATE_LIMIT. Failed response status is
PROVIDER; unfinished status is INCOMPLETE.

SDK `maxRetries=0` disables all SDK repeats, including retry headers. One explicit
loop permits at most two SDK/transport send attempts. Only connection/read
failures, 408, 409, 429 and 5xx can get that one retry. There is no retry for
configuration, 400, 401/403, refusal, incomplete or invalid responses, no model
fallback and no corrective model call. Attempts include failures before a request
reaches the server. There is no extra backoff or SDK retry wait to escape the budget.

Each attempt has a 12s overall native OkHttp call timeout, a 3s connect timeout,
5s write timeout and up to 12s read timeout. Before each attempt these limits are
clamped to the remaining **25s operation budget**, measured with System.nanoTime
from method entry. Sub-millisecond budgets are rejected to avoid conversion to
an unlimited zero-millisecond timeout. Native call timeouts cancel the actual
Call, including response body reads. There is no executor/future timeout wrapper
that merely abandons an executing HTTP request.

The transport is owned per operation. Its finally block cancels all actual calls,
closes the SDK, evicts connections and shuts down the dispatcher. Native reconnect
retries and redirects are disabled. A network interceptor rejects any hidden HTTP
follow-up before sending. OkHttp's special 503/Retry-After:0 behavior is suppressed
by making that transport-visible header positive; only the accounted outer retry
may send again. A hanging-body test uses a 300ms per-call / 450ms total budget,
asserts two terminal call failures and zero active Calls at return (a read timeout
can close the socket before the Call cancellation flag is set). These are local
transport bounds, not a promise of provider-side cancellation or exactly-once billing.

## Secrets and local tests

Set OPENAI_API_KEY privately in the invoking process only. Never paste it in chat,
commit it or place it on the command line. The shared SDK construction explicitly
sets `logLevel(LogLevel.OFF)` in production and loopback tests. This overrides
the SDK environment default, including `OPENAI_LOG=debug`, rather than relying
on the operator to leave debug disabled. Do not add separate HTTP logging interceptors.
`.env.example` contains an empty value; ordinary application configuration never
reads it. The script uses the process environment and does not source `.env`.
No key is required for normal application startup or verify.

Production always uses https://api.openai.com/v1 and ignores alternative base-URL
environment variables. Redirects and environment proxies are disabled. A
package-private test seam accepts only http://127.0.0.1:PORT/v1 and always supplies
a fixed fictional key. It never accepts a caller's real credential. Test traffic
therefore cannot accidentally forward OPENAI_API_KEY to an arbitrary URL.

### Logging regression (TASK-007-FIX-1)

The independent review of 63990e78b7f85658201f5d2b79f3ecb84d6681ab identified
that SDK 4.101.0 reads OPENAI_LOG by default even without fromEnv(). Explicit
LogLevel.OFF is set at the common SDK builder, so both adapter entry paths get
this protection. Model, extraction, retry and timeout settings are unchanged.

OpenAiLoggingProcessTest launches a fresh Java process with OPENAI_LOG=debug
and verifies the SDK's LogLevel.fromEnv() really returns DEBUG there. The child
environment is cleared, retaining only basic Windows OS/temp paths if present;
only a fictional OPENAI_API_KEY is then set. No real parent credential, Java
injection option, SDK URL setting or proxy variable is inherited. The probe can
only use the loopback adapter, which also supplies its fixed fictional key.

The parent stub receives source text with a unique marker and returns HTTP 401
with a different marker in error.message. The test separately captures child
stdout/stderr and requires both markers and the fictional key to be absent from
each stream. It also checks exactly one HTTP request with the expected source
and fictional Authorization, safe AUTHENTICATION_PERMISSION classification,
sends=1, no exposed cause, and no stderr output. Child execution has a bounded
15s test deadline and is forcibly terminated during cleanup if necessary.

Before the fix this regression failed because a sensitive fixture appeared in
stderr. With the explicit OFF setting it passes, without any paid API call.
Reproduce only the local regression with:

~~~powershell
.\mvnw.cmd -B '-Dtest=OpenAiLoggingProcessTest' test
~~~

## Manual real-model smoke procedure (user-run result recorded below)

The following documents the manual procedure. The user has already reported
the smoke result below; do not rerun it for this documentation update.

Use Java 21 in the current PowerShell process, using the previously prepared JDK.
If script execution is blocked, use RemoteSigned for this process only, as the
user did. Do not disable execution policy globally. Enter the key with hidden
input and remove it from the environment in finally, including on failure:

~~~powershell
Set-Location -LiteralPath 'D:\IdeaProject\business-loan-assistant'
$env:JAVA_HOME = Join-Path $env:TEMP 'codex-task001-amazon-corretto-21\jdk21.0.13_0'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
# Only if Windows blocks the script; affects this PowerShell process only:
Set-ExecutionPolicy -Scope Process -ExecutionPolicy RemoteSigned
$smokeKey = $null
try {
    $smokeKey = Read-Host 'OPENAI_API_KEY' -AsSecureString
    $env:OPENAI_API_KEY = [System.Net.NetworkCredential]::new('', $smokeKey).Password
    .\tools\smoke-task007.ps1 -EnablePaidCall
} finally {
    Remove-Item Env:\OPENAI_API_KEY -ErrorAction SilentlyContinue
    if ($null -ne $smokeKey) { $smokeKey.Dispose() }
    Remove-Variable smokeKey -ErrorAction SilentlyContinue
}
~~~

Both -EnablePaidCall and a nonblank process OPENAI_API_KEY are required. Without
either, the script refuses before compile/network execution. It compiles Java,
builds the runtime classpath, and invokes RevenueSmoke --enable-paid-call using
the same SDK adapter. It starts no Spring application and needs no database.
Normal Maven clean verify and CI do not invoke this entry point.

Exactly one logical extraction uses the fixed short fictional sample:
`Месячная выручка — 900000 рублей. Расходы — 600000 рублей`.
It checks amount 900000 plus all normal structural/evidence checks and prints
only safe outcome/metadata. At most one network retry is possible. There is no
automatic second logical smoke, alternate example or model fallback. A failure
requires inspecting its safe kind before deciding whether to run again.

### Conservative pre-run cost estimate (retained for comparison)

The official model page lists standard text prices of $0.75 per million input
tokens and $4.50 per million output tokens. For the short fixed smoke, reserve
a deliberately conservative **4000 input tokens per send**, including instruction,
schema and request overhead, and the full **512 output tokens per send**. With
two sends and no cache discount:

`2 * (4000 * 0.75 + 512 * 4.50) / 1000000 = $0.010608`.

Reserve **$0.011**, below the **$0.05** target. This is a conservative estimate,
not an enforced dollar cap: provider pricing, actual tokenization, failed-request
billing and account settings must be considered before manual execution. No tool
fees or regional endpoint uplift are assumed; the endpoint is the standard one.
No balance top-up or billing-setting change is part of this task. General
application-wide budget accounting is not implemented. The user-reported actual
usage estimate below is distinct from this conservative pre-run reserve.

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

## Application-linked extraction operation (TASK-008 contract)

The first persisted use of this adapter was specified in
[TASK-008](../tasks/TASK-008.md) and is implemented by TASK-009. The operation reads `businessDescription` from one
immutable application version and stores its result separately; it does not
change application data/version or make a credit decision. No draft endpoint
starts the operation implicitly.

TASK-009 raises the adapter's source limit to 10000 UTF-16 units, preserving
the complete saved description. Its reserve uses the published model input
ceiling rather than a tokenizer estimate, accounting for the maximum
description, instruction, schema and request overhead. The persistent local
REAL budget defaults to $5; PostgreSQL reservations survive restarts and
serialize concurrent applications. Unknown usage after a possible send retains
its reservation. DEMO is the default server mode and uses only documented
prepared inputs; REAL is explicit and never falls back to DEMO. See
[operation implementation](../api/ai-extraction.md).

An idempotent POST retry checks the matching RUNNING operation's 60-second
deadline using database time before returning 202. If expired, that POST itself
atomically finalizes FAILED/`PROCESSING_INTERRUPTED` and returns 201; it does
not invoke the model again. A different body under the same key remains
`IDEMPOTENCY_KEY_CONFLICT`.

The one conservative reservation covers the entire logical call, up to two
sends. TASK-007 usage metadata is for the last received response, not guaranteed
to represent every send. In particular, if two sends occurred and usage exists
only for the second, it cannot settle the total. Until every possible send is
accounted, keep the full reservation as `UNKNOWN`; do not release a remainder or
treat missing usage as zero. No per-send ledger or background billing
reconciliation is part of this contract.

An insufficient-budget new request returns `409 AI_BUDGET_EXCEEDED` with empty
`fieldErrors` before provider I/O and without persisting an operation/key,
creating a reservation or changing application state. Its key can be retried
after a manual budget change; completed-key replay bypasses the current-budget
check. There is no automatic budget increase or management endpoint.

Completion is one atomic conditional transition: only the same associated
operation still RUNNING and before its DB-time deadline may update the terminal
result, application state and reservation. A late completion after expiry or
finalization changes none of them and cannot affect a later operation. Any
unknown possible-send cost remains reserved.
