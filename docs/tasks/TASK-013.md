# TASK-013 — internal dialogue model adapter

Base: c3d50956e8856822be69016445bb911dc2fab894.
Branch: task/013-dialogue-model-adapter. TASK-013-END and
TASK-013-DECISION-1-END were read. The original capacity concern is resolved by
DECISION-1: bounded proposal, 16 candidates/fact, explicit overflow, no truncation.
No subagents, new endpoints, migrations, persisted purposes or budget changes.
Independent review and acceptance remain pending.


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
Sufficient true requires all four facts KNOWN/NONE. Before round five it requires
null question; false requires a question. At five question is always null and
insufficiency remains a successful incomplete-information proposal, not a verdict.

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


## Changed files

- docs/ai/integration.md
- docs/api/business-facts-dialog.md
- docs/architecture.md
- docs/project-status.md
- docs/tasks/TASK-013.md
- src/main/java/com/nurlan/loanassistant/ai/ExtractionException.java
- src/main/java/com/nurlan/loanassistant/ai/FactDialogueAdapter.java
- src/main/java/com/nurlan/loanassistant/ai/FactDialogueInput.java
- src/main/java/com/nurlan/loanassistant/ai/FactDialogueResponseValidator.java
- src/main/java/com/nurlan/loanassistant/ai/FactDialogueResult.java
- src/main/java/com/nurlan/loanassistant/ai/FactModelResult.java
- src/main/java/com/nurlan/loanassistant/ai/OpenAiExtractionCall.java
- src/main/java/com/nurlan/loanassistant/ai/OpenAiFactDialogueAdapter.java
- src/main/resources/ai/fact-dialogue-instruction-v1.txt
- src/main/resources/ai/fact-dialogue-schema-v1.json
- src/test/java/com/nurlan/loanassistant/ai/OpenAiFactDialogueAdapterTest.java
- src/test/java/com/nurlan/loanassistant/ai/OpenAiLoggingProcessTest.java
- tools/openapi/test_validate.py

## Resource artifacts

- fact-dialogue-instruction-v1.txt: 4316 UTF-8 bytes, 4316 UTF-16 units.
- fact-dialogue-schema-v1.json: 8938 UTF-8 bytes, 8938 UTF-16 units.

## Verification commands

Java 21 is selected only in the PowerShell process using the existing Corretto
21.0.13 installation, with bin/java.exe and bin/javac.exe verified available.

```powershell
.\mvnw.cmd -B clean verify
docker build -t loan-assistant-openapi-validator tools/openapi
docker run --rm -v "${PWD}:/workspace:ro" loan-assistant-openapi-validator --self-test --responses target/http-contract-samples.json --responses target/http-ai-samples.json --responses target/http-ai-real-samples.json --responses target/http-ai-race-samples.json --responses target/http-fact-attempt-samples.json --responses target/http-fact-upgrade-samples.json
git diff --check
```

SDK fixtures target/fact-dialogue-samples.json carry raw wire and complete public
FactModelResult from the actual SDK path; target/fact-dialogue-overflow.json has
only the wire envelope and expected technical failure, never a public result.
Python decodes numeric tokens using Decimal. These are internal adapter fixtures,
not HTTP captures. Existing six HTTP capture sets remain actual public routes.
Fresh-process log protection now covers monthly, source-only and dialogue.
No real model quality, injection resistance or semantic completeness is established.

No merge, push, paid smoke, external provider call, dependency update or foreign
container/volume deletion is performed. No Spring integration, advance, answers,
confirmations, persistence or UI is introduced. Future edited-summary protection
is explicitly unimplemented. Review and architect acceptance remain pending.

## Учебный итог для Нурлана

1. Добавили отдельный внутренний адаптер, который читает описание и до пяти
   сохранённых ответов вместе с вопросами и предлагает факты или уточнение.
2. Он нужен, чтобы будущий сервис мог вызывать модель через проверяемую границу,
   сохраняя происхождение сведений и управление состоянием в Java.
3. Если в описании выручка 900000, а в пятом ответе 700000, предложение сохраняет
   оба свидетельства как конфликт; шестого вопроса не будет.
4. Для собеседования: «Изолировал LLM за SDK-free интерфейсом, проверил структуру
   и provenance, ограничил ресурсы и сохранил bounded retries общего транспорта».
5. Простыми словами: модель предлагает данные, Java проверяет форму и источник;
   при ошибке ничего частичного не публикуется и пользовательский раунд не теряется.


## Final local verification

Java 21 Maven Wrapper clean verify: BUILD SUCCESS, 93 tests, no failures/errors/
skips, 57.499 seconds. All existing tests remain enabled, including shared
transport cancellation, monthly/source-only regressions and fresh-JVM logging.
Docker validator rebuilt successfully; 89 Schema Objects, 466 fresh HTTP responses
from all six existing capture sets, 16 self-tests passed. The two added Python
checks validate actual SDK wire/public mapping and the overflow-only wire fixture.
git diff --check passed.

Final logs (repository root):
- target-task013-final-verify.log
- target-task013-openapi-build.log
- target-task013-openapi.log
- target/surefire-reports/ for per-class results

An earlier validator invocation ran before clean verify completed and therefore
failed on not-yet-generated fixture files. It was rerun after Maven completion;
the final counts above are from that successful run. An intermediate attempt to
reuse a log still owned by a running Maven process did not start another build.
No check was disabled to obtain success. Python in PATH was a Windows Store
alias; the existing bundled Python executable was used explicitly instead.


### TASK-013-FIX-1 вЂ” sends accounting on request-size rejection

The dialogue request-size check runs in the OkHttp network interceptor, after
OpenAiExtractionCall increments sends and enters client.responses().create. It
runs before chain.proceed, so no HTTP request reaches the loopback/server, but one
SDK send attempt is already counted. sends conservatively counts SDK send attempts
before network certainty, not confirmed server receipts. The oversized request
error now records networkCalls.size() (one), never zero. This prevents
AiExtractionService from treating a potentially sent attempt as proven zero-cost.
Budget rules are unchanged: only explicit sends=0 settles at zero; unknown attempted
cost remains UNKNOWN. The regression asserts INVALID_RESPONSE, safe capacity message,
no cause, sends=1, zero loopback requests and no retry. Success and transport retry
checks remain enabled.


### TASK-013-FIX-2
Clarified FIX-1 applies to future dialogue-adapter consumers; AiExtractionService is not integrated. Removed the extra trailing blank line from the adapter test.
