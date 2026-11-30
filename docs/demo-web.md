# Reproducible web DEMO

## TASK-021 flow and capability boundary

The TASK-019 production fixture is unchanged. The entrepreneur journey now
combines mechanical save/start steps, keeps durable drafts, and includes a
correction editor with read-only DEMO preview. Unsupported values may be confirmed,
but there is no prepared analysis for them; REAL never falls back to DEMO.
Replaced analyses remain history based on server eligibility. The full new
teaching scenario was added by TASK-023 (see "Guided workshop scenario" below).
See [the correction contract](api/fact-corrections.md).


Start a separate DEMO project, for example
`$env:LOAN_AI_MODE='DEMO'; $env:APP_PORT='8094'; docker compose -f compose.yaml -p bla-demo up --build -d`
(from the repository root; always pass `-f` and `-p`; see the README), then open http://localhost:8094. No API key is needed. This is a fictional preliminary review,
not a bank decision. Use the default product `working-capital-demo-v1`, 18% annual.

The start form offers two DEMO examples: **Быстрый пример: пекарня** (this section) and
**Полный пример: мастерская** (see the workshop section). Choose
**Предприниматель → Быстрый пример: пекарня**. This only fills the form:

   | Field | Exact value |
   | --- | --- |
   | Business name | Учебная пекарня |
   | Industry | Производство продуктов |
   | Age, months | 18 |
   | Amount, RUB | 600000.00 |
   | Term, months | 12 |
   | Purpose | Пополнение запасов |
   | Description | Выручка 900000 рублей в месяц. Расходы 600000 рублей в месяц. Платежи 50000 рублей в месяц. |

2. Click **Продолжить с помощником**. The client saves the application, creates
   its conversation and requests the first question sequentially. Every mutation
   has its own immutable command snapshot. The question asks about repayment.
3. Click **Подставить учебный ответ**, then **Отправить ответ**. The application
   explains the prepared scenario beside the current question. Filling never sends.
   **Не знаю** also only fills; its limitation in this particular DEMO is explained.
   If an unsupported answer was already saved, **Начать уточнение заново** starts
   a new conversation only after an explicit click, preserving the original history.
   The workshop example behaves the same way for any reply other than «Не знаю»:
   the limit is explained, the restart button is visible, and the new conversation
   offers the standard **Не знаю** answer.
4. Click **Проверить сведения**. The four suggested facts are 900000 RUB/MONTH,
   600000 RUB/MONTH, KNOWN 50000 RUB/MONTH and repayment source `бизнес`.
   Review them and confirm without mandatory edits. Sources remain available at
   each card. Corrections are optional and may leave the prepared DEMO boundary.
5. Click **Подтвердить сведения**. Inspect the immutable confirmation, separate from
   the original AI proposal. No analysis is started by confirmation.
6. Click **Получить предварительный результат**. The saved result is SUCCEEDED /
   RECOMMEND_FOR_REVIEW. Regular payment: 55008.00 RUB; last: 55007.96;
   interest: 60095.96; total: 660095.96. All 12 rows come from the saved server plan.
7. Switch to **Менеджер**, open **Учебная пекарня**, click **Взять в работу**,
   enter `Сведения и график рассмотрены. Учебное рассмотрение завершено.`, then
   **Закрыть рассмотрение**. History shows TAKE followed by CLOSE.
   Reopen this analysis as entrepreneur and refresh the review to see its
   **Комментарий при завершении рассмотрения**.

From a current result choose **Исправить финансовые сведения**. These four cards
belong to that exact base confirmation; they create no new conversation. In DEMO,
**Проверить исправления** previews current intent. Changing input invalidates the
preview. **Подтвердить исправления** saves a successor without launching analysis.
The server decides no-op, stale context and eligibility. Drafts survive closing
the tab in the same browser/origin; refresh never submits a POST automatically.

The dialog uses the existing INCOMPLETE/ANSWER prepared fixtures. Analysis uses the
owner-approved `task021-bakery-reviewed` case appended to `credit-analysis-demo-v1.json`. The seven older records, including `task019-dialogue-edited`, remain unchanged. That historical case still supports the deliberate 1500000 / 1000000 / NONE / «Доход бизнеса» edits; they are no longer required for the default route.
The selector matches exact application fields, reviewed canonical facts and terms;
other combinations can produce technical DEMO_UNSUPPORTED_INPUT. It is not a score
or a general-purpose interpretation of new text. REAL has no DEMO fallback.

