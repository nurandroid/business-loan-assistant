# Project entry point

Read [current status](docs/project-status.md) and the active TASK before acting.
Use [development and verification](docs/development.md), [decisions](docs/decisions.md),
the relevant API contract and [AI integration](docs/ai/integration.md) as needed.
Do not load the whole task history by default; earlier milestone text is historical.

- The owner sets product scope; the acting architect coordinates; Claude Code
  implements; independent DeepSeek Harness reviews read-only. The architect/owner
  decides acceptance. Do not equate an executor report with independent review.
- Work in the existing `D:\IdeaProject\business-loan-assistant` checkout. Do not
  create source copies or worktrees, delete existing data, or use `reset --hard`.
  Preserve unrelated/uncommitted work and historical instructions.
- For each owner-approved TASK, use one task-specific branch; do not implement
  directly on `main`. Follow [development](docs/development.md) and
  [decisions](docs/decisions.md) for branch, review, merge and publication order.
  Do not merge or publish until required verification, independent read-only review
  and architect acceptance are complete.
- Preserve DEMO port 8092, Compose project `bla-task023` and volume
  `bla-task023_postgres-data`. Keep evaluation environments isolated.
- No paid provider calls without explicit scope, model, budget and stop conditions.
  Credentials are not permission to spend. Never expose `.env` or credentials to
  chats, executors, reviewers, Git or reports. Preserve UNKNOWN cost reservations.
- Use English technical assignments/review outputs and Russian owner summaries,
  including a few plain-language sentences. Keep detailed reports outside code;
  retain concise decisions/status and evidence references in the repository.
- Review and verification must identify the final changes, not only a base SHA.
  Tests, static review, live model observations, acceptance and publication are
  different states. Never report unexecuted checks or model behavior as PASS.
- Existing mandatory checks in the development guide remain required. The adopted
  adaptive process does not waive them. Test depth follows both complexity and risk.

The owner accepted the adapted AI-assisted engineering process on 2026-11-19.
Complete TASK-026 before transferring responsibility to the next architect.
