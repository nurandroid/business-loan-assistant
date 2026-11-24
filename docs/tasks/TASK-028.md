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

Executor: Claude (2026-11-24). Base `1ab34ec` (the TASK-028 definition commit on
`f1efb97`). Work is uncommitted; tree evidence: SHA-256 of the one new file
`src/test/java/com/nurlan/loanassistant/ai/S12OfflineDialogueRegressionTest.java` is
`ed78a66e7d4500972b3a4fe5493a56238c83b8d98570de4199a018f8e9130e83`, plus this report.

**Changed files.** New test `S12OfflineDialogueRegressionTest` (package `ai`, because
`forLocalTests` is package-private). It runs REAL mode on PostgreSQL 17.12 with V12
applied (asserted), the public HTTP API, the production `OpenAiFactDialogueAdapter`
pointed at the loopback stub reused from `OpenAiBusinessFactsExtractorTest`, and the
application and answers read from `evaluation/corpus-v1/S12.json`. No production code,
contract, migration, prompt, corpus or scoring change.

**Acceptance.** (1) Questions were published in order revenue, obligations, repayment
source. After S12-A2 the stub proposed a different, repeated obligations question; the
API published the repayment-source question and the repeated text is absent from the
response. History has each topic once. (2) After S12-A3 the attempt is
`SUMMARY_READY` with no question; obligations are UNKNOWN with null value and period;
expenses KNOWN 250000 per MONTH. (3) The four saved operation results (DB and public)
agree with the dialogue history; the last has no question and `sufficient=true`.
This is a scripted offline regression, not a live model observation; the TASK-026
live S12 status is unchanged.

**Commands and actual results.**
- Focused test: 1 test, 0 failures/errors/skipped (passed first run).
- `git diff --check`: clean.
- `pwsh` 7.6.8 `-NoProfile -File .\tools\verify.ps1` (JDK 21.0.13): exit 0. Clean Maven
  verify 318 tests, 0 failures/errors/skipped, BUILD SUCCESS; OpenAPI 22 self-tests,
  165 Schema Objects, 2186 fresh responses VALID; secret-filter 99 passed; packaging 31 passed.
- `.\mvnw.cmd -B -Pui-e2e verify` after the script, same tree: 40 browser tests,
  0 failures/errors/skipped, BUILD SUCCESS.
- Earlier, with Windows PowerShell 5.1 (script unavailable), the manual stages gave the
  same Maven result (318) and OpenAPI VALID (1725 responses on a manual capture subset);
  superseded by the script run above. A first "exit 0" was a stale code from
  `git diff --check`, not from the script, and is not evidence.

**Deviations and gaps.** `pwsh` 7.6.8 came from an existing local runtime
(`.codex\...\TASK-023\pwsh-runtime`), not 7.6.9 as the owner mentioned; it meets the 7.4
requirement. The Mockito/byte-buddy self-attach warning is pre-existing. No review
package was requested. No paid or network provider call; only a loopback stub.
Not yet done: commit, independent review, publication.

## Review and architect decision

Pending independent review and architect acceptance.
