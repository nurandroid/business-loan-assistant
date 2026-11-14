# TASK-011 — initial business-facts extractor

Status: implemented locally; independent review and architect acceptance pending.
Date: 2026-11-14. Branch: `task/011-business-facts-extractor`.
Base/main verified: `018e937029468ed173d8a81905d03fd4c23452b8`.
The working tree was clean before creating the requested branch. No merge/push.

## Delivered boundary

An explicitly constructed internal adapter proposes MONTHLY_REVENUE,
OPERATING_EXPENSES, EXISTING_OBLIGATION_PAYMENTS and REPAYMENT_SOURCE from the
exact saved businessDescription. The caller supplies trusted attemptId and
positive int32 dataVersion; the adapter has no repository access. SDK-free
immutable records expose the accepted BusinessFacts shape and safe metadata.
The adapter has no Spring registration or public REAL operation connection.

No routes, migrations, persisted purposes/attempts, accepted answers, dialogue,
sufficiency assessment, question generation, confirmation, analysis or UI were
added. No draft, user correction or confirmed fact can be written by this adapter.
The future caller must resolve the immutable version, authorize the attempt,
reserve its own budget, invoke outside transactions and guard final publication.

The existing monthly adapter delegates its transport to OpenAiExtractionCall.
The transport/retry/envelope/cleanup body is reused rather than duplicated;
SDK 4.101.0, pinned model, monthly instruction/schema, 512 output tokens, safe
monthly error text, endpoints, budget and reservation calculations are retained.
The new path adds its own error label but keeps the same technical error kinds.

## Shape, conversion and checks

Provider v1 uses all four canonical fact names, required nullable fields,
closed objects, state/period enums and candidate quote/submittedValue/period.
Java supplies SOURCE_TEXT/dataVersion/attemptId/null round from trusted input.
No value is converted, rounded or discarded. The future question/sufficient
wrapper is deliberately outside this initial extraction boundary.

The provider schema omits TASK-010 allOf/if/then and uniqueItems composition.
Strict Jackson parsing independently checks requiredness, extra/duplicate
properties, types, trailing tokens and bounded output; Java also enforces
state-dependent nulls, candidate membership/uniqueness, kopecks and periods.
No general JSON Schema engine or new dependency was introduced. Lossless
fixtures from the actual SDK path are validated by the project's Python
JSON Schema engine against both wire and accepted OpenAPI BusinessFacts,
then reverse-mapped to demonstrate that only trusted provenance was added.

UNKNOWN is distinct from explicit KNOWN zero and cited NONE. NONE only applies
to obligations or repayment source and requires a cited null claim. KNOWN
requires matching supporting candidates. Other currencies/ambiguous wording
stay unresolved string candidates. Annual amounts are not converted. Numeric
claims compare as BigDecimal by value; equal values from different quotes are
accepted without conflict. CONFLICT requires a description and different
incompatible claim values, rather than metadata or quotation differences.
Two numeric amounts concern the same period; absence can contradict a positive
obligation payment. UNKNOWN cannot hide such incompatible numeric claims.

Citation substring membership proves wording appeared, not that it supports
an interpretation. Java cannot prove semantic incompatibility of text,
explicitness of absence, completeness, or real-model injection resistance.
Those limitations remain for model evaluation and entrepreneur review.
Invalid output is a safe technical failure, never a successful unknown result.

## Limits and budget handoff

Full source: 10,000 safe UTF-16 units, untrimmed. Each fact has at most four
candidates; quotes and text values are at most 256 units; conflict description
at most 512; result JSON at most 65,536. Output is capped at 8192 tokens.
These internal resource bounds reject oversize output; they do not truncate or
change the accepted public contract. 8192 allows a multi-fact result with
citations while bounding generation, but does not guarantee that every maximum
Unicode/escaped result fits or completes in time.

The same two-send, 12s attempt / 25s network budget and cancellation apply.
SDK HTTP logging is explicitly OFF. There are no tools or provider history;
store=false and strict Responses structured output are preserved.
Instruction and user-controlled data are separate request fields.

