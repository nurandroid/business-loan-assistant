# Monthly revenue extraction integration (TASK-007)

## TASK-026 FIX-3 — safe dialogue validation diagnostics

The event describes validator rejection before operation finalization, not a
terminal-status verdict. Expiry/state recovery in `finish()` may persist
PROCESSING_INTERRUPTED instead; correlate the operation UUID with saved status.
No one-to-one event-to-persisted-error guarantee is claimed.

`ExtractionException` carries an internal `DialogueValidationReason` (closed enum:
JSON_SYNTAX, SHAPE, SUFFICIENT_WITH_QUESTION, INSUFFICIENT_WITHOUT_QUESTION,
QUESTION_AT_ROUND_LIMIT, SUFFICIENT_WITH_CONFLICT, FACT_STATE, VALUE_OR_PERIOD,
PROVENANCE, CITATION_MEMBERSHIP, DUPLICATE_CANDIDATE, TEXT_BOUNDS, CAPACITY,
TRUSTED_LINK, UNCLASSIFIED). TASK-032 replaced the generic `DIALOGUE_RULE` with the
four dedicated dialogue-rule codes (before the round limit: sufficient=true with a
question, sufficient=false without one; a question at the round limit; sufficient=true
with a CONFLICT fact); validation order and acceptance rules are unchanged, and the
event still carries only the operation UUID and the reason. Since TASK-036 these four
codes are reachable only on the pre-V12 contract; a V12 response with a question or readiness
field is a plain `SHAPE` rejection. Historical logs and
reports may still show `DIALOGUE_RULE`. Constructors, messages, kind, metadata and the absent cause are
unchanged. `FactDialogueResponseValidator` and the trusted-link recheck in
`FactDialogueResult.validated` set the reason; no acceptance rule, bound or numeric
rule changed. For a NEW dialogue INVALID_RESPONSE `FactAdvanceService` logs one fixed
event `fact_dialogue_invalid_response operation=<server UUID> reason=<enum>` through
its ordinary logger. It never contains input, quotes, answers, model output,
exception text, cause or metadata. Replays do not re-validate or log again. The reason
is not in the public API, not persisted and not billing-relevant.

Coverage limit: transport/SDK/other-adapter INVALID_RESPONSE, an unexpected validator
exception and any uninstrumented path report UNCLASSIFIED. The old S12 failure
(operation a1f6368b-…) was not recorded and its cause remains unknown. Offline tests
use hand-written inputs, not observed model output; they were NOT RUN by the executor.

## TASK-026 FIX-2 — fact-dialogue instruction v3 (historical)

Historical: TASK-031 superseded v3; new REAL operations now use v4 (schema v1). At
TASK-026 FIX-2, new REAL fact-dialogue operations used `fact-dialogue-instruction-v3.txt`
and recorded instructionVersion `v3` at reservation and on terminal outcomes (both come
from `OpenAiFactDialogueAdapter.INSTRUCTION_VERSION`; no service code changed). Files v1
and v2 are untouched; v3 is the v2 text plus appended guidance (absent vs unavailable
obligations, per-fact history inspection without repeating a question the person
cannot answer, citation relevance, embedded instructions). Historical operations and
DEMO keep their metadata. Schema v1, model, settings, retries, rates, reservations,
five-round limit, analysis (instruction v1/schema v2) and other adapters are unchanged.
Java adds no keyword heuristics and does not rewrite NONE/UNKNOWN.

Limitations: this is a prompt mitigation and a hypothesis to test. No real pilot rerun
was done. Offline tests check the serialized loopback request and metadata, and a
hand-written fixture (`src/test/resources/evaluation-supplement/`) is shape-validated
only; none of it shows that the model follows the instruction. Remote semantic
effectiveness is unverified. S04 discrepancy with corpus-v1:
[S04 addendum](../evaluation/S04-addendum-FIX-2.md).

## TASK-026 FIX-1 — analysis provider schema v2

