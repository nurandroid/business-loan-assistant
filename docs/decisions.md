# Project Decisions

This document records the agreed decisions and why they were chosen. Product behavior is specified in [requirements](requirements.md); the implemented and planned system shape is in [architecture](architecture.md).

## Product and delivery

- **Local educational demo with fictional data.** The project demonstrates Java, real LLM integration, and workflow automation without requiring hosting, real customer data, or a public site.
- **One Spring Boot project with PostgreSQL, REST, a simple web UI, Compose, and GitHub Actions.** This keeps the demonstration operable locally while exercising a conventional Java service and persistent database.
- **Real OpenAI integration plus an explicitly identified prepared-response mode.** Real model behavior is a core learning objective; prepared responses support predictable demonstrations but must not be misrepresented as model output.
- **No OCR, document ingestion, CRM, messaging, external checks, RAG, vector store, or in-app multi-agent system.** These integrations add scope without being needed for the primary workflow.

## Analysis and human control

- **The LLM performs substantive interpretation; Java enforces mechanics.** The model extracts evidence, asks questions, assesses sufficiency, and forms the preliminary assessment. Java owns validation, persistence, states, caps, response checking, and exact calculations. This avoids encoding a hidden numeric rejection formula in application code.
- **Evidence, explicit unknowns, and user confirmation are required.** Facts retain supporting excerpts; unknown differs from zero; the entrepreneur can edit and confirm the summary. This prevents invented or silently substituted facts from becoming the basis of a report.
- **Five clarification rounds, then analyze.** A round is one question and one answer; technical retries do not count. The cap bounds interaction and cost while ensuring incompleteness alone cannot become an automatic rejection.
- **Use three semantic verdicts and keep them separate from technical and manager states.** `RECOMMEND_FOR_REVIEW`, `NOT_RECOMMENDED`, and `INSUFFICIENT_INFORMATION` distinguish evidence outcomes. Processing errors must not appear as a negative verdict, and every completed case remains visible to a manager.
- **Age and proportionality rules are contextual.** Three-to-under-six months warrants attention; under three months alone is not a rejection. Confirmed extreme disproportionality or an explicitly consumer purpose can independently stop a recommendation. Unknown repayment source is not confirmed absence.
- **Human manager action is explicit.** Taking work allows an optional comment; closing requires one. Final credit approval remains outside the demo.

## History, reliability, and operations

- **Reports bind to immutable confirmed versions.** Edits and analyses retain history; a changed application gets a fresh five-round attempt; manager actions do not silently transfer to a new version. This makes it clear what information was assessed and acted on.
- **Persist state and make retries bounded and safe.** Timeouts, bounded retries, manual recovery, and duplicate-action protection support failure recovery. Exactly-once API charging cannot be promised after an ambiguous network outcome.
- **Keep credentials server-side and cost controls explicit.** Never commit or log the API key. Constrain calls, input size, and spending; the $5–10 target is a goal, not a guarantee. CI remains independent of paid APIs.
- **Retain local PostgreSQL data in a named volume.** Ordinary restarts should preserve data; documented backup and upgrade steps are required before project completion.
- **Test deterministic mechanics automatically and model behavior manually.** CI covers core application logic without paid APIs. Defined AI scenarios are documented and rerun after changes to model, instructions, or schema.

## Development and acceptance workflow

- **The architect defines requirements, contracts, and task order.** This keeps each implementation task bounded and aligned with the agreed system design.
- **An executor implements one bounded task on its own branch and performs the required checks.** The executor reports the resulting commit and evidence; work is not implicitly merged or published.
- **An independent reviewer reviews a specific commit SHA, its actual diff, and the checks needed for that change.** The reviewer does not modify code. If code or documentation changes after review, the review conclusion must target the new commit.
- **One review cycle consists of review, executor corrections, and repeat review.** Allow up to three cycles. If substantial issues remain after the third cycle, return them to the architect for direction. The limit never means automatic acceptance.
- **The architect evaluates the final reports; the user authorizes merging into `main`.** Publishing requires separate user authorization.

See [TASK-002](tasks/TASK-002.md) for the documentation task and its review record.

## Open technical choices

The concrete OpenAI model and Java SDK remain candidates until integration is evaluated. This is an open implementation decision; neither is part of the TASK-001 foundation. See [project status](project-status.md).
