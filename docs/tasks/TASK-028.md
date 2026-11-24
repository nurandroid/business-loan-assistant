# TASK-028 — Offline S12 dialogue regression through REAL mode

**Status: owner-approved and ready for execution.** The owner approved the scope
on 2026-11-24. Complexity S, low risk. Branch `task/028-s12-offline-regression`
starts at `f1efb97b0fab623895f551b31115eced0caf61ca`, confirmed from `origin/main`
before branch creation.

## Goal and scope

Reproduce the repeated obligation-payment question from TASK-026-KNOWN1 as a
scripted provider proposal and verify what the applicant sees after TASK-027.
Add one focused integration test using a fresh attempt on PostgreSQL with V12
applied, the public HTTP API, and the production REAL dialogue adapter pointed
at a loopback OpenAI stub. Reuse the existing HTTP, database, and stub test
support where practical. Use the fictional application and exact fact-bank
answers from [S12](../../evaluation/corpus-v1/S12.json).

Limit changes to test infrastructure and task documentation. Production code,
public contracts, migrations, prompts, corpus and scoring rules are outside the
scope, as are confirmation, credit analysis, and live provider calls. Use only
isolated test data and network endpoints. Preserve the pilot on port 8093, its
data and UNKNOWN cost reservation, and the DEMO environment on port 8092
(`bla-task023`, `bla-task023_postgres-data`). Keep the GitHub Actions runtime
upgrade separate.

## Acceptance criteria

1. The public workflow asks about monthly revenue, existing obligation payments,
   and repayment source in that order. After the accepted `S12-A2` answer, the
   stub proposes another obligation-payment question in a valid provider response.
   The API publishes the repayment-source question. The attempt history contains
   each of the three topics once.
2. After `S12-A3`, the public attempt reaches `SUMMARY_READY` with no further
   question. Existing obligation payments stay `UNKNOWN` with null value and
   period. Operating expenses remain `KNOWN` at 250000 RUB per `MONTH`.
3. Saved operation results and the public dialogue history agree on the published
   question and terminal summary. Record the result as a scripted offline
   regression. The prior real observations and live S12 semantic status remain
   as recorded in [TASK-026](TASK-026.md).

## Verification and review

- Run the focused integration test and `git diff --check`.
- On Java 21, run `.\tools\verify.ps1` for the clean verification, fresh OpenAPI
  captures, package secret filter and packaging checks. Then run
  `.\mvnw.cmd -B -Pui-e2e verify` with zero skipped browser tests.
- Independent primary review of the final diff and exact SHA in a separate
  Codex GPT-6.2 Sol session at High reasoning. The reviewer records the verdict,
  findings, reproduced checks and limits in Git-ignored
  `.reviews/TASK-028-review.md`. No external review package is needed for this
  S task.
- After architect acceptance and owner approval of the exact final HEAD, publish
  through one PR. Require green `verify` and `ui-e2e`, merge with an ordinary
  merge commit, and verify CI on the exact merge SHA in `main`.

## Executor report

Pending implementation and local checks. Record the changed files, commands and
actual results, final SHA or equivalent tree evidence, acceptance criteria,
deviations and remaining gaps.

## Review and architect decision

Pending independent review and architect acceptance.