Refresh keeps the selected attempt/report in the URL hash. Existing applications
can be opened through local history or **Открыть по ID**. Network failures leave a
**Повторить сохранённый запрос** action above the screen: it reuses the exact saved
request and key. It never automatically processes another round or starts another AI call.

## TASK-022 manager interface

The manager list defaults to current application data and active confirmations,
across all review states. Filters remain independent and survive detail return.
The detail opens the stored AI report, confirmed facts and saved loan calculation;
review actions appear in a separate column. Sources, conversation, history and
technical IDs remain available through disclosures. CLOSE requires a comment
visible to the entrepreneur and cannot be edited after completion.
Manager drafts persist in browser localStorage for the specific review/context.
Storage failures are reported; uncertain commands require explicit exact replay.

## Guided workshop scenario (TASK-023)

The workshop example shows an unknown payment, a first incomplete result, a correction
and a second, separate result. Everything below is a DEMO with prepared answers: no
real model is called, no API key is needed, and every result is a fictional preliminary
opinion, not a bank decision or an approval. The bakery path above is unchanged.

Prepared application (filled by **Полный пример: мастерская**; filling creates nothing):

| Field | Exact value |
| --- | --- |
| Business name | Учебная мастерская |
| Industry | Ремонт бытовой техники |
| Age, months | 18 |
| Amount, RUB | 600000 |
| Term, months | 12 |
| Purpose | Закупка запчастей и расходных материалов |
| Description | Мастерская ремонтирует бытовую технику. Ежемесячная выручка 900000 RUB, операционные расходы 600000 RUB в месяц. Есть действующий кредит. Источник погашения нового кредита — выручка мастерской. |

If the form already holds different text of your own, the example is not applied
silently: you choose **Заменить примером** or **Оставить мой ввод**. An untouched example
can be replaced by the other example without a question. Existing drafts of other
applications are not touched. Use **Новая заявка** on any application screen to return to
the form; history and drafts stay.

| Step | Action | Expected screen | If it stops |
| --- | --- | --- | --- |
| 1 | **Полный пример: мастерская**, then **Продолжить с помощником** | The assistant asks for the monthly payment on the existing loan. A hint beside the question explains the prepared answer. | A lost response shows **Повторить сохранённый запрос** at the top. It replays the same key and body; nothing is created twice. Refresh sends nothing. |
| 2 | **Не знаю**, then separately **Отправить ответ** | The button only fills the field with `Не знаю.`. The saved original answer is exactly what was sent. The clarification ends after this one answer. | If processing fails, the answer stays saved and **Продолжить обработку** is a separate action. |
| 3 | **Проверить сведения** | Revenue 900000 RUB/MONTH, expenses 600000 RUB/MONTH, repayment source from the description, and payments **Неизвестно / Значение не указано**. Unknown is not zero. | Edits are optional. |
| 4 | **Подтвердить сведения**, then separately **Получить предварительный результат** | Saved result **Недостаточно информации**; it names the missing payment and refers to that fact. Confirmation alone starts no analysis. | A failed analysis is shown as a technical error with **Повторить предварительный анализ**; a running one with a read-only status button. |
| 5 | **Указать размер платежа** (from the result) | The correction screen for exactly this confirmation, with the payment card open. | **Отказаться от исправлений** keeps everything as it was. |
| 6 | **Подставить 50000 RUB в месяц**, **Проверить исправления**, **Подтвердить исправления** | The helper only fills the card (state known, 50000, per month). Preview writes nothing. Confirming saves a new confirmation linked to the old one; no analysis starts. A value you typed in the card is replaced only after **Заменить на 50000**. | If the value is not the prepared one (for example 30000) the screen says there is no prepared educational analysis. The correction is saved, no report is shown, and **Исправить размер платежа** leads to the next correction. |
| 7 | **Получить предварительный результат** | A new separate result **Рекомендуется к рассмотрению** that mentions the 50000 RUB monthly payment; the schedule is the server's saved calculation. The first result and its history remain. | Same recovery as step 4. |
| 8 | Switch to **Менеджер** | The manager returns to the last manager screen. Use **← К списку** and open the new material. The first material, if still open, is shown as **Прежние материалы** without actions (the server blocks new actions right after the replacing confirmation, even before the new analysis exists). The manager could also have reviewed the first result before the correction; a CLOSED review stays CLOSED. | The manager's text is a local draft until the action is sent; a lost response is replayed with **Повторить сохранённый запрос**. |
| 9 | Write a conclusion, for example `Платёж 50000 RUB в месяц учтён, материалы рассмотрены.`, and click **Завершить рассмотрение** | The text is never filled in automatically. History shows it. | A conflicting state keeps your text for copying. |
| 10 | Switch back to **Предприниматель**, **Обновить статус рассмотрения** | The same application is restored; **Комментарий при завершении рассмотрения** shows exactly the comment of this review. | The first result keeps its own status and comments. |

