# Project Decisions

## TASK-020: replace facts through immutable successors

Keep one root per attempt, explicitly link successors, and retain the source AI
operation. Do not create fake attempts or mutate old responses. Reconcile
correction intent against immutable confirmed candidates through its own parse
entry point, including inherited server USER_EDIT. Copy unchanged facts and bound
changed active evidence; audit stays in ancestors.

Correction commit is the cut-off for new manager actions and analysis reservations
on ancestors, independent of review status or product. Share the application row
lock and reinforce eligibility in PostgreSQL. Permit in-flight analysis to finish;
never cancel/release its mutex, budget or accounting as a side effect of correction.
Use read-only context and POST capability preview; unsupported DEMO corrections
are still valid replacements. The actual DEMO reservation repeats the same matcher.
See [contract](api/fact-corrections.md).


## TASK-018: review saved analyses and derive state from immutable actions

One review identifies one successful CREDIT_ANALYSIS, including pre-V9 operations
and all verdicts. Never resolve it through latest confirmation/report or active
product. Multiple reports have independent reviewStatus; manager actions do not
replace lifecycleStatus, aiStatus or verdict. CLOSE is not a bank decision and
MANAGER_DEMO is not authentication.

Use append-only actions and completed HTTP results with a deferred commit
constraint, without a mutable workflow aggregate. The application row lock
serializes commands and PUT without recovery or budget locking. Exact replay
precedes currentness/state checks after static validation. Historical materials
remain readable; new commands require the current dataVersion.

## TASK-017 SPEC-REVISION 2

Use nominal 18.00% annual demo interest, monthly annuity payments and Java DECIMAL128/HALF_UP calculation. Pin immutable productVersion/calculationVersion and saved terms/plan at reservation; rate changes require a new productVersion. Three-field request includes expectedProductVersion; success is unique per confirmation/product pair. This financial calculation does not decide the AI verdict. No DSCR/scoring or numeric rejection threshold. See [contract](api/credit-analysis.md).


This document records the agreed decisions and why they were chosen. Product behavior is specified in [requirements](requirements.md); the implemented and planned system shape is in [architecture](architecture.md).

## Product and delivery

- **Local educational demo with fictional data.** The project demonstrates Java, real LLM integration, and workflow automation without requiring hosting, real customer data, or a public site.
- **One Spring Boot project with PostgreSQL, REST, a simple web UI, Compose, and GitHub Actions.** This keeps the demonstration operable locally while exercising a conventional Java service and persistent database.
- **Real OpenAI integration plus an explicitly identified prepared-response mode.** Real model behavior is a core learning objective; prepared responses support predictable demonstrations but must not be misrepresented as model output.
- **No OCR, document ingestion, CRM, messaging, external checks, RAG, vector store, or in-app multi-agent system.** These integrations add scope without being needed for the primary workflow.

## Analysis and human control

- **Java controls V12 clarification. The LLM interprets evidence and produces the preliminary assessment.** As confirmed in [TASK-035](tasks/TASK-035.md), on V12 Java chooses the first unasked unresolved topic in this order: monthly revenue, operating expenses, payments on existing obligations, and repayment source. Java uses the topic's fixed question template and decides when to present the summary. The model extracts facts and evidence from the application and interprets answers. Once a topic has been asked, an answer that leaves it unresolved does not cause another question on that topic. The pre-V12 path retains provider-directed questions and readiness. Java preserves validation, history, limits, and exact calculations.
- **Evidence, explicit unknowns, and user confirmation are required.** Facts retain supporting excerpts; unknown differs from zero; the entrepreneur can edit and confirm the summary. This prevents invented or silently substituted facts from becoming the basis of a report.
- **V12 ends when eligible topics are exhausted.** A fresh V12 attempt can ask at most four questions. The hard boundary of five rounds remains for compatibility. A round is one question and one answer. Technical retries do not count. Explicit confirmation still precedes analysis, and incomplete information alone cannot cause an automatic rejection.
- **Use three semantic verdicts and keep them separate from technical and manager states.** `RECOMMEND_FOR_REVIEW`, `NOT_RECOMMENDED`, and `INSUFFICIENT_INFORMATION` distinguish evidence outcomes. Processing errors must not appear as a negative verdict, and every completed case remains visible to a manager.
- **Age and proportionality rules are contextual.** Three-to-under-six months warrants attention; under three months alone is not a rejection. Confirmed extreme disproportionality or an explicitly consumer purpose can independently stop a recommendation. Unknown repayment source is not confirmed absence.
- **Human manager action is explicit.** Taking work allows an optional comment; closing requires one. Final credit approval remains outside the demo.

## History, reliability, and operations

- **Reports bind to immutable confirmed versions.** Edits and analyses retain history. A changed application gets a fresh attempt with its own topic history and the same hard limit. Manager actions do not silently transfer to a new version. This makes it clear what information was assessed and acted on.
- **Persist state and make retries bounded and safe.** Timeouts, bounded retries, manual recovery, and duplicate-action protection support failure recovery. Exactly-once API charging cannot be promised after an ambiguous network outcome.
- **Keep credentials server-side and cost controls explicit.** Never commit or log the API key. Constrain calls, input size, and spending; the $5–10 target is a goal, not a guarantee. CI remains independent of paid APIs.
- **Retain local PostgreSQL data in a named volume.** Ordinary restarts should preserve data; documented backup and upgrade steps are required before project completion.
- **Test deterministic mechanics automatically and model behavior manually.** CI covers core application logic without paid APIs. Defined AI scenarios are documented and rerun after changes to model, instructions, or schema.

