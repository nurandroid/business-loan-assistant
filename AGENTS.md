Инженерный стандарт: docs/AI-Assisted-Engineering-Standard.md (v1.2). Другие версии не использовать.
Временные worktree для ревью удалять после закрытия TASK (git worktree remove).

# Project entry point

Read [current status](docs/project-status.md) and the active TASK before acting.
Use [development and verification](docs/development.md), [decisions](docs/decisions.md),
the relevant API contract and [AI integration](docs/ai/integration.md) as needed.
Do not load the whole task history by default; earlier milestone text is historical.

## Roles

The owner names your role at the start of each session. If no role is named, ask.

The architect never runs evaluations, runners, scripts, verification, code, or the test stand. The architect only plans, assigns tasks to the executor and reviewers, accepts results, and maintains status and decisions. All execution belongs to the executor.

- **Owner** sets product scope, approves material scope, risk and process changes,
  and authorizes publication of the exact final task branch HEAD through a PR.
- **Owner assistant** discusses architecture and questions with the owner and has
  no repository access.
- **Architect** coordinates and presents the task result, scope, exclusions,
  impact, complexity, risk, acceptance criteria and checks to the owner. Wait for
  explicit owner approval before marking `docs/tasks/TASK-NNN.md` ready and
  identifying it as active in [project status](docs/project-status.md). The
  architect records decisions and acceptance. Application code is the executor's
  responsibility.
- The architect immediately records every decision agreed with the owner in
  [decisions](docs/decisions.md), including option choices, decisions to decline
  an option, and changes to the plan or process. Record the date, a brief
  description, and the reason without waiting for a separate request.
- **Executor** implements the approved active task and fills its Executor report.
  If the task is not marked owner-approved and ready, stop and ask. For M/L tasks,
  the architect specifies in the TASK whether a review package is needed and its
  approved range. When requested, the executor builds `REVIEW.txt` at the end of
  the task outside the repository using `tools/package-review.ps1 -Format Text`
  with secret filtering, and records its path in the report. The owner sends the
  package for external review within the agreed scope.
- **Reviewers** are independent of the executor. See [decisions](docs/decisions.md)
  for current reviewer assignments.
  - **Primary reviewer** works in a separate session on every task, reads the
    final diff and reproduces checks where possible. The reviewer's only authored
    file is `.reviews/TASK-NNN-review.md`, ignored by Git. Record the verdict,
    reviewed SHA, findings with file locations, checks reproduced and limits.
    The reviewer does not run the full verification suite (verify-all, ui-e2e, Docker). The reviewer relies on the executor's logs and evidence, reads the code and documents, and runs only targeted tests when there is a specific doubt. Reason: the reviewer uses the strongest model, and its limits are spent on judgement, not on repeating executor checks.
    The reviewer never edits repository files; it writes only to .reviews/. All fixes go back to the executor.
  - **Scope reviewer** is recommended for M/L tasks and checks unnecessary
    classes, dependencies, wrappers, duplicate tests and missed reuse. If the
    review is skipped, the architect records that in the TASK.
  - **Additional reviewer** gives a second opinion on high-risk tasks when
    requested by the architect or owner.
- The architect decides acceptance and records the review outcome. Keep the
  executor's report and independent review as separate evidence.

## Rules

- Every owner message starts with its addressee (ДЛЯ АРХИТЕКТОРА / ДЛЯ ИСПОЛНИТЕЛЯ / ДЛЯ РЕВЬЮЕРА). If a message is addressed to another role, do nothing and reply only that it was misrouted.
- Work in the existing `D:\IdeaProject\business-loan-assistant` checkout. Do not
  create source copies or worktrees, delete existing data, or use `reset --hard`.
  Preserve unrelated/uncommitted work and historical instructions.
- Use one `task/NNN-short-name` branch per new owner-approved task, based on
  current `origin/main`. Retain existing branch names. Publish through a single
  PR. Direct pushes to `main` are prohibited.
- Follow this order: required local checks, independent review, architect
  acceptance and owner approval of final HEAD, push and open PR, green `verify`
  and `ui-e2e`, merge with an ordinary merge commit, then check CI on its SHA in
  `main`. Use `gh pr checks <PR> --watch` and `gh run watch <run-id>` without
  polling in loops. If PR CI fails, stop and report before merging. See [development](docs/development.md)
  and [decisions](docs/decisions.md).
- Preserve DEMO port 8092, Compose project `bla-task023` and volume
  `bla-task023_postgres-data`, and other owner Compose projects and volumes named
  in the development guide and project status. Keep evaluation environments isolated.
- No paid provider calls without explicit scope, model, budget and stop conditions.
  Credentials are not permission to spend. Never expose `.env` or credentials to
  chats, executors, reviewers, Git or reports. Preserve UNKNOWN cost reservations.
- Use English technical assignments/review outputs and Russian owner summaries,
  including a few plain-language sentences. TASK proposals presented to the owner
  for approval are written in Russian. Keep detailed reports outside code;
  retain concise decisions/status and evidence references in the repository.
- The executor may create local commits on the task branch within an approved
  task without separate owner approval. This does not authorize a push, PR or
  merge: the owner still approves the exact publication HEAD.
- A handoff is one package: the exact SHA, the results or log references, and the
  path of the report. Do not split these across several messages.
- Review and verification must identify the final changes, not only a base SHA.
  Tests, static review, live model observations, acceptance and publication are
  different states. Never report unexecuted checks or model behavior as PASS.
- Existing mandatory checks in the development guide remain required. The adopted
  adaptive process does not waive them. Test depth follows both complexity and risk.
- Executors run verification from the repository root using only
  `.\tools\verify-all.ps1` or `.\mvnw.cmd -B ...`. Use the configured `JAVA_HOME`
  and `PATH` as-is. Run each command on its own, with no `;` or `|` chaining.
  Write executor-managed logs under `target\`. Let `verify-all.ps1` write its
  stage logs to its default location, since `clean verify` deletes `target\`.
  Copy those logs into `target\` after the run when needed.
- Edit files only with Edit/Write tools. Do not use shell commands or
  redirection such as `cat`, `echo`, `>>`, or `sed -i` to change file contents.

## TASK file sections filled after the plan

- **Executor report** records changed files, commands and actual results, final
  HEAD SHA or equivalent tree evidence, acceptance criteria, deviations, gaps and
  any review package path. Keep detailed logs and screenshots outside Git.
- **Review and architect decision** records the verdict, reviewed SHA, local
  report reference and reason for acceptance or changes requested. Before
  publication, the architect records the final review outcome in the TASK in a
  separate commit. Repeat review is waived only if
  `git diff <reviewed SHA>..HEAD` changes only that TASK file for this record.
  Show the diff to the owner for approval of the resulting HEAD. Any other
  change after review requires a new independent review.

The owner accepted the adapted AI-assisted engineering process on 2026-11-19.