What the DEMO does and does not do:

- The dialogue accepts only this exact description, one question and the answer `Не знаю.`
  (the dot-less `Не знаю` is accepted for this scenario only; other replies are
  technical errors that the bakery rules do not change). The analysis uses two exact
  records of `credit-analysis-demo-v1.json`: payment UNKNOWN and payment KNOWN
  50000 RUB/MONTH. Other values, zero, `NONE` or other products are unsupported
  (`DEMO_UNSUPPORTED_INPUT`, rejected before any reservation). It is not a score and not
  an interpretation of new text; REAL never falls back to DEMO.
- Two applications of the workshop run independently of each other and of the bakery.

## Three-verdict demonstration (TASK-043)

All three verdicts are reachable in the UI from a clean DEMO. See the
[video script](demo/video-script.md) and [screenshots](demo/screenshots/).

| Verdict | Route |
| --- | --- |
| `RECOMMEND_FOR_REVIEW` | Bakery example (above), with manager TAKE and CLOSE. |
| `INSUFFICIENT_INFORMATION` | Workshop example, steps 1–4 above. |
| `NOT_RECOMMENDED` | Bakery example with *Цель кредита* changed to `Личный отпуск`; the dialogue and facts are the bakery ones. |

The existing prepared `NOT_RECOMMENDED` records (`personal`, `disproportionate`) require
application text that the DEMO dialogue never accepts, so they cannot be reached from the
UI. TASK-043 added one record, `task043-bakery-personal-purpose` (stop factor
`PERSONAL_CONSUMER_PURPOSE`), keyed on the bakery application with that purpose. Other
purposes of the bakery remain `DEMO_UNSUPPORTED_INPUT`. These are prepared fixtures, not
REAL observations.

### Ending the clarification and the saved `sufficient` flag

On a database at V12 or later the server decides when the clarification ends: after every
eligible topic (a fact still `UNKNOWN` or `CONFLICT`) has been asked once, or at the five-answer
limit, the attempt becomes `SUMMARY_READY` and its facts go to the person for review. This does
not mean that the financial data suffice for a positive analysis. The summary may keep `UNKNOWN`
facts and, once the eligible topics are exhausted, even an unresolved `CONFLICT`; in that case the
saved operation result carries `sufficient=false` while the attempt is `SUMMARY_READY`. The attempt
state, not the saved flag, shows readiness for the summary. The analysis rules are unchanged: an
`UNKNOWN` required fact never allows `RECOMMEND_FOR_REVIEW`.

The provider readiness rule applies to pre-V12 databases only. There the provider response also
carries `sufficient` ("ready to end the clarification and hand the collected facts to the person
for review", changed in TASK-023): it may be true with `UNKNOWN` facts but never with an
unresolved `CONFLICT`. On V12 the provider returns facts only and has no such flag.

REAL instruction versions: on V12 or later new REAL operations use
`fact-dialogue-instruction-v7.txt` with provider schema `v2` (TASK-036, TASK-038, TASK-039); before V12 they keep
`v4`/`v1`. DEMO operations keep `v1`. Historical rows keep their recorded versions. The version
history is kept in [integration](ai/integration.md).