[Integration documentation](../ai/integration.md#bounds-and-later-reservation)
records exact resource sizes, model limits, checked official sources, rates,
parameters to pin for future reservation and a conservative candidate
$0.673728 logical-call bound ($0.674 rounded upward). This reserve is not wired
into operations. The old monthly reserve is untouched. Future input/answers,
price or schema changes require a new bound. Unknown possible-send cost cannot
be released based on last-response usage. No paid call or real smoke occurred.

## Validation

Commands from repository root, with Java 21 selected for this process:

```powershell
$env:JAVA_HOME = Join-Path $env:TEMP 'codex-task001-amazon-corretto-21\jdk21.0.13_0'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
.\mvnw.cmd -B clean verify
docker build -t loan-assistant-openapi-validator tools/openapi
docker run --rm -v "${PWD}:/workspace:ro" loan-assistant-openapi-validator --self-test --responses target/http-contract-samples.json --responses target/http-ai-samples.json --responses target/http-ai-real-samples.json --responses target/http-ai-race-samples.json
git diff --check
```

Final local results: Java 21 clean verify passed **66 tests**, zero failures,
errors or skips (56.414s). OpenAPI passed **89 Schema Objects**, **306 freshly
captured HTTP responses** and **12 self-test regressions**, including seven
wire-to-contract fixture pairs. `git diff --check` passed. Logs:
`target-task011-verify.log`, `target-task011-openapi-build.log` and
`target-task011-openapi.log`. The new adapter has 15 SDK/HTTP tests; the shared
fresh-JVM logging regression adds the business-facts case while preserving the
monthly case. The final transport movement comparison found only the expected
decoder delegation change in the retry/network/cleanup block.
Generated evidence is ignored under target/ or target-task011-*.log; none is
committed as a fabricated HTTP sample. No new route appears in HTTP captures.

The meaningful matrix includes complete/partial/missing facts, zero/NONE,
exact >2^53 money and exponent/trailing-zero forms, invalid precision/negatives,
annual/foreign currency preservation, provenance tampering and invalid quotes,
real/fake conflicts and duplicate claims, all required/null/type/extra/duplicate
JSON cases, refusal/incomplete/provider/malformed responses, bounded sends,
request isolation, native timeout cleanup and fresh-process debug-log secrecy.
Existing monthly and PostgreSQL/HTTP/recovery/budget tests remain enabled.

The first focused run exposed cold SDK initialization consuming a sub-second
test budget. The timeout regression now warms the SDK before timing two native
calls and checks terminal events/zero active calls; production timeout behavior
was not relaxed. No external provider call was needed.

## Changed files

- src/main/java/com/nurlan/loanassistant/ai/BusinessFacts.java
- src/main/java/com/nurlan/loanassistant/ai/BusinessFactsExtractor.java
- src/main/java/com/nurlan/loanassistant/ai/BusinessFactsInput.java
- src/main/java/com/nurlan/loanassistant/ai/BusinessFactsResult.java
- src/main/java/com/nurlan/loanassistant/ai/BusinessFactsResponseValidator.java
- src/main/java/com/nurlan/loanassistant/ai/OpenAiBusinessFactsExtractor.java
- src/main/java/com/nurlan/loanassistant/ai/OpenAiExtractionCall.java
- src/main/java/com/nurlan/loanassistant/ai/OpenAiMonthlyRevenueExtractor.java
- src/main/java/com/nurlan/loanassistant/ai/ExtractionException.java
- src/main/resources/ai/business-facts-instruction-v1.txt
- src/main/resources/ai/business-facts-schema-v1.json
- src/test/java/com/nurlan/loanassistant/ai/OpenAiBusinessFactsExtractorTest.java
- src/test/java/com/nurlan/loanassistant/ai/OpenAiLoggingProcessTest.java
- tools/openapi/test_validate.py
- docs/ai/integration.md
- docs/api/business-facts-dialog.md (delivery status only)
- docs/architecture.md
- docs/project-status.md
- docs/tasks/TASK-011.md

## Learning note

For "Revenue 900000 RUB monthly. Expenses 600000 RUB monthly. No obligations."
the model proposes monthly revenue/expenses, cited NONE obligations and UNKNOWN
repayment source. Java parses exact amounts, checks each citation and state,
then adds trusted version/attempt references. Only this validated proposal
returns; the draft remains unchanged. A conflicting revenue statement retains
the two claims with a description until later explicit review.

Interview explanation: isolate the provider behind a domain interface, treat
model output as untrusted, separate schema shape from domain/provenance checks,
keep money exact, preserve ambiguity and evidence, bound retries/cost and delay
publication until a later guarded operation. Local stubs prove client behavior,
not real-model semantic quality.


## TASK-011-FIX-1 — numeric equality in candidate uniqueness

Base verified: `d995155a42e2f81fffebe60373499d2d8569747b`, on
`task/011-business-facts-extractor`, with a clean tree before the fix.
This is a separate corrective commit; history is not rewritten. Repeat
independent review and architect acceptance are pending. No merge or publication.

### Defect and local correction

`result.contains(candidate)` delegated to record Candidate.equals and then
BigDecimal.equals, which includes scale. An integer token 700000 and a decimal
or exponent token for the same value could therefore evade duplicate detection
when all remaining fields matched. A third genuinely different amount made the
surrounding CONFLICT otherwise valid, so the adapter returned a proposal that
violated the accepted BusinessFacts uniqueItems constraint.

A regression using the actual adapter, official SDK and loopback HTTP stub was
run before changing validation. It failed as expected because the response was
accepted instead of throwing (target-task011-fix1-red.log).

The local sameCandidate check uses BigDecimal.compareTo for two numeric
submitted values and exact equality for origin, dataVersion, attemptId, round,
quote and period. Non-numeric submitted values also use exact equality. Public
record equals/hashCode are unchanged. A duplicate rejects the entire response
with safe INVALID_RESPONSE, one send and no exposed cause; nothing is silently
removed, converted, rounded or repaired. Matching amounts with different valid
quotes remain separate candidates. Existing genuine-conflict rules still apply.

### Permanent regressions and contract alignment

The SDK/HTTP regressions cover 700000 against 700000.0, 700000.00, 7e5,
7.00000e5 and 7000000e-1. Each same-quote duplicate fails safely without retry.
Each different-quote form remains accepted alongside the distinct exact claim
9007199254740993.01, whose precision is asserted in the returned result.
Raw numeric spellings are inserted directly into JSON so fixture construction
cannot normalize away the defect before it reaches the SDK/adapter.

The accepted corpus adds an eighth wire/contract pair for a scale-different,
different-quote conflict. The rejection test emits five rejected raw wire cases
under target/business-facts-rejected-samples.json. A new OpenAPI self-test parses
these losslessly with Decimal, checks their valid provider wire shape, restores
trusted source provenance and requires the unchanged BusinessFacts schema to
reject them specifically at monthlyRevenue.candidates with uniqueItems. Neither
the provider schema nor the accepted contract is expanded to accept duplicates.

### Commands and results

All Java commands use the existing process-local Java 21 setup shown above.

```powershell
.\mvnw.cmd -B '-Dtest=OpenAiBusinessFactsExtractorTest#rejectsNumericallyDuplicateCandidatesAcrossScalesAndExponents' test
.\mvnw.cmd -B clean verify
docker build -t loan-assistant-openapi-validator tools/openapi
docker run --rm -v "${PWD}:/workspace:ro" loan-assistant-openapi-validator --self-test --responses target/http-contract-samples.json --responses target/http-ai-samples.json --responses target/http-ai-real-samples.json --responses target/http-ai-race-samples.json
git diff --check
```

The focused pre-fix run failed as expected: 1 test, 1 failure (missing expected
exception). Final post-fix Java 21 clean verify passed **68 tests**, zero
failures/errors/skips, in 58.656s. The rebuilt project OpenAPI validator passed
**13 self-tests**, **89 Schema Objects** and **306 fresh HTTP responses** from
that clean build. The compatibility checks include eight accepted wire/contract
pairs and five rejected scale/exponent duplicate cases. `git diff --check`
passed. Only the four files listed below are changed by FIX-1.
Logs: target-task011-fix1-red.log, target-task011-fix1-verify.log,
target-task011-fix1-openapi-build.log and target-task011-fix1-openapi.log.

Changed files for this fix only:

- src/main/java/com/nurlan/loanassistant/ai/BusinessFactsResponseValidator.java
- src/test/java/com/nurlan/loanassistant/ai/OpenAiBusinessFactsExtractorTest.java
- tools/openapi/test_validate.py
- docs/tasks/TASK-011.md

The monthly path, transport, limits, budget, public types and schemas are
unchanged. No paid call or Compose scenario is run. SDK tests use loopback and
a fictional key; no new claim about real-model semantic quality is made.

### Learning note

Exact storage and numeric equality are separate concerns. BigDecimal preserves
700000 and 700000.0 exactly, but equals also compares their scale. compareTo
recognizes their equal numeric value without double conversion or rounding.
For candidate uniqueness that numeric comparison is combined with exact equality
of the other fields: a different quote preserves distinct evidence, while scale
alone cannot manufacture another candidate.
