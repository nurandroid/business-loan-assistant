# TASK-034 — Stabilize the selected attempt ID read in browser E2E

**Architect accepted.** Publication awaits owner approval. Complexity S, low risk.
Branch `task/034-stabilize-attempt-selection`, based on verified `origin/main`
at `33f982e56cbafb2a77103d98f38fdb8a086c4892`.

## Scope and acceptance criteria

Address the [browser command replay flake](../technical-debt.md) in
`UiBrowserE2ETest.lostIntermediateCommandsCommitOnceAndRequireExplicitContinuation`.
In the test helper `attemptId()`, keep the entire selected-ID read within one
existing bounded wait: locate the current `attempt-select`, locate its selected
option, and read its value. If the DOM replaces the element, retry only that
read against the current DOM. Keep the existing timeout and preserve the replay,
persistence, expected-ID, and explicit-continuation assertions. Application
code, public behavior, and unrelated Selenium helpers are outside the scope.

## Verification and publication

1. In a controlled browser scenario, replace the select between lookup and read.
   Record that the previous path throws `StaleElementReferenceException` and
   the corrected read returns the expected ID. Keep this fault injection confined
   to the test environment.
2. Run `lostIntermediateCommandsCommitOnceAndRequireExplicitContinuation` ten
   consecutive times with no failed or skipped run and no whole-test retries.
   Run `git diff --check` and the full `tools/verify-all.ps1` suite on the final
   implementation. Record the exact tree, commands, results, and log references.
3. Obtain independent exact-SHA review in a separate Codex GPT-6.2 Sol session
   at High reasoning. Report: `.reviews/TASK-034-review.md`. No external review
   package is required. After architect acceptance and owner approval of the final
   HEAD, open one PR, require both jobs green, merge with an ordinary merge
   commit, and verify both jobs on its SHA in `main`.

## Executor report

Executor: Claude (2026-11-27). Base `6c6537c` (TASK definition on `33f982e`).
First implementation `f03bda770e8cedf57151f5fb5287171f08524f9e` (report commit `63511e6`).
Review requested a correction: that version still located the select and ensured visibility in
`find("attempt-select")`, outside the wait that covered the read. **Corrected implementation
commit `e02aa9ae01564165af7215b196959404060c9e32`** (test code only). The report commit that
follows changes only this file.

**Changed files** (`UiBrowserE2ETest`, test code only):
- `attemptId()` (corrected in `e02aa9a`): a single existing 30 s `wait.until` now covers the
  whole operation. Inside it: look up the current `#attempt-select`, open any enclosing
  `<details>` (same script as `find`), return `null` (retry) while it is not displayed, then
  build `Select` and read the first selected option's `value`. A `StaleElementReferenceException`
  anywhere in that block returns `null`, so only this read is repeated against the current DOM.
  No call to `find()` remains in the helper. Timeout, other helpers, application code and the
  replay/persistence/expected-ID/continuation assertions are unchanged.
- New test `attemptIdReadSurvivesSelectReplacementBetweenLookupAndRead` (fault injection, test
  class only): a one-shot field `afterAttemptSelectLookup` runs a script that replaces the select
  (clone with the same value) between lookup and read. It records that the previous path (an
  element reference taken before the replacement) throws `StaleElementReferenceException`, and that
  the corrected `attemptId()` returns the expected ID and consumed the injection.
  (My first version of the injection cloned the select without its value; the read returned the
  empty placeholder and the test failed. Fixed in the test only before any further run.)

**Commands and actual results** (repository root, system JDK 21 and PowerShell 7, each command alone):
Results on the corrected tree `e02aa9a` (the earlier results on `f03bda7` are superseded):
- Controlled replacement test plus target test run together: 2 tests, 0 failures/errors/skipped.
- Target test `lostIntermediateCommandsCommitOnceAndRequireExplicitContinuation` ten consecutive
  separate Maven runs (`.\mvnw.cmd -B -Pui-e2e "-Dtest=UiBrowserE2ETest#..." test`): each 1 test,
  0 failures/errors/skipped, BUILD SUCCESS. No whole-test retries.
- `git diff --check`: clean.
- `.\tools\verify-all.ps1` on the clean tree at `e02aa9a`: exit 0, summary PASSED. Stage `verify`
  exit 0: secret-filter 99, packaging 31, Maven 321 tests, 0 failures/errors/skipped, OpenAPI
  165 schemas / 2201 responses VALID. Stage `ui-e2e` exit 0: 41 tests (40 + the new one), 0
  failures/errors/skipped. Logs and `summary.json`:
  `C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261127-212743-72415de9`, copied to
  `target\verify-all-e02aa9a` (Git-ignored).
- Earlier gate on `f03bda7` (kept as history): `verify-all` exit 0, same counts, logs
  `...\bla-verify-all\20261127-203219-b365f588`, copied to `target\verify-all-f03bda7`.

**Acceptance.** The whole selected-ID operation is one bounded retry loop; the fault injection
shows the old path throws and the new read returns the expected ID; ten consecutive target runs
and the full suite pass. No application code, public behavior or provider call changed.

**Gaps.** Ten local passes do not prove the intermittent CI failure is gone; it was rare and
the proof is the injected replacement plus later CI. Nothing pushed.

## Review and architect decision

Independent repeat review passed on 2026-11-28 at
`d8fd815e2082d83948d5d69a81b831c91d2dcd7c`. Report: `.reviews/TASK-034-review.md`.
The reviewer reproduced both browser tests with no skips, confirmed ten
consecutive replay passes, and corroborated both full local gates at
`e02aa9ae01564165af7215b196959404060c9e32` from executor logs.

Architect decision: accepted. One 30-second wait covers the full selected-ID
read, and staleness retries only that read. The controlled replacement verifies
the former failure and corrected behavior. Existing replay, persistence, and
explicit-continuation assertions remain intact. Hosted CI is a publication check.
