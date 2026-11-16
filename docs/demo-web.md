# Reproducible web DEMO

## TASK-021 flow and capability boundary

The TASK-019 production fixture is unchanged. The entrepreneur journey now
combines mechanical save/start steps, keeps durable drafts, and includes a
correction editor with read-only DEMO preview. Unsupported values may be confirmed,
but there is no prepared analysis for them; REAL never falls back to DEMO.
Replaced analyses remain history based on server eligibility. The full new
teaching scenario belongs to TASK-023. See [the correction contract](api/fact-corrections.md).


Start with `docker compose up --build -d` in DEMO (the default), then open
http://localhost:8080. No API key is needed. This is a fictional preliminary review,
not a bank decision. Use the default product `working-capital-demo-v1`, 18% annual.

1. Choose **Предприниматель → Подставить учебный пример**. This only fills the form:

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
