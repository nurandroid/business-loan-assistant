# TASK-034 — Stabilize the selected attempt ID read in browser E2E

**Owner-approved and ready for execution.** Complexity S, low risk.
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
Implementation commit `f03bda770e8cedf57151f5fb5287171f08524f9e`; the report commit that
follows changes only this file (and the matching technical-debt note).

**Changed files** (in `f03bda7`, test code only, `UiBrowserE2ETest`):
- `attemptId()`: still calls `find("attempt-select")` first (visibility, details opened), then
  does the whole read in the existing 30 s `wait`: look up the current `#attempt-select`,
  build `Select`, read the first selected option's `value`. A `StaleElementReferenceException`
  returns `null`, so only that read is retried against the current DOM. Timeout, other helpers,
  application code and the replay/persistence/expected-ID/continuation assertions are unchanged.
- New test `attemptIdReadSurvivesSelectReplacementBetweenLookupAndRead` (fault injection, test
  class only): a one-shot field `afterAttemptSelectLookup` runs a script that replaces the select
  (clone with the same value) between lookup and read. It records that the previous path (an
  element reference taken before the replacement) throws `StaleElementReferenceException`, and that
  the corrected `attemptId()` returns the expected ID and consumed the injection.
  (My first version of the injection cloned the select without its value; the read returned the
  empty placeholder and the test failed. Fixed in the test only before any further run.)

**Commands and actual results** (repository root, system JDK 21 and PowerShell 7, each command alone):
- Focused pair (fault test + target test): 2 tests, 0 failures/errors/skipped.
- Target test `lostIntermediateCommandsCommitOnceAndRequireExplicitContinuation` ten consecutive
  separate Maven runs (`.\mvnw.cmd -B -Pui-e2e "-Dtest=UiBrowserE2ETest#..." test`): each 1 test,
  0 failures/errors/skipped, BUILD SUCCESS. No whole-test retries. One extra quiet (`-q`) run also
  passed but is not counted because it prints no result line.
- `git diff --check`: clean.
- `.\tools\verify-all.ps1` on the clean tree at `f03bda7`: exit 0, summary PASSED. Stage `verify`
  exit 0: secret-filter 99, packaging 31, Maven 321 tests, 0 failures/errors/skipped, OpenAPI
  165 schemas / 2201 responses VALID. Stage `ui-e2e` exit 0: 41 tests (40 + the new one), 0
  failures/errors/skipped. Logs and `summary.json`:
  `C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261127-203219-b365f588`, copied to
  `target\verify-all-f03bda7` (Git-ignored).

**Acceptance.** The selected-ID read is one bounded retry loop; the fault injection shows the old
path throws and the new read returns the expected ID; ten consecutive target runs and the full
suite pass. No application code, public behavior or provider call changed.

**Gaps.** Ten local passes do not prove the intermittent CI failure is gone; it was rare and
the proof is the injected replacement plus later CI. Nothing pushed.

## Review and architect decision

Pending independent review and architect acceptance.