## Initial application API contract (TASK-003)

- **The first API operation creates a draft only.** `POST /api/applications` stores version 1 with lifecycle `DRAFT`, AI status `IDLE`, and no verdict. It does not launch dialogue or analysis and does not put the application in the manager's completed queue.
- **Creation is safely repeatable through a required UUID key.** Keys are unique for create operations within one application instance, stored in PostgreSQL without automatic expiry, and atomically associated with one completed application. Equivalent normalized retries replay the same `201`; changed data conflicts; a concurrent unfinished operation returns `OPERATION_IN_PROGRESS`. Invalid requests reserve no key, and completed operations remain recognizable after restart.
- **Trim only string edges before validation and storage.** Java `String.strip()` removes edge characters recognized by `Character.isWhitespace`; it does not promise to remove every visually whitespace-like character. Interior text is preserved. After trimming, non-emptiness and limits are checked with Java `String.length()` in UTF-16 code units, so a supplementary character counts as two. These server checks are described in OpenAPI descriptions rather than input `minLength`/`maxLength`, which would not express post-normalization limits correctly.
- **Validate money by numeric value, with no rounding.** Parse JSON numbers directly as `BigDecimal`, require the inclusive RUB bounds and `stripTrailingZeros().scale() <= 2` (equivalently, a multiple of 0.01). Trailing zero notation does not change validity or idempotency equivalence: `300000`, `300000.00`, and `300000.000` represent the same amount; `300000.001` is invalid. No intermediate `double` or silent rounding is allowed.
- **Java validates fields but does not make business rejection decisions during draft creation.** Age zero is accepted, and missing financial indicators in the narrative are not validation failures. Java does not reject based on business age or loan-purpose meaning.
- **Local demonstration access is not authentication.** A role switch is explicitly not treated as an access-control boundary.

## Development and acceptance workflow

- **2026-11-28 — Record owner decisions as they are made.** The owner approved
  an AGENTS.md rule requiring the architect to record every agreed choice,
  declined option, and plan or process change immediately, with its date,
  description, and reason. This preserves the rationale across handoffs.
- **2026-11-28 — Carry TASK-036 closeout and the decision-recording rule in the
  next task branch.** The owner approved both documentation changes for the
  TASK-037 branch, with no separate review of the AGENTS.md rule. This keeps
  the publication record and avoids a standalone PR for the closeout.
- **2026-11-28 — Run the final live evaluation with separate technical and
  semantic stop rules.** The owner approved the nine scenarios in
  [TASK-037](tasks/TASK-037.md), OpenAI `gpt-5.4-mini-2026-03-17`, a USD 1.25
  application cap and a 28-operation ceiling. A technical failure stops the
  whole run to protect the budget and accounting. An incorrect fact, verdict or
  unexpected question ends that scenario. Record the discrepancy and continue
  with the next planned scenario to collect independent evidence. Report
  expected outcome, observed outcome and cost for all nine in Russian.
- **2026-11-28 — Correct V12 dialogue before continuing TASK-037.** The owner
  approved instruction v6 with schema v2 and offline checks to distinguish
  explicit corrections from unresolved claims. The follow-up adds bounded,
  evaluation-only retention of rejected dialogue output because the discarded
  payload prevented diagnosis of two live incidents. It is disabled by default.
  After publication, repeat S03 and S07, then run S08–S12. The ceiling is
  33 operations including the initial nine, with the same USD 1.25 total cap,
  model, and stop rules.
- **2026-11-29 — Carry the TASK-038 closeout in the TASK-037 continuation.**
  The owner directed the architect to record publication on the continuation
  branch so the live evaluation carries its verified runtime reference.
- **2026-11-29 — Authorize the paid TASK-037 continuation.** The owner
  confirmed the start on published runtime `96cf6a8c09dd0c8c454a6e0c436f3c2e21703d9f`
  with dialogue v6/schema v2, rejected-output capture enabled, and the frozen
  order S03, S07, S08–S12. Keep the existing model, stop rules, USD 1.25 total
  cap, and ceiling of 33 operations including the initial nine. Report in
  Russian. The continuation collects the remaining live acceptance evidence.
- **2026-11-29 — Границы роли архитектора.** Архитектор не выполняет прогоны, скрипты, код, проверки и работу со стендом; всё выполнение — у исполнителя.
  Причина — лимиты Codex владельца.
- **2026-11-29 — Дозапуск TASK-037.** Владелец принял результаты продолжения
  и поручил исполнителю дозапустить только S11Y и S12 в пределах прежних
  лимитов и правил остановки, чтобы собрать недостающие наблюдения.