New REAL credit-analysis operations use `credit-analysis-schema-v2.json` and
record schemaVersion `v2` from reservation through finalization. Instruction
version stays `v1`; the pinned model, response shape, rates and business rules
are unchanged. Historical schema v1 is retained byte-for-byte. DEMO and other
adapters keep their existing schema versions.

The v2 provider schema removes only five `uniqueItems` constraints on `inputRefs`.
Java `AnalysisResponseValidator` still rejects duplicate refs. OpenAI Structured
Outputs supports a JSON Schema subset; its documented array constraints are
`minItems` and `maxItems`:
https://developers.openai.com/api/docs/guides/structured-outputs .

S01's original REAL analysis failed with a safe PROVIDER code and UNKNOWN cost;
the specific remote error/status was not retained. Schema incompatibility is a
strong hypothesis, not a proven reconstruction of that response. Offline captured-
request checks establish the intended request structure only; they do not prove
remote acceptance or semantic quality. No paid retry is part of this correction,
and the original failed operation and reserve must remain unchanged.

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

## Per-send usage accounting (TASK-024)

Historical sections above (TASK-007/009/013) describe usage "of the final response"
and "no per-send ledger"; that was true then and is superseded for new operations.

`OpenAiExtractionCall` reports every possible send to a thread-bound
`ProviderSends.Recorder` (bound by the services in REAL mode only; DEMO and bare adapter
tests have none and call nothing). Before each of the at most two sends it calls
`begin(sendNo)`: a committed `ai_provider_sends` row (STARTED), inserted only while the
operation is RUNNING, REAL and within its 60 s database deadline. If that fails, nothing
is sent. After a response it records `RESPONDED` with the response's input/output
tokens (null when absent; an HTTP error response records null usage). Network
failures/timeouts/crashes leave the row STARTED = outcome unknown. Rows hold only
operation id, send number, outcome, timing and counts.

Finalization (`ProviderSendLedger.settle`, shared by `AiExtractionService`,
`FactAdvanceService`, `AnalysisFinalization`, always after locking the budget): zero only
if the adapter reports sends=0 and the ledger is empty; otherwise every send must be
RESPONDED with complete counts within 400000/32768, the adapter count must equal the
ledger count, and the summed cost at the operation's pinned rates (CEILING, six
places) must not exceed the reserve; anything else is `UNKNOWN` with the full reserve.
Expiry recovery and late completions never settle. A trigger rejects any ledger write
once the operation is terminal, so a late callback changes nothing.

Verification boundary: tests use pure rule tests, stub adapters that write ledger rows
through the same recorder, and the loopback SDK stub at 127.0.0.1. No real or paid
provider call, billing API or invoice reconciliation was performed.

## Initial business-facts adapter (TASK-011)

`BusinessFactsExtractor` now proposes the four TASK-010 facts from
`BusinessFactsInput(attemptId, dataVersion, businessDescription)`. The caller
must read the exact saved immutable version. No answers/edits, new REST route,
Spring bean, operation purpose, persistence, dialogue or confirmation are wired
in this task. `BusinessFactsResult` contains immutable contract-shaped facts and
the existing safe metadata, without SDK types. The model never supplies trusted
source references: the validator attaches SOURCE_TEXT, the input version/attempt
and null round after checking exact quote membership. Future answering/editing
needs separate trusted source resolution; it must not reuse this input as if it
already supported USER_ANSWER or USER_EDIT.

The SDK call/envelope/retry/resource lifecycle has moved intact to the narrow
package-private `OpenAiExtractionCall`, used by both adapters. The monthly
instruction, schema, 512-token limit, public errors, API, pricing and budget
remain unchanged. The new path uses the same pinned SDK/model, Responses API,
reasoning none, strict text.format, store=false, background=false, no tools or
provider history, SDK logging OFF, at most two sends, 12s attempt / 25s logical
network budget, native cancellation and resource cleanup. No paid call was made.

### Schema and Java responsibilities

