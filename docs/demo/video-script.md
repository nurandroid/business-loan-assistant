# Video recording script (owner records; target 4–5 minutes)

Preparation: clean DEMO from the README (`bla-demo` project with `-f compose.yaml -p bla-demo`,
`LOAN_AI_MODE=DEMO` forced, port 8094; fictional data only). The video script itself has no
compose commands.
Browser window 1360 px wide. All on-screen text is Russian. Say "preliminary opinion" every time a
verdict appears. DEMO uses prepared answers, not a model.

| # | Action | Say (cue) |
| --- | --- | --- |
| 1 | Open the start page. Point at the **DEMO** badge and the "не решение банка" line. | "This is a fictional educational loan assistant. The badge shows DEMO: prepared answers, no model, no key." |
| 2 | **Быстрый пример: пекарня** fills the form; click **Продолжить с помощником**. | "The example only fills the form. The assistant asks about the repayment source." |
| 3 | **Подставить учебный ответ**, **Отправить ответ**, then **Проверить сведения**. Open «Источники и исходные слова» on one card. | "Each fact comes with a quotation. In REAL mode Java checks the quotation exists in the source text or answer. It cannot prove the fact is right, so a person confirms." |
| 4 | **Подтвердить сведения**, then separately **Получить предварительный результат**. Show verdict, factors and the schedule (55 008,00 RUB payment). | "Preliminary opinion: recommended for review. The schedule is calculated and saved by Java, not by AI." |
| 5 | Switch to **Менеджер**, open the application, **Взять в работу**, type `Сведения и график рассмотрены. Учебное рассмотрение завершено.`, **Завершить рассмотрение**. | "The manager takes the case and closes it with a comment. This is a demo review, not an approval." |
| 6 | Switch to **Предприниматель**, **Обновить статус рассмотрения**; show «Комментарий при завершении рассмотрения». | "The entrepreneur sees the closing comment." |
| 7 | **Новая заявка** → **Полный пример: мастерская** → **Продолжить с помощником** → **Не знаю** → **Отправить ответ** → **Проверить сведения** → **Подтвердить сведения** → **Получить предварительный результат**. | "The payment on an existing loan is unknown. Unknown is not zero, so the verdict is insufficient information." |
| 8 | **Новая заявка** → **Быстрый пример: пекарня**; replace *Цель кредита* with `Личный отпуск`; run the same steps through the result. | "A personal purpose is a stop factor: not recommended. Still only a preliminary opinion." |
| 9 | Switch to **Менеджер**, click **← К списку** if a detail is open, and show the list at 1360 px with the three verdicts. | "With the default filters, the list shows the saved analyses of the current application data and active confirmations, in any review state. The AI verdict and the review state are independent." |
| 10 | Closing: show README sections "DEMO versus REAL" and the evaluation link. | "Real-model runs are documented separately, including observed mismatches. Nothing here shows the model is always right." |

Do not: show `.env`, use REAL mode, or claim a verdict is a bank decision.