- **2026-11-29 — TASK-037 закрыта с открытыми случаями.** Опубликована через
  [PR #18](https://github.com/nurandroid/business-loan-assistant/pull/18), merge
  `086382f63c0fc1f48a661f2700c152483d53f921`. Владелец подтвердил зелёные
  `verify` и `ui-e2e` на merge SHA в `main` и отметку в PR об освобождении
  правки роли в `AGENTS.md` от независимого ревью. S11Y остановился на
  третьей операции (`INVALID_RESPONSE/CITATION_MEMBERSHIP`), S12 не
  запускался. Учтено 26 из 33 операций, USD 0.092440 расчётных расходов,
  USD 0 удержаний. Оба случая остаются открытыми, поскольку ожидаемые
  исходы не наблюдались.
- **2026-11-29 — Владелец одобрил только офлайн-этап TASK-039.**
  Разобрать привязку цитаты к раунду и ошибочный `KNOWN` в S11Y.
  Начать с точечной правки инструкции. Java менять только при воспроизводимом
  дефекте проверки, сохранив отклонение цитат из чужого раунда. Такой порядок
  ограничивает изменения диагностированными причинами и сохраняет защиту
  привязки доказательств. Записи о закрытии TASK-037 входят в ветку TASK-039.
- **2026-11-29 — Рамки платного этапа TASK-039 приняты как черновик.**
  Владелец отложил разрешение на запуск до результатов офлайн-этапа.
  Черновик: S11Y → S12, 10 новых операций, 36 суммарно и USD 1.25 суммарно
  с учётом USD 0.092440 расходов и удержаний, прежние правила остановки.
  Если инструкция изменится, до отдельного одобрения оценить необходимость
  одного или двух живых регрессионных сценариев, включая S07 как кандидата,
  и обосновать итоговый потолок. Оценка нужна из-за возможного влияния
  правки на ранее пройденные диалоги.
- **2026-11-30 — Приёмка офлайн-этапа TASK-039.** Независимое повторное
  ревью `a42d13ed6c8a95b4968f3b361e090bd985cfc1b4` закрыло три замечания
  без новых. Принята точечная правка инструкции v7/v2 с сохранением
  проверки цитат Java. По логам исполнителя прошли 351 серверный и 41
  браузерный тест. Это основание принять офлайн-этап. Для публикации
  требуется одобрение владельцем точного итогового HEAD. Три процессные
  правки в `AGENTS.md` освобождены владельцем от независимого ревью.
- **2026-11-30 — Владелец одобрил живой этап TASK-039 после публикации
  офлайн-этапа.** Порядок S11Y → S12 → S07 → проза → сумбурный текст →
  смешанное описание ставит обязательные и регрессионный сценарии перед
  новыми входами. В трёх новых случаях отклонение валидатором или сбой
  диалога завершает только текущий текст с записью результата, чтобы
  сохранить независимые наблюдения по остальным. Ошибки учёта, тайм-аут,
  `UNKNOWN` в учёте, нехватка резерва и потолок останавливают весь прогон.
  Для смешанного текста подтверждённые факты деловой части должны быть
  извлечены с цитатами, а посторонняя часть проигнорирована. Это проверяет
  сохранение полезных данных, а ожидание всех `UNKNOWN` относится только
  к прозе и сумбурному тексту. Модель `gpt-5.4-mini-2026-03-17`, максимум
  34 новые операции и 60 суммарно, USD 1.25 суммарно с учётом USD 0.092440
  прежних расходов и удержаний. Исполнитель замораживает входы и ожидания
  до первого платного вызова. Ручных платных повторов нет.
- **2026-11-30 — Решение архитектора по ревью живого этапа TASK-039.**
  Ревью `84f776d322fa47907ddae069f3983960279dbdbf` в
  `.reviews/TASK-039-review.md` подтвердило 25 новых операций и отправок:
  21 диалог (USD 0.064695), 4 анализа (USD 0.021820). Итого USD 0.086515
  за этап, 51 операция и USD 0.178955 суммарно, USD 0 удержаний. Вердикт
  ревью — требуются правки отчёта. Исполнитель уточняет результаты и причины
  остановок, исправляет оценку S12 (вердикт верен, сравнение платежа
  64 176 ₽ с расходами 250 000 ₽ ошибочно), отмечает неподтверждённую разбивку
  в `ebabb8d` и признанное редактирование через cat/sed вопреки AGENTS.md.
  Исправление отчёта выполняется офлайн, затем новый SHA идёт на ревью.
- **2026-11-30 — Трактовка результата S11Y и смешанного текста.**
  Личная цель как кандидат источника при `UNKNOWN` — семантическое
  расхождение с v7. Валидатор принял ответ и состояние осталось
  `UNKNOWN`; остановка сценария по исходным критериям была обоснованна.
  В смешанном тексте цитата без точки является подстрокой, а остановку
  вызвало требование точки в замороженной проверке. Первое извлечение
  подтверждено, дальнейший диалог и вердикт не наблюдались. Повтор
  смешанного текста исключён из предложения, поскольку остановка не
  доказывает ошибку модели.
- **2026-11-30 — Владелец одобрил один диагностический прогон S11Y.**
  Один свежий S11Y на опубликованном v7/v2,
  `gpt-5.4-mini-2026-03-17`, до 6 новых операций (до 57 суммарно),
  ожидаемая стоимость около USD 0.02. Общий лимит USD 1.25 включает
  USD 0.178955 прежних расчётных расходов и удержания; резерв на операцию
  USD 0.894912. Прошлое разрешение относилось к завершённому прогону.
  До запуска заморозить единственное диагностическое исключение:
  повтор той же цитаты-кандидата при сохранённом `UNKNOWN` фиксируется
  как расхождение, но позволяет проверить цитату раунда 2, ответ об
  отсутствии источника, `NONE` и `NOT_RECOMMENDED` по личной цели.
  Любое другое расхождение, отклонение валидатора, техническая ошибка,
  тайм-аут, `UNKNOWN` в учёте, нехватка резерва или потолок останавливают
  повтор. Ручных платных повторов нет. Чтобы пройти один цикл повторного
  ревью, исполнитель в одной сессии исправляет отчёт офлайн, выполняет
  прогон и сдаёт оба результата на одном итоговом SHA. Публикация не одобрена.
- **2026-11-30 — Ветку живого этапа оставить под текущим именем.**
  `task/040-live-v7-evaluation` содержит отчёт живого этапа TASK-039.
  При публикации указать это в PR. Сохранение имени соответствует правилу
  сохранять существующие ветки и позволяет однозначно связать отчёт
  с уже проверенным коммитом.
- **2026-11-30 — TASK-039 закрыта с зафиксированными расхождениями.**
  Живой этап опубликован через
  [PR #20](https://github.com/nurandroid/business-loan-assistant/pull/20),
  merge `324bbc6c95d159bf0690da2e20adff09d9fea4d0`. По отчёту о публикации
  оба чека PR и [CI на merge SHA](https://github.com/nurandroid/business-loan-assistant/actions/runs/46367745688)
  зелёные. Независимое ревью и приёмка подтвердили достаточность отчёта
  об оценке с сохранением расхождений S11Y и ограничений остальных наблюдений.
  Итоговый журнал: 56 операций, USD 0.197821 расчётно, USD 0 удержано.
- **2026-11-30 — S12-DIALOGUE-RULE закрыт для актуального пути.**
  В TASK-036 схема V12 убрала поля провайдера `question` и `sufficient`,
  к которым относились старые проверки. В TASK-039 канонический S12
  на v7/v2 дошёл до анализа с `INSUFFICIENT_INFORMATION` и сохранил
  источник `UNKNOWN`. Этого достаточно для закрытия как снятого с
  актуального пути. Причина исходного отказа v4/v1 неизвестна, исправление
  старого контракта не подтверждено. Ошибка сравнения сумм в отчёте S12
  сохраняется как отдельное наблюдение.
- **2026-11-30 — Номер TASK-040 пропущен**, поскольку `task/040-live-v7-evaluation` уже использована для живого этапа TASK-039.
- **2026-11-30 — Владелец одобрил TASK-041.** Документируем резервное
  копирование, восстановление и обновление схемы и проверяем их на одной
  изолированной вымышленной базе. Это закрывает пробел в доказательствах
  восстановления без риска для DEMO и пилота. Записи о закрытии TASK-039
  и S12-DIALOGUE-RULE входят в ветку TASK-041. N+1 и палитру вынесли
  в отдельную небольшую задачу перед финальной демонстрацией, чтобы
  ограничить TASK-041 проверкой восстановления.
- **2026-11-30 — TASK-041 закрыта.** Опубликована через
  [PR #21](https://github.com/nurandroid/business-loan-assistant/pull/21),
  merge `cbd8f60ab4e3e39f9e7b63cf6b62c65d38f74734`. Владелец сообщил,
  что `verify` и `ui-e2e` прошли на
  [этом SHA в main](https://github.com/nurandroid/business-loan-assistant/actions/runs/46397215670).
  Основание закрытия — пятая репетиция восстановления и обновления
  (37 проверок, 0 провалов) и независимое ревью безопасной очистки.
- **2026-11-30 — Владелец одобрил TASK-042 (S).** Пакетно читать историю
  попыток и проверить постоянное число запросов. Собрать значения цветов
  в одном блоке CSS-переменных, сохранив смысловые цвета статусов,
  предупреждений и ошибок и контраст текста по WCAG AA. Снимки ключевых
  экранов до и после на 1360 px сохранить вне Git для просмотра владельцем.
  Это уменьшит число запросов и упростит смену палитры перед демонстрацией
  при сохранении поведения UI. Записи о закрытии TASK-041 входят в ветку
  TASK-042.
- **2026-11-30 — TASK-042 закрыта.** Опубликована через
  [PR #22](https://github.com/nurandroid/business-loan-assistant/pull/22),
  merge `eb896fc3ffe25e3f154faffdea9874b84fef79f4`. Владелец подтвердил
  `verify` и `ui-e2e` на [этом SHA в main](https://github.com/nurandroid/business-loan-assistant/actions/runs/46433627871).
  N+1 и палитра закрыты по результатам теста, ревью и просмотра снимков
  владельцем. Существующий перенос названия в списке менеджера остаётся
  отдельным неблокирующим пунктом. Записи о закрытии и обновление реестра
  техдолга входят в следующую ветку.
- **2026-11-30 — Владелец одобрил TASK-043 (S).** Готовим README на
  английском с коротким разделом на русском, DEMO-данные, скриншоты и
  сценарий видео для работодателя. Владелец записывает видео. Показываем
  три вердикта, сначала проверяем существующий маршрут к
  `NOT_RECOMMENDED`, список менеджера показываем только на 1360 px.
  Это даёт воспроизводимый показ без правки узкой таблицы. В начале README
  объясняем проверку цитат, бюджет, результаты живой оценки и роли агентов
  под контролем владельца. Используем только подтверждённые факты, чтобы
  границы проверки и наблюдавшиеся расхождения были понятны.
- **2026-12-01 — TASK-043 закрыта, запланированные задачи проекта завершены.**
  Материалы опубликованы через
  [PR #23](https://github.com/nurandroid/business-loan-assistant/pull/23),
  merge `54077cbb4164f22e307c847ef8df901a073096fa`. По отчёту публикации
  оба чека на PR и в [CI на main](https://github.com/nurandroid/business-loan-assistant/actions/runs/46479119603)
  зелёные. Репетиция и ревью подтвердили маршрут по трём вердиктам.
  Владелец записывает видео. Неблокирующий перенос в списке менеджера и
  наблюдения по REAL-ответам S08, S11Y и S12 зафиксированы в статусе.
- **2026-12-01 — Владелец одобрил отдельный docs-only PR для закрытия проекта.**
  Ветка `docs/project-closeout` от `origin/main`, без новой TASK. Объём
  ограничен записями архитектора в `docs/tasks/TASK-043.md`,
  `docs/project-status.md` и `docs/decisions.md`, поэтому независимое ревью
  не требуется. Исполнитель сверяет список файлов по diff, выполняет
  `git diff --check` и передаёт точный SHA для отдельного одобрения
  публикации. В PR указывает основание отсутствия ревью.
- **The architect defines requirements, contracts, and task order.** This keeps each implementation task bounded and aligned with the agreed system design.
- **An executor implements one bounded task on its own branch and performs the required checks.** The executor reports the resulting commit and evidence; work is not implicitly merged or published.
- **The primary reviewer is Codex in a separate session, GPT-6.2 Sol, High, for every task.** The reviewer checks the exact commit and diff, reproduces checks where possible, and writes only the Git-ignored `.reviews/TASK-NNN-review.md`. The architect reads the report in the shared checkout.
- **The optional external reviewer is Gemini Hydrogen at the High reasoning level, through the owner's subscription.** It is recommended for M/L tasks to check avoidable complexity and reuse. It can also give a second opinion on high-risk tasks when requested. The architect specifies whether a package is needed and its exact range in the TASK. When requested, the executor exports `REVIEW.txt` at the end of the task outside the repository with `tools/package-review.ps1 -Format Text` and its secret filter, and records the path. The owner sends Gemini only the package within the agreed scope. The architect records when the recommended M/L review was skipped. DeepSeek is a paid reserve for particularly complex tasks and requires explicit owner authorization for its scope, model, budget and stop conditions.
- **One review cycle consists of review, executor corrections, and repeat review.** Allow up to three cycles. If substantial issues remain after the third cycle, return them to the architect for direction. The limit never means automatic acceptance.
- **The architect records the review outcome before publication.** Record the verdict, reviewed SHA and local report reference in the TASK in a separate commit. Repeat review is waived only when `git diff <reviewed SHA>..HEAD` changes only that TASK file for this record. Show that diff to the owner. Any other change requires a new independent review.
- **The owner approves the exact final HEAD for publication through a PR.** Run the required local checks, complete independent review, obtain architect acceptance and owner approval of that HEAD, then push the task branch and open the PR. Merge with an ordinary merge commit only after `verify` and `ui-e2e` pass, then verify CI on the merge SHA in `main`. Direct pushes to `main` are prohibited. Separate agreement remains required for material deviations, data deletion, history rewriting, additional cost, or a change in repository visibility.

See [TASK-002](tasks/TASK-002.md) for the documentation task and its review record.

## Open technical choices

TASK-007 pins the technical extraction model and SDK below. Real-model acceptance and the wider application AI workflow remain pending. Neither was part of TASK-001. See [project status](project-status.md).

## Initial draft persistence (TASK-004)

- **Use explicit JDBC in the existing Spring service.** One small repository owns SQL and maps immutable response DTOs; no additional service or persistence framework.
- **Claim UUID keys in the creation transaction.** PostgreSQL uniqueness, a deferred FK, INSERT ON CONFLICT, a transaction-local 10 ms lock timeout and READ COMMITTED distinguish active work from completed replay. Rollback removes both records; no committed PROCESSING state or recovery worker.
- **Use the immutable saved draft as the completed operation result.** It retains ID and UTC time; Location and 201 are fixed by contract. Compare all seven normalized fields, with money at scale 2, without hashes or JVM coordination.
- **Validate OpenAPI 3.1 fully in isolated tooling.** Pin openapi-spec-validator 0.7.2 and check actual response schemas with jsonschema 4.23.0. Separate HTTP behavioral tests cover normalization, duplicate keys, idempotency and atomicity.

## Draft versioning contract (TASK-005)

- **Keep the application ID stable and version only immutable snapshots of the seven input fields.** Create version 1; each normalized content change creates the next consecutive version; a normalized no-op does not. `createdAt` stays the application's creation time.
- **Permit editing only in DRAFT / IDLE for now.** PUT fully replaces all seven fields, uses `expectedDataVersion`, and preserves TASK-004 normalization and validation rules.
- **Replay completed PUT results before checking the expected version.** A matching retry returns its originally saved response after later edits. Same-key changed normalized content (including expected version) conflicts; a new stale operation conflicts without reserving the key. No-op requests still check the expected version.
- **Scope edit idempotency to one application and one PUT operation.** POST keys and keys for another application remain independent. Current draft, appended snapshot and completed operation result are atomic and durable; concurrency waits are bounded. SQL locking details are deferred to implementation.
- **Backfill existing TASK-004 drafts as version 1 without changing POST replay.** The original creation result remains its immutable version-1 response. Existing migrations are not edited; migration SQL belongs to the implementation task.
- **TASK-005 specifies PUT `/api/applications/{id}` and GET `/api/applications/{id}/versions/{dataVersion}`.** Implementation follows in TASK-006 below. There is no version list or AI/report history endpoint in this contract.

See [versioning contract](api/application-versioning.md) and [TASK-005](tasks/TASK-005.md).

## Draft versioning implementation (TASK-006)

- **Separate current rows from append-only response snapshots.** V3 backfills the
  exact V2 representation. A database trigger rejects historical UPDATE/DELETE;
  deferred FKs require current and saved operation results to reference snapshots.
  This supersedes TASK-004's use of the then-immutable current draft as POST result.
- **Retain creation-key coordination and scope edit keys per application.** POST
  always references version 1; PUT stores expected version and result version,
  including no-op results. Snapshot fields plus expected version identify its
  normalized request, so no request hashes or duplicate response JSON are needed.
- **Serialize new edits with PostgreSQL row locks.** Reserve a scoped key before
  locking current data; replay recognition precedes state/version checks. Unique
  key waits are limited to 10ms, row lock waits to 3s. Both roll back on timeout
  and return OPERATION_IN_PROGRESS. No JVM coordination or committed PROCESSING.
- **Keep positive int32 versions bounded.** A content change at the maximum version
  returns DATA_VERSION_CONFLICT; a no-op does not need a successor.

## Initial OpenAI adapter (TASK-007)

- **Use official openai-java 4.101.0 after explicit architect-approved substitution.**
  Requested 4.104.0 returned Maven Central 404 for POM/JAR; dependency:get also
  failed. Metadata listed 4.101.0 as latest/release. The user conveyed architect
  approval for 4.101.0 on 2026-11-13. No existing dependency version was changed.
- **Pin gpt-5.4-mini-2026-03-17 with Responses and strict Structured Outputs.**
  Reasoning none, max_output_tokens 512, store false, no tools or history.
  A versioned instruction/schema extracts only explicit monthly RUB revenue.
- **Keep provider mechanics behind a small internal interface.** No SDK types
  enter application code outside the adapter; no bean, endpoint, migration,
  application linkage or state transition is introduced.
- **Validate evidence mechanically without claiming semantic proof.** Exact
  BigDecimal kopecks, required/known fields, paired nulls and verbatim source
  quotation are enforced. Unknown remains distinct from zero and technical errors.
- **Account for every retry explicitly.** SDK retries are zero; one outer retry
  permits at most two sends. Native redirects/reconnects/HTTP follow-ups are
  disabled or blocked. Per-call timeouts are clamped to a shared 25s budget;
  native cancellation and owned-transport cleanup stop actual HTTP calls.
- **Gate the real smoke independently of normal execution.** One fixed fictional
  sample requires opt-in and a process key. CI uses only local HTTP stubs and
  fictional credentials. Standard production URL is fixed. The user reported a
  successful real smoke on 2026-11-13; independent review remains pending;
  $0.011 is a conservative two-send estimate against the $0.05 target, not a
  general application budget guard. Do not merge/publish before independent
  review and architect acceptance.

See [AI integration](ai/integration.md) and [TASK-007](tasks/TASK-007.md).

## First application-linked AI operation (TASK-008)

- **Persist a narrow extraction operation per immutable draft version.** Its
  purpose is `MONTHLY_REVENUE_EXTRACTION`; it has its own UUID and saves the
  snapshot version, mode, status, exact result/evidence or safe error, model and
  instruction/schema versions, timing, sends and available token counts. It is
  technical extraction only; it changes neither draft data/version nor credit
  verdict and does not mark an application manager-ready.
- **Make extraction explicit and replayable.** The client supplies only the
  requested dataVersion and a required UUID idempotency key; source text comes
  from the saved snapshot, mode from server configuration. A completed retry is
  recognized before current version/state checks and never calls the provider.
  One RUNNING operation per application blocks DRAFT edits. Provider work is
  outside short persistence transactions.
- **Recover an expired matching retry on POST itself.** Compare request content
  first; a different body conflicts. For a same-body RUNNING key, database-time
  expiry is checked before 202. Expired work becomes FAILED/
  `PROCESSING_INTERRUPTED` and returns 201 without another provider call or a
  GET. Completed replay precedes current-state and budget checks.
- **Bound and recover active work.** RUNNING transitions once to SUCCEEDED or
  FAILED. Database time defines a 60-second active lifetime; reads, same-key
  POST retries, and new launches/edits finalize expired work as
  `PROCESSING_INTERRUPTED`. One atomic currentness check protects operation
  result, application state and reservation settlement; a late completion after
  expiry or finalization changes none of them or a later operation.
- **Require an honest demo mode and durable local cost cap.** DEMO is default;
  unsupported prepared input fails explicitly, REAL has no demo fallback. An
  insufficient budget returns 409 `AI_BUDGET_EXCEEDED` before writes or network
  I/O; no operation/key/reservation/application-state change occurs, and the
  key is reusable after manual budget changes. A completed replay bypasses the
  current budget check. A persistent PostgreSQL $5 REAL budget reserves a
  conservative maximum atomically before network I/O and serializes different
  applications. One reservation covers the logical call, maximum two sends.
  TASK-007 usage is only from the last received response; if any possible send
  is unaccounted, retain the entire reservation as UNKNOWN. Demo incurs no
  reservation. Full text up to 10000 UTF-16 units must be preserved, and the
  per-send reserve recalculated before rollout.
- **Constrain RUNNING to the live draft response schema.** Only current-draft
  GET permits IDLE or RUNNING. Creation and replacement saved/replayed results,
  and historical-version GET, require IDLE; operations never rewrite those
  stored responses or immutable snapshots.

See [TASK-008](tasks/TASK-008.md) and [OpenAPI](api/openapi.yaml). The API
implementation awaits independent review.

# TASK-009 operational choices

- Keep extraction narrow: V4 stores one operation per UUID key and an immutable
  snapshot reference. PostgreSQL's partial unique index permits at most one
  RUNNING extraction per application. There is no generic job framework.
- Commit reservation before provider I/O. Short transactions take the
  application row, then the singleton budget row, then conditionally update the
  operation. A three-second transaction-local lock timeout bounds waiting.
- Reserve $0.604608 for REAL from the pinned model's full 400,000-token context
  ceiling and two 512-output-token sends at standard $0.75/$4.50 rates. This
  deliberately overestimates ordinary 10,000-unit descriptions. Retain all
  possible-send uncertainty as UNKNOWN; settle only complete single-send usage
  or a proven zero-send failure. Never rewrite historical limit or pricing.
# TASK-019 interface choices

- Keep one Spring origin and buildless vanilla JavaScript; no CORS/SPA/npm server.
- Vendor lossless-json 4.3.3 (MIT) to preserve JSON number values in all nested facts.
- Read the actual server AI mode through a minimal mode-only endpoint; unknown mode
  blocks AI actions and the client cannot select DEMO/REAL.
- Persist a concrete immutable request before sending. Recovery is an explicit
  same-key/body replay, with bounded read-only polling and no background writes.
- Keep confirmation and analysis separate, proposals and confirmations distinguishable,
  and historical materials readable with manager actions restricted by the server.
- Isolate Selenium Docker E2E execution in Maven profile ui-e2e and its own CI job.
  Ordinary verify retains backend/HTTP/OpenAPI checks. Both runs are required.
- Use one exact named DEMO fixture instead of adding interpretation/scoring rules.

## TASK-023 guided DEMO

- **`sufficient` ends the clarification, it does not certify the data.** An early end
  with `UNKNOWN` is allowed; `CONFLICT` may not end it early; the five-round limit and
  the analysis rules (UNKNOWN never allows RECOMMEND_FOR_REVIEW) are unchanged. The REAL
  dialogue instruction became v2; v1 stays as history. New REAL operations record
  instruction version `v2`; DEMO operations keep `v1`. The transition-to-summary
  algorithm did not change; only the version recorded in the operation row did.
  No DTO, API or migration changed.
- Add an isolated exact workshop branch to the DEMO dialogue and two exact analysis
  records; the matcher, the bakery rules and the eight earlier records are unchanged.
- (History: the "instruction v2 for new REAL operations" statement above was superseded
  for new operations by TASK-026 FIX-2 below; it is kept unchanged as the TASK-023 record.)
- Examples only fill the single existing draft slot, differing user input needs an
  explicit choice, and the payment helper fills fields without sending anything.

## TASK-024 — per-send provider usage accounting

- **Decision.** A forward-only table `ai_provider_sends(operation_id, send_no 1..2, outcome STARTED|RESPONDED, timing, input/output tokens)` records each possible send. The row is committed in its own auto-commit statement before the provider call, so a crash cannot erase it. The adapter binds to it through a thread-bound recorder (`ProviderSends`); the three services (monthly/business-facts, fact clarification, credit analysis) bind the recorder only in REAL mode and settle through one shared rule (`ProviderSendLedger.settle`).
- **Rule.** Settle only if every send is RESPONDED with nonnegative counts within 400000 input / 32768 output and the adapter's send count equals the ledger count; cost = sum of sends at the operation's pinned rates, rounded up to six places, never above the reserve. Everything else (no usage, partial usage, out-of-bound counts, network failure/timeout, crash, expiry, count mismatch) keeps the full pinned reserve `UNKNOWN`. Zero settles only when the adapter proves failure before any possible send and the ledger is empty. A begin-record failure means nothing is sent.
- **Safety.** No application or budget lock is taken by ledger writes (application-lock then budget-lock order and short transactions are unchanged). SQL admits a record only while the operation is RUNNING, REAL and unexpired; a trigger rejects any insert/update after it ends and any delete or rewrite of a responded send, so a late callback cannot change a terminal or newer operation. Only ids, status, timing and counts are stored: no request/response text, credentials or raw errors.
- **Compatibility.** Existing prices, reservations, rows and API shapes are untouched; historical operations simply have no ledger rows and are not reinterpreted. The previous "two sends stay UNKNOWN" and "last response only" statements in TASK-009/TASK-013/TASK-023 documents are historical. A request-size rejection inside the transport after the send record (TASK-013-FIX-1) stays STARTED, hence UNKNOWN, as before.
- **Not done.** No provider reconciliation, background billing service or job framework; invoices are not reconciled. Verification used only deterministic local stubs; no paid or real provider call was made.

## TASK-026 FIX-3 — safe dialogue validation diagnostics

- **Decision.** A small closed enum of validation reasons rides internally on `ExtractionException` and drives one fixed server log event (operation UUID + reason) for new dialogue INVALID_RESPONSE. No raw text, exception or stack trace is logged; no public/persisted/billing change; validator rules unchanged.
- **Why.** The failed S12 operation collapsed all causes into one safe error and its reason cannot be recovered. This only helps FUTURE failures; the S12 cause stays unknown.
- **Limits.** Uninstrumented paths report UNCLASSIFIED; this does not recover historical raw responses. Current verification/review/deployment status is in [TASK-026 FIX-3](tasks/TASK-026-FIX-3.md).

## TASK-026 FIX-2 — fact-dialogue instruction v3

- **Decision.** New REAL fact-dialogue operations use `fact-dialogue-instruction-v3.txt` (v2 text plus appended guidance) and record instructionVersion `v3`, schema `v1`. v1/v2 files, DEMO (`v1`), historical rows, analysis (instruction v1/schema v2), model, settings, rates, reservations and the five-round limit are unchanged. No Java heuristics rewrite NONE/UNKNOWN or repair proposals.
- **Why.** The pilot showed UNKNOWN revenue not asked about (S02), a repeated question and a later UNKNOWN→NONE change after unavailable-data answers (S12; cause uncertain, not proven to be injection), and an irrelevant citation. Prompt wording is a hypothesis to test, not a guarantee.
- **S04.** Instruction v3 permits ending without a question when the source already declares the payment unknown. The corpus-v1 expectation differs; see the [S04 addendum](evaluation/S04-addendum-FIX-2.md). The evaluator, corpus-v1, history and grades are not changed, and no waiver mechanism was added.
- **Not verified.** Remote semantic effectiveness; no real pilot rerun. Offline tests check the serialized request, metadata and a hand-written fixture only.

## TASK-031 — fact-dialogue instruction v4

- **Decision.** New REAL fact-dialogue operations use `fact-dialogue-instruction-v4.txt` (the v3 text plus a paragraph mapping an undetermined repayment source to `UNKNOWN` and an explicit statement that no source exists to `NONE`) and record instructionVersion `v4`, schema `v1`. v1-v3 files, DEMO (`v1`), historical rows, planning, contracts, migrations, model and reservations are unchanged. The new examples avoid the S12-A3 wording; the canonical S12-A3 answer stays in the evaluation case.
- **Why.** TASK-030 saved `NONE` for S12-A3 where `UNKNOWN` was expected ([technical debt](technical-debt.md)).
- **Verified offline.** Loopback stub: the production adapter sends exactly the v4 bytes and records `v4`; scripted `UNKNOWN` and `NONE` stay distinct in the saved operation and public summary. This proves delivery and state handling only.
- **Not verified.** Live model effectiveness; no paid request was authorized. The TASK-030-S12 defect stays open until a separately approved paid run.

## TASK-036 — V12 provider response without question and readiness

- **Decision.** On a database with topic storage (V12 or later) new REAL fact-dialogue operations use `fact-dialogue-instruction-v5.txt` and `fact-dialogue-schema-v2.json` and record instructionVersion `v5`, schemaVersion `v2`. A successful provider result contains only `facts` with evidence; `question` and `sufficient` are removed from the schema, the instruction and the validator, and a response carrying them is a shape rejection. The capacity response is unchanged. Before V12 the original v4/v1 contract, validator rules and dialogue-rule diagnostics are used and recorded as before. DEMO (`v1`/`v1`), historical operations (never rewritten), the public REST contract, replay, accounting, model and limits are unchanged.
- **Why.** Since TASK-027 Java already chooses every question and the move to the summary; the model's own question and readiness proposals were discarded, yet they could still fail a response (the four dialogue-rule rejections) and invite repeated or premature questions. The server picks the contract from the same topic-column boundary that enables planning, so the choice is not a new public setting.
- **Verified offline.** Loopback stub with the production adapter: the request selects schema `fact_dialogue_v2` and the v5 bytes on V12 and the old v4/v1 request before V12; legacy extra fields, malformed facts and invalid evidence are rejected safely; the upgrade test runs one database through V11 (v4/v1, provider question) and V12 (v5/v2) with the saved operation and its exact replay unchanged. This proves delivery, validation and state handling only.
- **Not verified.** Whether the live model follows instruction v5 and returns schema-valid facts is untested: no paid request was authorized. `S12-DIALOGUE-RULE` stays open pending evidence about its original cause.

## TASK-038 — Instruction v6 and evaluation-only capture of rejected dialogue output

- **Decision.** V12 REAL operations use `fact-dialogue-instruction-v6.txt` with schema `v2` and record `v6`/`v2`. A conflict is resolved only when an accepted answer explicitly names the correct value for the same fact and period and disavows the other claim; the verbatim answer becomes the only (USER_ANSWER) evidence. An answer that is ambiguous, adds an unrelated value, concerns another period, or says the person cannot choose keeps `CONFLICT` with the original verbatim citations. Citations must be exact contiguous substrings; the validator's strict membership check is unchanged. Pre-V12 v4/v1, Java topic selection and the public contract are unchanged.
- **Capture.** Off by default. Enable it only for an isolated REAL evaluation
  with fictional data using `loan.ai.evaluation-output.enabled=true` and
  `loan.ai.evaluation-output.directory=<absolute existing directory outside Git>`.
  Enabling capture outside REAL mode causes startup to fail.
  Use an access-restricted host directory or a dedicated evaluation mount
  outside Git. The operator must restrict access. The application checks the
  resolved location and writability and refuses a destination inside a Git
  checkout, including paths through links or junctions. It checks the resolved
  location again before each write.

  Capture applies to dialogue output text rejected by the validator as
  `INVALID_RESPONSE`, including `CAPACITY` and `TEXT_BOUNDS`, when the encoded
  artifact fits the per-file cap. The common filename stem is
  `<attemptId>-round<N>-<REASON>-<uuid>`. Well-formed text uses UTF-8 with
  suffix `.txt`. Text with an unpaired surrogate uses raw UTF-16LE code
  units without a BOM and suffix `.utf16le.bin`. The same limit of 2 MiB
  (2,097,152 written bytes) applies to either format.

  The application writes and closes a temporary `.capture-*.tmp` in the
  validated directory, then atomically renames it to the final name. On
  write or rename failure it attempts to remove the temporary file and
  logs only the attempt, round and reason. The original rejection, send
  count and accounting are preserved. Successful responses, provider errors
  and output rejected before text reaches the validator are outside capture.
- **Verified offline.** Loopback stub with frozen fictional S03/S07 inputs (`DialogueConflictAndCaptureTest`, adapter and S12 regression tests); no paid call. These checks cover application behaviour with supplied responses, not live model behaviour.
- **Not verified.** Whether the live model follows v6 is checked only in the separately approved TASK-037 continuation.