`ai/business-facts-instruction-v1.txt` and `ai/business-facts-schema-v1.json`
are independently versioned resources. Provider JSON Schema handles objects,
required nullable fields, exact key sets, primitive types, state/period enums,
candidate shape and a maximum of four candidates per fact. Java independently
checks that structure with strict Jackson duplicate/trailing-token detection;
there is no general-purpose runtime JSON Schema interpreter. JSON number tokens
are read directly as BigDecimal, including submitted values, with no double
conversion or rounding. Additional Java checks enforce nonnegative kopecks,
state-dependent nullability, monthly revenue's MONTH period, citations, bounded
safe Unicode, matching canonical/supporting claims and conflict requirements.

The wire shape deliberately omits candidate origin/dataVersion/attemptId/round,
which are restored solely from the trusted input. Every remaining claim, quote,
period and conflict description is preserved. It does not contain the future
FactModelResult question/sufficient wrapper: no dialogue or sufficiency decision
is produced. The output `facts` is directly compatible with BusinessFacts.
TASK-010's if/then/allOf/uniqueItems constraints are enforced in Java instead of
being copied into the provider subset. The [official Structured Outputs guide](https://developers.openai.com/api/docs/guides/structured-outputs)
was checked on 2026-11-14; strict required keys, closed objects, $defs/refs and
anyOf are used. String length/blankness and cross-field rules remain server-side.

KNOWN and NONE require supporting candidates; NONE is never inferred from an
empty candidate set. KNOWN zero remains distinct. Unknown non-RUB/ambiguous
wording may be a string candidate, but never a canonical RUB amount. Numeric
claims compare by value, ignoring trailing zeros. Conflicts need a nonblank
description and incompatible submitted claims, not just changed quotes. Numeric
differences must concern the same stated period; explicit absence may contradict
positive obligation payments. UNKNOWN cannot hide incompatible numeric claims.
Text comparison ignores case and edge whitespace for detecting superficial
changes, while preserving original strings in the returned result.

Java cannot determine whether two different natural-language claims truly
contradict, whether a null candidate really states absence, or whether the model
omitted a claim. Those are semantic limitations; model instructions require
incompatibility and explicit absence, and later entrepreneur review remains
necessary. Substring membership proves only provenance, never interpretation or
truth. Invalid output, refusal, incomplete output and provider failure become
safe technical errors; there is no repair, unknown-facts fallback or correction
call. The adapter never updates application data.

### Bounds and later reservation

Source remains the full saved description, nonblank and at most 10,000 UTF-16
units with the draft's safe Unicode restrictions. Nothing is trimmed/truncated.
There are at most four candidates per fact, quotes and text submitted/canonical
values at most 256 UTF-16 units, conflict descriptions at most 512, and parsed
JSON at most 65,536 UTF-16 units. These are internal resource bounds, not a change
to the public TASK-010 contract. Too-large results fail rather than being repaired.

The new max_output_tokens is **8192**, sixteen times the monthly limit: four
fact objects, up to sixteen quotations/claims, descriptions and JSON overhead
cannot reasonably share 512 tokens. This is a practical generation/cost cap,
not proof that every maximally bounded Unicode payload fits or finishes in 12s.
Escapes, large numbers and repeated multi-byte quotations can exceed it; an
incomplete response must fail safely. At this revision the instruction is 2700
UTF-8 bytes and pretty-printed schema 4712 bytes with LF; source adds at most
30,000 UTF-8 bytes, plus serialization/request/schema overhead. Byte/character
counts are not token counts or a billing bound.

Before connecting a new REAL purpose, pin its model, instruction/schema revisions,
maximum source/answer counts and sizes, tokenizer or provider input ceiling,
request overhead, 8192 output tokens, two possible sends, endpoint/tier/rates,
12s/25s transport limits and 60s durable expiry. Future answers will change these
bounds and require another review. Recheck the [official model limits/prices](https://developers.openai.com/api/docs/models/gpt-5.4-mini)
at integration time: checked 2026-11-14, context 400,000 tokens, output ceiling
128,000, standard input/output $0.75/$4.50 per million tokens. The current result
cap is below the output ceiling; the bounded text/schema is well below context
in ordinary tokenization, but no new tokenizer upper-bound enforcement is claimed.

A deliberately conservative *candidate* reserve using the full 400,000-token
input ceiling independently of output is
`2 * (400000 * 0.75 + 8192 * 4.50) / 1000000 = $0.673728`
(round upward to at least $0.674). This overcounts simultaneous context capacity
and is **not installed as an operation reservation**. Future integration must
pin/revalidate the bound before persistence and reject insufficient budget,
retain full UNKNOWN cost after any unaccounted send, and not settle two sends
from last-response usage. Existing monthly reserve and budget code are untouched.

### Local verification limits

The real SDK targets only loopback HTTP with the fixed fictional credential.
The fresh JVM logging test covers both paths with OPENAI_LOG=debug and cleared
parent environment; source, provider error and key markers stay out of stdout
and stderr. SDK tests check the actual request's separation of instruction and
injection-bearing input. This does not prove injection resistance or semantic
accuracy of the real model. There was no real-model smoke, paid traffic or live
provider validation of the new schema.

Java emits seven lossless wire/contract pairs under
`target/business-facts-contract-samples.json`. OpenAPI self-test validates the
wire schema, validates converted facts against the unchanged TASK-010 schema,
and strips only trusted provenance to establish claim/quote/value preservation.
This artifact is internal, not a fabricated HTTP capture. Fresh HTTP captures
still cover only implemented routes. See [TASK-011](../tasks/TASK-011.md).


## TASK-013 internal dialogue adapter

TASK-013-DECISION-1 permits bounded proposals and explicit technical failure;
full source history is always transmitted, without truncation or summarization.
OpenAiFactDialogueAdapter is explicitly constructed, never a Spring bean or route.
FactDialogueAdapter.process(FactDialogueInput) returns FactDialogueResult containing
SDK-free FactModelResult and metadata. The trusted caller must load saved records
and verify ownership; this adapter does not access persistence or publish anything.
The immutable input carries attemptId/dataVersion, exact description, expectedRound
0..5 and exactly ordered rounds 1..expectedRound with published question and raw answer.
Description/answers allow 10000 UTF-16 each, questions 2000. NUL and unpaired
surrogates are rejected. No Unicode normalization or trimming rewrites text.

Provider envelope has required capacityExceeded and nullable result. True/null
fails as safe INVALID_RESPONSE with a capacity message; inconsistent combinations
also fail. False/non-null maps facts/question/sufficient to FactModelResult.
Candidates carry origin and nullable round; Java restores attemptId/dataVersion,
checks SOURCE_TEXT against description and USER_ANSWER against the referenced raw
answer, and rejects USER_EDIT and all extra fields. Questions are never evidence.
All values retain exact BigDecimal semantics and numeric candidate uniqueness.
For raw provider proposals, sufficient means readiness to end the clarification
and hand the collected facts to the person for review (TASK-023); it is not a
financial-sufficiency claim. A provider may return true with UNKNOWN facts, but
not with CONFLICT. Before round five, the raw proposal pairs true with a null
question and false with a question; at five its question is always null.
**Current state: the provider contract depends on the storage generation.**
On a database at V12 or later, new REAL operations use `fact-dialogue-instruction-v7.txt`
(TASK-039; v5 and v6 stay as historical files) and `fact-dialogue-schema-v2.json` (provider
format name `fact_dialogue_v2`) and record instructionVersion `v7` with schemaVersion `v2`.
v6 resolves a conflict only on an explicit same-fact, same-period correction that disavows the
other claim, and requires exact contiguous citations. v7 instructs the model to select the answer
that supports the fact in its question context, copy that entry's `number` to the candidate's
`round`, and check the quote within that entry's `answer`. Loan purpose alone leaves the
repayment source `UNKNOWN`. Explicit absence of a repayment source still supports `NONE`.
Java checks exact quote membership in the referenced answer. Before V12 (no topic storage) new REAL
operations keep `fact-dialogue-instruction-v4.txt` with schema `v1` (`fact_dialogue_v1`),
recorded as `v4`/`v1`. New DEMO operations keep `v1`/`v1`; historical v1/v2/v3/v4 rows keep
their recorded versions and are never rewritten. The server chooses the contract
(`FactDialogueContract`, from the same topic-column boundary that already enables planning);
it is not sent to the provider and is not a public setting.
**V12 contract (facts only).** A successful provider `result` contains only `facts`, with
evidence; `question` and `sufficient` are not part of it, and a response that carries either
(or any other extra field) is rejected as a shape violation with the usual safe
`INVALID_RESPONSE`. The capacity response is unchanged (`capacityExceeded: true`,
`result: null`; a result beside `true` is a shape violation). The strict fact, evidence,
provenance, size and diagnostic rules are the same as before; only the question, readiness
and round-limit checks (which no longer have an input) are skipped.
`ClarificationPlanner` alone chooses the next question: the first unasked topic, in the order
monthly revenue, operating expenses, existing obligation payments, repayment source, whose
fact is still UNKNOWN or CONFLICT, each topic at most once per attempt, with fixed
server-authored wording. When no eligible topic remains (or five answers exist, or the
attempt carries a migrated `LEGACY_UNCLASSIFIED` question) it presents the summary even if
facts stay unresolved; UNKNOWN is never converted to NONE or zero. The durable operation
result is normalized to that server plan, while the four proposed fact states and their
candidates are preserved. Any question or readiness a replacement adapter (DEMO, tests) attaches
to its result is ignored on V12 and revalidated as facts only.
**Pre-V12 contract.** The four dialogue-rule validation codes (`SUFFICIENT_WITH_QUESTION`,
`INSUFFICIENT_WITHOUT_QUESTION`, `QUESTION_AT_ROUND_LIMIT`, `SUFFICIENT_WITH_CONFLICT`) and the
v4/v1 provider contract remain for databases below V12. They cannot occur for a V12
operation.

**Verification.** TASK-036 verified v5/v2 against a loopback stub. [TASK-037](../tasks/TASK-037.md)
records subsequent live runs with v5/v2 and v6/v2. v7/v2 has offline evidence only. Live
evaluation of v7 requires separate owner approval.

**TASK-027 orchestration (history).** Under the v4/v1 envelope the provider returned its
validated facts plus question/sufficient suggestions (v3/v1 when TASK-027 was written);
`FactAdvanceService` did not publish those two suggestions either: the planner chose the fixed
question or the summary.

The following TASK-023 paragraph is history and is superseded for new REAL operations:

(TASK-023, historical) The REAL instruction was `fact-dialogue-instruction-v2.txt`
(metadata instructionVersion v2; schema stays v1). It asks for a useful clarification first and allows ending only
when the person says the information is unknown and repeating the question would add
nothing; it is not a rule that any unknown fact ends the dialogue. The v1 file is kept
as history; stored operations keep their recorded version. At TASK-023 new REAL
operations recorded `v2`; new DEMO operations (no model is
called) keep `v1`.

Separate limits: 16 candidates/fact (64 total), quote/string values 256 UTF-16,
conflict descriptions 512, question.text 2000, output JSON 262144 UTF-16,
max_output_tokens 32768. No candidate is programmatically discarded. Overflow or
INCOMPLETE is a technical failure, without partial success or structural retries.
The model is instructed to signal overflow instead of knowingly dropping evidence;
Java cannot prove semantic completeness, source interpretation or injection resistance.
The 900000-to-700000 fifth correction preserves both claims conservatively as CONFLICT.

Resource calculation: texts total 6*10000+5*2000=70000 UTF-16. Their direct UTF-8
encoding is at most 210000 bytes. JSON escaping can use six ASCII bytes/unit;
embedding serialized input in the SDK input string can add another backslash,
so conservatively budget 12*70000=840000 bytes for text including double escaping.
Actual SDK request serialization is checked in the network interceptor before HTTP
transmission against 1048576 bytes. This leaves 208576 bytes for instructions,
schema, fields and SDK overhead; no input is trimmed to obtain success. Response
HTTP body is inspected with a bounded peek and rejected above 2097152 bytes;
decoded structured JSON independently rejects above 262144 UTF-16 units.
Bytes, UTF-16 and tokens are separate limits; none proves token fit or completion
within inherited 12s/25s timeouts. No network token-count API was added.
Monthly (512 tokens) and source-only (8192 tokens, four candidates, 65536 JSON)
keep their own limits. Shared transport retains two sends, no SDK retries,
store=false, no tools/streaming, logLevel OFF and owned transport cleanup.

No reservation or persisted purpose is introduced. Before REAL integration,
calculate a fresh reserve using all six source texts, five questions, actual
instruction/schema/request overhead, tokenizer/context ceiling, 32768 output tokens,
two possible sends, timeout/expiry, endpoint/tier and current official rates.
The previous source-only reserve does not apply automatically. No current tariff
verification or paid call is performed here. Future publication must preserve saved
answers, history, processedRounds and manual edits on technical failure; that service
and protection of edited/confirmed summaries are not implemented by this adapter.


### TASK-013-DECISION-2

16 candidates/fact and 64 total are an engineering compromise between evidence
retention and bounded result size, not a guarantee of extraction completeness.
262144 denotes UTF-16 units of structured output JSON, not 256 KB or context size.
32768 is max_output_tokens, not the input context. No tokenizer, network token
count or mandatory character-to-token coefficient is used.

For the future caller, capacityExceeded is technical failure without publishing
partial results, losing accepted answers or advancing processedRounds. It consumes
no user round. Automatically repeating the same input, creating another round,
shortening texts or changing the model/limits is forbidden. The future interface
must say processing did not complete and saved information remains available;
it must not promise that simply retrying will resolve persistent capacity failure.
Changing the original application requires an explicit user action under the
existing version contract, and the changed version requires a new attempt.
Neither that interface nor the orchestrator is part of TASK-013.


### TASK-013-DECISION-3

The actual SDK request fixes reasoning.effort=none, the pinned model and 32768
max_output_tokens before execution; errors never change them. That effort is
unrelated to the Codex executor's reasoning setting. Capacity signal requires
strict JSON null; false requires the complete non-null result, never {}.
Quote is a selected continuous verbatim fragment, not necessarily a full sentence.
Instructions prohibit shortening away negation, period, currency or qualifications.
Java validates membership/length, never truncates and cannot establish adequacy.
Capacity failure has a safe capacity message and existing INVALID_RESPONSE kind;
malformed structure also uses INVALID_RESPONSE; provider incomplete uses INCOMPLETE.
No new public error code or logging system is added. capacityExceeded=false is not
proof of completeness. The JSON limit remains an independent protective bound,
not mathematically unreachable through the output token cap. Future semantic
assessment can find omissions on examples but cannot prove universal absence.


### TASK-013-FIX-1 — sends accounting on request-size rejection

The dialogue request-size check runs in the OkHttp network interceptor, after
OpenAiExtractionCall increments sends and enters client.responses().create. It
runs before chain.proceed, so no HTTP request reaches the loopback/server, but one
SDK send attempt is already counted. sends conservatively counts SDK send attempts
before network certainty, not confirmed server receipts. The oversized request
error now records networkCalls.size() (one), never zero. The dialogue adapter is
not connected to AiExtractionService; this correct sends metadata is intended for
a future consumer. Budget rules are unchanged: only explicit sends=0 settles at
zero; unknown attempted cost remains UNKNOWN. The regression asserts INVALID_RESPONSE, safe capacity message,
no cause, sends=1, zero loopback requests and no retry. Success and transport retry
checks remain enabled.
