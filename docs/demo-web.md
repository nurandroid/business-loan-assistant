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
3. Enter exactly `Источник: бизнес.` and click **Отправить ответ**.
   The client saves the original answer, then processes it separately. If the
   second step fails, the answer remains saved and continuation is explicit.
   Click **Проверить сведения** to review the summary.
4. Make the following deliberate manual corrections in the ordinary fact form:

   | Fact | State | Value | Period |
   | --- | --- | --- | --- |
   | Monthly revenue | Известно | 1500000 | в месяц |
   | Operating expenses | Известно | 1000000 | в месяц |
   | Obligation payments | Явно отсутствует | disabled | disabled |
   | Repayment source | Известно | Доход бизнеса | not applicable |

   Use **Исправить** on each relevant card. Leave evidence checkboxes as supplied.
   The server retains supporting references
   and records USER_EDIT itself; rejected proposal evidence remains in history.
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
named `task019-dialogue-edited` case appended to `credit-analysis-demo-v1.json`.
The selector matches exact application fields, reviewed canonical facts and terms;
other combinations can produce technical DEMO_UNSUPPORTED_INPUT. It is not a score
or a general-purpose interpretation of new text. REAL has no DEMO fallback.

Refresh keeps the selected attempt/report in the URL hash. Existing applications
can be opened through local history or **Открыть по ID**. Network failures leave a
**Повторить сохранённый запрос** action above the screen: it reuses the exact saved
request and key. It never automatically processes another round or starts another AI call.
