# TASK-012 — persisted fact collection attempts

Status: implemented and verified locally on 2026-11-14; independent review of
the final commit and architect acceptance remain pending. No merge or push.

## Baseline and scope

The complete TASK-012-SPEC.md was read through TASK-012-END before implementation.
Working directory: D:\IdeaProject\business-loan-assistant. The initial tree was
clean on main. HEAD, local main and fetched origin/main all matched
`ff3d831beb05e032c243eecbb1e214f93cf958f3`; origin is the expected private
https://github.com/nurandroid/business-loan-assistant.git. No task branch existed.
Created `task/012-fact-attempt-persistence` from that exact base. No applicable
AGENTS.md was found at the repository, its parent directories or within sources.
The sandbox did not expose D:, so repository commands used approved external
execution; no replacement repository or safe.directory change was made.
TASK-011 is accepted after FIX-1 according to the handoff, notwithstanding its
historical checkpoint labels. No additional agents were launched.

Implemented only:

- POST /api/applications/{id}/fact-attempts: strict dataVersion and UUID key,
  atomic attempt creation and immutable 201/Location/raw-body replay.
- GET /api/applications/{id}/fact-attempts: complete ordered, consistent history.
- GET /api/applications/{id}/fact-attempts/{attemptId}: application-scoped read.

Creation starts COLLECTING with zero counters, null facts, empty dialogue and
operations. There is no model call, fabricated UNKNOWN extraction, question,
reservation or recovery. Multiple keys create independent attempts of the same
current version. Unknown applications/attempts and foreign ownership use the
accepted errors. Strict parsing precedes range validation, then scoped key
recognition, then new-action current version/state checks. BigInteger prevents
int32 overflow; missing/null dataVersion and wrong types are INVALID_REQUEST;
integer range violations are VALIDATION_FAILED before replay lookup. Old routes
and their DTO validation are unchanged.

Advance, answers, questions, sufficiency, confirmations, analysis, manager and
UI remain planned. The internal business-facts adapter is not publicly connected.
SDK/model/prompts/schemas, 8192/512 output limits, monthly behavior, budget and
transport are unchanged. No paid or external OpenAI request occurred.

## Persistence, concurrency and atomicity

V5__fact_attempts.sql adds fact_attempts plus fact_attempt_creation_results;
V1–V4 were checked byte-for-byte unchanged. Attempts reference existing immutable
application_versions, with no copied businessDescription. UUIDs and scoped keys
are unique; the creation-result composite FK binds application, attempt and
version. Version/result FKs preserve history without cascading deletes. CHECKs
bound counters to 0 <= processed <= completed <= 5 and this slice's states to
COLLECTING/SUPERSEDED. Triggers protect immutable attempt metadata/counters,
forbid deletion and reversal, and protect the saved creation result. Future
state/round workflows will require their own migration; the accepted public
future schemas and five-round rules have not been narrowed or removed.

The action namespace is its dedicated result table keyed by application/key,
independent of application POST, PUT and monthly keys, without TTL. Saved status,
Location and original response JSON are immutable and separate from live state.
Thus POST replay still returns the exact original COLLECTING bytes after GET
shows SUPERSEDED or the application becomes RUNNING.

Creation checks committed replay first, locks the existing application row with
its bounded 3s lock timeout and rechecks replay before version/state. It then
writes the attempt/result and commits before success reaches the controller,
including deferred constraint checks. Application locks precede dependent rows;
no budget lock is taken. Concurrent same-key requests return the same result or
bounded OPERATION_IN_PROGRESS, without duplicate creation. Rollback retains no key.

A content-changing PUT atomically supersedes every unconfirmed attempt together
with its new current data, immutable snapshot and completed edit result. The
state predicate excludes CONFIRMED and already SUPERSEDED. IDs, version, time
and counters remain fixed. No-op, replay, validation/key/version/state failure
and rollback leave attempts intact. Existing separate PUT recovery transactions
remain unchanged. Create-before-PUT yields a historical SUPERSEDED attempt;
PUT-before-create rejects the stale version without an attempt/key.

