# Product Requirements

## TASK-018 implemented manager slice

Read each successful analysis with its immutable version, complete dialogue,
confirmation, report and saved schedule. NEW/IN_PROGRESS/CLOSED reviewStatus is
independent of lifecycle/AI/verdict and other reports. TAKE/CLOSE retain immutable
history and exact replay. CLOSE requires a comment and is not credit approval or
refusal. Historical reads/replay are allowed; new historical actions are forbidden.
MANAGER_DEMO is server-selected demo identity without registration/authentication.
See [manager contract](api/manager-review.md).

## Purpose and scope

Business Loan Assistant is an educational AI assistant for the initial processing of fictional business-loan applications. It demonstrates a Java backend, a real LLM integration, and workflow automation. It runs locally with fictional data as one Spring Boot project, REST API, PostgreSQL, a simple web interface, Docker Compose, and GitHub Actions. A public website or hosted deployment is not required. A short video, screenshots, and this README should demonstrate the project.

The real OpenAI integration is mandatory and must return data conforming to JSON Schema. A clearly labeled prepared-response mode is an additional demonstration option, not a substitute for the real integration. OCR, document handling, CRM, messaging integrations, external business checks, RAG, vector databases, and multiple in-application AI agents are out of scope.

## Product and roles

The fictional product is a working-capital loan for sole proprietors and LLCs, in RUB only: 300,000–5,000,000 rubles for 6–36 months. TASK-017 SPEC-REVISION 2 adds nominal 18.00% annual demo interest, monthly annuity repayment without fees or grace, immutable product versions and a saved Java-calculated schedule. Financial calculation is separate from the AI verdict. See [credit analysis](api/credit-analysis.md).

- The entrepreneur enters, clarifies, edits, and confirms application information.
- The manager views completed applications, dialogue, and the report; can take an application into work or close it.
- A visibly demonstrative role switch replaces registration.

The application form contains business name, industry, business age in months, requested amount, term, and purpose. Free text captures the business description, revenue, expenses, obligations, and repayment source. Unknown is distinct from zero. Every financial amount has clear units and period; outstanding debt is distinct from its monthly payment.

## Application and analysis flow

1. Save the form and free-text description.
2. The LLM extracts facts with supporting text excerpts and identifies missing or conflicting information.
3. On V12, Java asks about unresolved topics in this order: monthly revenue, operating expenses, payments on existing obligations, and repayment source. It uses a fixed question template and asks each topic at most once per attempt. The model interprets the answers. Java presents the summary when no eligible unasked topic remains or the hard limit is reached. A fresh V12 attempt can ask at most four questions. The five-round hard boundary remains a compatibility requirement for existing history, and the pre-V12 path retains provider-directed questions and readiness. A round is one question and one answer. Technical retries do not count, and a sixth question is forbidden.
4. Present an editable summary and require explicit entrepreneur confirmation.
5. Analyze the confirmed version and provide an understandable result.
6. Let the manager review and process every completed application, regardless of AI verdict.

When clarification ends, the confirmed facts can be analyzed even if information remains incomplete. Reaching the round limit alone is never a negative verdict. Edits and new analyses preserve history. Each report references the immutable confirmed version it analyzed. After an application changes, a new attempt has its own topic history and the same hard limit. A manager action on the previous version is not automatically carried forward.

## AI and application responsibilities

The LLM extracts facts and evidence from the application and interprets clarification answers. During analysis it independently produces the substantive preliminary verdict and explanation. It must not invent facts or silently replace values entered by a person. User text cannot change the analysis instructions.

On V12, Java selects the clarification topic, uses the corresponding fixed question template, and determines when to present the summary. Java validates input, persists history, controls state transitions and limits, calls the model, validates its responses, and performs necessary exact calculations. Java must not implement automatic numeric formulas that directly produce a rejection verdict. A technical failure is not an AI negative verdict.

## Verdicts and interpretation

- `RECOMMEND_FOR_REVIEW`: consistent confirmed information supports consideration; ordinarily the business has operated at least six months, the purpose is clear, and the request is proportionate.
- `NOT_RECOMMENDED`: a material stop factor is confirmed.
- `INSUFFICIENT_INFORMATION`: evidence is insufficient for a reasoned recommendation.

Business age from three to under six months is a caution factor, not an automatic rejection. Under three months alone is also insufficient for a negative verdict; the report must name confirmed adverse circumstances. Extreme disproportionality and an explicitly personal consumer purpose are independent stop factors. One confirmed stop factor is sufficient even if other information is incomplete.

Examples guide consistent interpretation:

- An 18-month business with monthly revenue of 1.5 million, expenses of 1 million, and a 600,000 inventory request is a recommendation candidate if the remaining information is consistent.
- A two-month business with otherwise favorable indicators is not automatically negative.
- A four-month business is assessed in context.
- A 5-million request against 50,000 monthly revenue, with confirmed absence of other repayment sources, illustrates extreme disproportionality.
- If key indicators remain unknown when eligible clarification topics are exhausted and no stop factor is established, use `INSUFFICIENT_INFORMATION`.

An unknown repayment source does not mean that the absence of a source has been confirmed.

## Reports and manager actions

The report covers the business and request, positive and adverse factors, contradictions, information gaps, reasons for the verdict, and limitations. Numeric confidence is not required. Every completed application is available to a manager regardless of verdict. The application provides preliminary assistance only; final credit decisions are outside it.

Taking an application into work accepts an optional comment. Closing an application requires a comment. Lifecycle status, AI-processing status, AI verdict, and manager decision are distinct.

## Reliability, security, and cost

Validate model responses against schemas; use timeouts and bounded retries. Preserve saved data through failures, allow manual retry, and prevent duplicate actions and double-counting a round. Exactly-once API billing cannot be guaranteed when the network outcome is uncertain.

Keep the API key server-side, out of Git and logs. Add call, input-size, and spending limits. The target API budget is $5–10; sufficiency is not guaranteed. Ordinary CI must run without paid APIs.

PostgreSQL data survives ordinary application/Compose restarts when its named volume is retained. Add upgrade and backup instructions before project completion.

## Verification expectations

Automated checks should cover build, PostgreSQL, migrations, significant business logic, states, repeated actions, LLM failures, and the five-answer compatibility boundary. Manual AI scenarios should cover complete, incomplete, and contradictory applications, disproportionate requests, incomplete facts after exhausting eligible V12 topics, and prompt injection. Define acceptable outcomes in advance, document results, and repeat scenarios after model, instruction, or schema changes. Record application and version, call purpose, model, instruction and schema versions, duration, outcome, attempts, errors, and token counts when available.

See [architecture](architecture.md) for what exists today and [decisions](decisions.md) for rationale. These requirements describe the target product, not current implementation.
