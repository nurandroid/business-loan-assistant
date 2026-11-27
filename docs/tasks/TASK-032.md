# TASK-032 — Identify each dialogue-rule rejection in server diagnostics

**Architect accepted for offline scope.** Publication awaits owner approval.
Complexity S, low risk.
Branch `task/032-dialogue-rejection-diagnostics` starts at verified `origin/main`
`bb182a9a822c7587113218101edf632e7d722086`.

## Scope and acceptance criteria

Address the diagnostic gap in [S12-DIALOGUE-RULE](../technical-debt.md).
The existing two validator sites cover four distinct rejection conditions.
Give each its own fixed internal reason code:

| Existing rejection condition | Internal reason |
| --- | --- |
| Before the round limit, `sufficient=true` with a question | `SUFFICIENT_WITH_QUESTION` |
| Before the round limit, `sufficient=false` without a question | `INSUFFICIENT_WITHOUT_QUESTION` |
| A question at the round limit | `QUESTION_AT_ROUND_LIMIT` |
| `sufficient=true` with any fact in `CONFLICT` | `SUFFICIENT_WITH_CONFLICT` |

Retire the generic `DIALOGUE_RULE` code. Route every condition formerly covered
by it to its dedicated code. Preserve the existing validation order, acceptance
rules, public `INVALID_RESPONSE`, operation history, and accounting. Keep the
existing server event limited to the operation UUID and allowlisted reason.
Exclude raw responses, input, answers, and citations. No changes to prompts,
schemas, dialogue planning, or provider configuration are in scope.

Use local provider stubs to cover all four conditions and verify the exact
server diagnostic and the safe public error. Reuse existing tests and keep their
privacy and no-duplicate-log assertions. Update affected diagnostic documentation.

## Verification and follow-up

Run focused offline checks, `git diff --check`, and `tools/verify-all.ps1`.
Obtain independent exact-SHA review in a separate Codex GPT-6.2 Sol session at
High reasoning, with the report at `.reviews/TASK-032-review.md`. No external
review package is needed. Follow the usual owner approval, PR and merge-SHA CI.

This task authorizes no paid requests. After publication, separately request
approval for the two outstanding canonical S12 runs on v4. To close TASK-030-S12,
both must reach the summary with `UNKNOWN` in the operation and public summary.
A future rejection by any of the four checks should identify the exact condition.

## Executor report

Executor: Claude (2026-11-27). Base `bb182a9` (TASK-032 start). Implementation commit
`25675c8451b4816f6543811df414a9f21dc20f54`; fifth-round test commit
`aa5e9793c160a9cfbeef89308f3ff48a631d719a` (tests only, after the first review). The report
commit that follows changes only this file (`git diff aa5e979..HEAD`).

**Changed files** (in `25675c8`):
- `DialogueValidationReason`: `DIALOGUE_RULE` removed; added `SUFFICIENT_WITH_QUESTION`,
  `INSUFFICIENT_WITHOUT_QUESTION`, `QUESTION_AT_ROUND_LIMIT`, `SUFFICIENT_WITH_CONFLICT`.
- `FactDialogueResponseValidator`: the two former `DIALOGUE_RULE` sites route to the new
  codes at the same positions. At round 5: question must be null (`QUESTION_AT_ROUND_LIMIT`).
  Before round 5: `sufficient && question` → `SUFFICIENT_WITH_QUESTION`, then
  `!sufficient && no question` → `INSUFFICIENT_WITHOUT_QUESTION` (mutually exclusive, so
  the original single condition `sufficient==(question==null)` is accepted/rejected identically);
  `sufficient=true` with any CONFLICT → `SUFFICIENT_WITH_CONFLICT`. Order, acceptance rules,
  public `INVALID_RESPONSE`, operation history and accounting unchanged; the server event
  still carries only the operation UUID and the reason.
- `OpenAiFactDialogueAdapterTest` (production adapter and validator on the loopback stub):
  all four conditions assert their exact reason, including rounds 4 and 5 (e.g.
  `sufficient=true` with a question at round 5 is `QUESTION_AT_ROUND_LIMIT`). The existing
  privacy assertions in that test are untouched.
- `FactDialogueRaceIntegrationTest`: the existing diagnostic test now expects
  `reason=SUFFICIENT_WITH_QUESTION` (privacy, single-event and replay assertions kept); a new
  test covers `SUFFICIENT_WITH_QUESTION`, `INSUFFICIENT_WITHOUT_QUESTION` and
  `SUFFICIENT_WITH_CONFLICT` over HTTP with a controlled adapter: exact log line
  `fact_dialogue_invalid_response operation=<id> reason=<code>` (two arguments), operation
  `FAILED`/`INVALID_RESPONSE`, public body without the reason name or the private marker.
- Docs: `docs/ai/integration.md` (reason vocabulary), `docs/technical-debt.md`
  (S12-DIALOGUE-RULE note; entry stays open). Historical TASK-026-FIX-3 text unchanged.