GETs use read-only REPEATABLE READ for application existence plus list/item from
one consistent snapshot, no row/budget locks, recovery or writes. Lists order by
createdAt then attemptId. Expired RUNNING monthly rows stay untouched by GET and
new creation; new creation is INVALID_APPLICATION_STATE, completed replay works.

## Commands and final evidence

The inherited JAVA_HOME pointed to Java 17 and java was not on PATH. Before
Maven execution, checked the installed JDK's release file, bin/java.exe -version
and bin/javac.exe existence, then selected confirmed Corretto 21.0.13+11 for
this PowerShell process only. Global Java was not changed. This explicitly
verified existing JDK was used; no assumption that a prior Temp installation
still existed was made.

```powershell
$env:JAVA_HOME='C:\Users\Gulfira\AppData\Local\Temp\codex-task001-amazon-corretto-21\jdk21.0.13_0'
Test-Path -LiteralPath "$env:JAVA_HOME\bin\javac.exe"
& "$env:JAVA_HOME\bin\java.exe" -version
$env:PATH="$env:JAVA_HOME\bin;$env:PATH"
.\mvnw.cmd -B clean verify
docker build -t loan-assistant-openapi-validator tools/openapi
docker run --rm -v "${PWD}:/workspace:ro" loan-assistant-openapi-validator --self-test --responses target/http-contract-samples.json --responses target/http-ai-samples.json --responses target/http-ai-real-samples.json --responses target/http-ai-race-samples.json --responses target/http-fact-attempt-samples.json --responses target/http-fact-upgrade-samples.json
git diff --check
```

Final Java 21 clean verify: **81 tests**, **0 failures/errors/skips**, BUILD SUCCESS,
56.186s. This retains all 68 base tests and adds 12 HTTP/persistence tests plus
one V4-upgrade/restart test. Docker validator build succeeded. Validation passed
**89 Schema Objects**, **466 fresh actual HTTP responses**, **14 self-tests**:

| Fresh artifact | Responses |
| --- | ---: |
| target/http-contract-samples.json | 252 |
| target/http-ai-samples.json | 30 |
| target/http-ai-real-samples.json | 16 |
| target/http-ai-race-samples.json | 8 |
| target/http-fact-attempt-samples.json | 140 |
| target/http-fact-upgrade-samples.json | 20 |

All six artifacts come from the same final clean verify. Bodies remain original
HTTP strings and are decoded directly with Decimal in Python. Previous precision,
Unicode, monthly, SDK, budget, recovery and compatibility regressions stay enabled.
The new validator regression checks correct schema selection for all three
attempt routes, rejects a missing required facts field and wrong Location.
CI includes both new capture files alongside all old files; remote CI was not run.
Final git diff --check passed; generated evidence/logs remain ignored.

Final logs from repository root:

- target-task012-verify.log
- target-task012-openapi-build.log
- target-task012-openapi.log
- target/surefire-reports/ (per-class XML/text)

Earlier focused fixture runs exposed V4 setup attempting a V5-only write, then
duplicate Spring mode arguments. Both fixture issues were corrected; the upgrade
focused rerun passed (target-task012-upgrade.log), followed by the complete green
clean build above. No production constraint or regression was disabled.

## Verified significant scenarios

- Initial representation, exact replay bytes/status/Location, list empty/nonempty,
  creation time ordering and UUID tie-breaker, scoped single GET and unknown/foreign IDs.
- Application fields/version/aiStatus/verdict and AI budget unchanged by creation;
  creation and GET succeed while another transaction holds the budget row lock.
  A fictional configured key and mocked monthly extractor show zero provider
  interactions; BusinessFactsExtractor has no registered bean.
- Separate action/application key scopes, independent same-version attempts,
  stale version rejection and key reuse. SUPERSEDED GET versus original POST replay;
  no-op and old PUT replay leave attempts created after the original edit current.
