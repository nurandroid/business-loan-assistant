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

Pending implementation and verification.

## Review and architect decision

Pending independent review and architect acceptance.