**Reachability (corrected after review of `1a3db67`).** My first report said
`QUESTION_AT_ROUND_LIMIT` could not be reached over HTTP. That holds only for fresh V12
attempts (four canonical topics, each asked once); a pre-V12 or migrated attempt can hand
five accepted answers to the adapter. It is now covered over HTTP in `aa5e979` (below).
The new codes explain no past failure; the 2026-11-27 cause is still unknown.

**Fifth-round HTTP case (commit `aa5e9793c160a9cfbeef89308f3ff48a631d719a`, tests only).**
`S12OfflineDialogueRegressionTest.questionAtRoundLimitLogsItsReasonAndStaysSafePublicly`:
production REAL adapter on the loopback stub, S12 application, public HTTP API, V12
database. Four normal rounds (stub proposals with all facts UNKNOWN, canonical topics)
and four answers; then a **compatibility fixture** adds a legacy fifth round: operation
five is a copy of operation four (expected round 4), a `LEGACY_UNCLASSIFIED` question and
answer five are inserted and the attempt counters are set to completed 5 / processed 4.
This is done on one connection with `session_replication_role=replica` (triggers and
foreign keys off), the same test-only seam the race tests use for operation expiry; it is
not a production path. The test checks the fixture through GET (`COLLECTING`, 5 completed,
4 processed, five dialogue entries), then scripts a valid provider response that contains a
question (text is a private marker) and advances. Asserted: exactly one stub request whose
`history` has five rounds; one server event
`fact_dialogue_invalid_response operation=<id> reason=QUESTION_AT_ROUND_LIMIT` with two log
arguments and no throwable; the public operation is `FAILED` / `INVALID_RESPONSE`; the
response body contains neither the reason name, the word `reason` nor the private marker;
no sixth question is published and the attempt stays `COLLECTING`. The comment in
`FactDialogueRaceIntegrationTest` was corrected to point to this test. Only tests and
documentation changed; the fixture rows are not a real migrated database.

**Commands and actual results** (repository root, system JDK 21.0.13.1 and PowerShell 7,
configured `JAVA_HOME`/`PATH`, each command alone):
- Focused: `OpenAiFactDialogueAdapterTest` 22 and `FactDialogueRaceIntegrationTest` 17 —
  39 tests, 0 failures/errors/skipped. (Two earlier runs of the new HTTP test failed on my
  test setup: the conflict facts appear only after the third DEMO answer, and a mock from
  the previous case was still active; both fixed in the test only.)
- Fifth-round case: `S12OfflineDialogueRegressionTest` 3 tests, 0 failures/errors/skipped.
- `git diff --check`: clean.
- **Repeat gate, final tree `aa5e979`:** `.\tools\verify-all.ps1` on the clean tree: exit 0,
  summary PASSED. Stage `verify` exit 0: secret-filter 99, packaging 31, Maven 321 tests,
  0 failures/errors/skipped, OpenAPI 22 self-tests / 165 schemas / 2201 responses VALID.
  Stage `ui-e2e` exit 0: 40 tests, 0 failures/errors/skipped. Logs and `summary.json`:
  `C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261127-162306-5f05e025`, copied to
  `target\verify-all-aa5e979` (Git-ignored). Differences from `25675c8`: tests and TASK only.
- Earlier gate on `25675c8` (kept as history): `.\tools\verify-all.ps1` on the clean tree: exit 0, summary PASSED. Stage
  `verify` exit 0: secret-filter 99, packaging 31, Maven 320 tests, 0 failures/errors/skipped,
  OpenAPI 22 self-tests / 165 schemas / 2201 responses VALID (more than before because the
  new HTTP test adds captured responses). Stage `ui-e2e` exit 0: 40 tests, 0 failures/errors/skipped.
  Logs and `summary.json`: `C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261127-154659-bbbc1002`,
  copied to `target\verify-all-25675c8` (Git-ignored).

**Acceptance.** Each of the four conditions has its own fixed reason; `DIALOGUE_RULE` is
retired; behavior, public error and accounting are unchanged; privacy and no-duplicate-log
assertions are kept. No paid request was made.

**Gaps.** The two canonical S12 runs remain a separate, unapproved paid step.

## Review and architect decision

Independent repeat review passed on 2026-11-27 at
`d4c3a58ccf8cef09dece3d76f63bc708596845e7`. Report: `.reviews/TASK-032-review.md`.
The reviewer reproduced three tests without skips and verified both full local
gates from executor logs. The fifth-round case confirms one exact server event,
the safe public `FAILED / INVALID_RESPONSE` result, and no sixth question.
The fixture models existing history in an isolated database. Migration of a
five-answer history was outside this check.

Architect decision: accepted for the approved offline scope. Each former
`DIALOGUE_RULE` condition has a dedicated diagnostic with stub and HTTP coverage.
The cause of the prior live rejection and TASK-030-S12 remain open.