- Duplicate/unknown fields, coercion, null/missing dataVersion, malformed JSON,
  UUID/header/path errors, fractional numbers, 0, negatives and oversized integers,
  range checking even with a completed key, and reusable rejected keys.
- Two concurrent same keys create one attempt/result; two different keys create
  two. Both create/PUT commit orders use latches and observed pg_stat_activity
  lock waits, not sleeps. Bounded application-lock timeout returns in-progress
  with no retained key; retry succeeds.
- A collection read paused after its first SQL read sees both COLLECTING attempts
  even when PUT commits before its list query; a later GET sees both SUPERSEDED.
- Active monthly work rejects creation and PUT without supersession. Expired
  RUNNING stays unchanged through attempt GET/list/create/replay; subsequent old
  PUT recovery still finalizes PROCESSING_INTERRUPTED separately as before.
- Real deferred constraint triggers raise at commit for creation and PUT. No
  attempt/key, version or partial supersession survives; the same keys succeed
  after removal of the test-only trigger. Failure after supersession also rolls
  back the full edit. Database guards reject metadata mutation, reversed state,
  bad references/counters, attempt deletion and saved-result mutation.
- A real V4 database is populated with an application, two immutable snapshots,
  creation/edit keys and terminal DEMO monthly operation. After V5, old rows are
  compared exactly and old HTTP GET/create/edit/monthly replays still work.
  Attempts are created and superseded; closing and rebuilding Spring contexts
  with new repositories/datasources over that same DB preserves list/item and
  exact original POST replay, including after changing configured mode to REAL.

No additional Compose smoke was run: isolated Testcontainers and context restart
cover this slice; no foreign containers or volumes were removed. No new technical
debt was invented; future advance is planned scope, not deferred mandatory work.
Local tests do not constitute independent review or architect acceptance. This
stage deliberately does not establish model semantics or dialogue correctness.

## Changed files

- .github/workflows/verify.yml
- README.md
- docs/api/business-facts-dialog.md
- docs/api/openapi.yaml
- docs/api/verification.md
- docs/architecture.md
- docs/project-status.md
- docs/tasks/TASK-012.md
- src/main/java/com/nurlan/loanassistant/application/ApplicationRepository.java
- src/main/java/com/nurlan/loanassistant/application/ApplicationService.java
- src/main/java/com/nurlan/loanassistant/facts/FactAttempt.java
- src/main/java/com/nurlan/loanassistant/facts/FactAttemptController.java
- src/main/java/com/nurlan/loanassistant/facts/FactAttemptRepository.java
- src/main/java/com/nurlan/loanassistant/facts/FactAttemptService.java
- src/main/resources/db/migration/V5__fact_attempts.sql
- src/test/java/com/nurlan/loanassistant/FactAttemptHttpIntegrationTest.java
- src/test/java/com/nurlan/loanassistant/FactAttemptUpgradeIntegrationTest.java
- tools/openapi/test_validate.py
- tools/openapi/validate.py

## Учебный итог для Нурлана

Сохранили попытку сбора сведений отдельно от версии заявки и результата HTTP-
операции. Это позволяет восстановить историю после перезапуска и безопасно
повторять запросы. Пример: создаём попытку версии 1, меняем описание через PUT —
GET показывает SUPERSEDED, а повтор исходного POST с тем же ключом возвращает
тот же 201 и COLLECTING. Модель ещё не вызывается; вопросы и ответы появятся
в отдельном этапе.

Для собеседования: «Я разделил текущую попытку и неизменяемый результат создания,
чтобы идемпотентный повтор не зависел от последующих изменений. В PostgreSQL
связал попытку с неизменяемой версией заявки и сериализовал создание и PUT общей
блокировкой строки. Изменение версии и устаревание попыток коммитятся атомарно,
а чтение истории получает согласованный снимок. Проверил реальные HTTP-ответы,
гонки, rollback при commit, миграцию и восстановление после перезапуска».
