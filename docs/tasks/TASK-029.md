# TASK-029 — GitHub Actions runtime and sequential local verification

**Status: architect accepted. Owner approval of publication HEAD is pending.**
Scope approved on 2026-11-25.
Complexity S, medium risk because the task changes both required CI jobs and
local exit-code handling. Branch `task/029-ci-verification` starts at verified
`origin/main` SHA `0bb22f874908300d674e3a024533f50520e04cda`.

## Scope and acceptance criteria

1. Update `checkout`, `setup-java`, and `upload-artifact` in
   `.github/workflows/verify.yml` to supported Node.js 24 releases compatible
   with `ubuntu-latest`. Preserve Java 21, the `verify` and `ui-e2e` jobs,
   their checks, and browser artifact upload.
2. Add `tools/verify-all.ps1` as one local command. Run `verify.ps1` first and
   run `mvnw.cmd -B -Pui-e2e verify` only if it succeeds. Use a distinct output
   directory per invocation and record a separate log and actual exit code for
   each executed stage. Record `ui-e2e` as not run when the first stage fails.
   Return a nonzero exit code when either stage fails.
3. Update `AGENTS.md` and `docs/development.md` with the approved process:
   executors may create local commits within an approved task without separate
   owner approval, handoffs use one package of information (exact SHA, results
   or log references, and report path), and TASK proposals to the owner are in
   Russian. Owner approval of the exact publication HEAD remains required.

Application code, product contracts, DEMO, and the pilot are outside the scope.

## Verification and publication

- Run `git diff --check` and the new command on Java 21 and PowerShell 7.4 or
  newer. Confirm the mandatory checks execute in order, both exit codes are zero,
  the browser tests have no skips, and both stage logs exist.
- Temporarily simulate failure of each stage in turn. Confirm that a failure in
  `verify.ps1` skips `ui-e2e`, and that a failure in `ui-e2e` returns a nonzero
  result and preserves both stage records. Keep the temporary failure injection
  out of commits and avoid adding flags solely for simulation when the failures
  can be induced without them. Describe exactly how each failure was simulated
  in the executor report and verify the final diff excludes the temporary changes.
- Obtain independent primary review of the exact final SHA in a separate Codex
  GPT-6.2 Sol session at High reasoning. Record findings, checks and limits in
  `.reviews/TASK-029-review.md`. No external review export is required for this S task.
- After architect acceptance and owner approval of the publication HEAD, open
  one PR. Confirm both required CI jobs pass, the browser artifact is available,
  and the Node.js 20 and `setup-java@v4` deprecation warnings are gone. Merge with
  an ordinary merge commit and verify both jobs on its exact SHA in `main`.

## Executor report

Executor: Claude (2026-11-25). Base `eecddb5` (TASK-029 definition on `0bb22f8`).
Implementation commit `03d1df7c88347675486740b15a81081db12ec562`; the report commit
that follows changes only this TASK file, so `git diff 03d1df7..HEAD` shows only it.

**Changed files** (4, in `03d1df7`): `.github/workflows/verify.yml`,
`tools/verify-all.ps1` (new), `AGENTS.md`, `docs/development.md`. No application code.

- **Actions.** `checkout@v4`→`v7`, `setup-java@v4`→`v6`, `upload-artifact@v4`→`v7`.
  Each version's `action.yml` was read from the action repository and declares
  `using: node24`. Jobs `verify` and `ui-e2e`, Java 21, all steps and the browser
  artifact upload are unchanged. The warnings' disappearance and the artifact can only
  be confirmed in CI on the PR; **not yet verified**.
- **`tools/verify-all.ps1`.** Runs `verify.ps1` (child process of the same pwsh), then
  `mvnw.cmd -B -Pui-e2e verify` only if it exited 0. Per invocation it creates
  `<OutputRoot>\<timestamp>-<id>` (default `%TEMP%\bla-verify-all`; refuses a path under
  `target/`, which `clean verify` deletes) with `verify.log`, `ui-e2e.log` and
  `summary.json` (HEAD, working-tree state, each stage's status, actual exit code,
  UTC times). A skipped stage is `NOT_RUN` with exit code null. Exit code is the failing
  stage's code, or 1 on a script error. No simulation flags were added.
- **Docs.** AGENTS.md and development.md state: local executor commits within an
  approved task need no separate owner approval (push/PR/merge still need owner approval
  of the exact HEAD), one-package handoff (SHA, results/log references, report path),
  TASK proposals to the owner in Russian; development.md also documents the command.

**Results, final tree `03d1df7` (working tree CLEAN, JDK 21.0.13, pwsh 7.6.8):**
`git diff --check` clean; `verify-all.ps1` exit 0; summary PASSED. Stage `verify`
exit 0: secret-filter 99, packaging 31, Maven 318 tests 0 failures/errors/skipped,
OpenAPI 22 self-tests / 165 schemas / 2186 responses VALID. Stage `ui-e2e` exit 0:
40 tests, 0 failures/errors/skipped. Both stage logs and `summary.json` existed. Logs
are in the session scratchpad, outside Git:
`C:\Users\Gulfira\AppData\Local\Temp\claude\2b3e4efee977c4c7\83de5a20-bad4-4052-9ae0-c69bfa591d11\scratchpad\runs-final\20261125-202015-400d606a`.
The same command also passed on the dirty pre-commit tree (run `runs\20261125-195402-9ee2b2df`, same counts).

**Simulated failures (nothing committed; final diff checked).**
1. *Stage `verify` fails:* `JAVA_HOME` set to a nonexistent path for that one process
   only. `verify.ps1` stopped with "Java was not found"; `verify-all` exit 1; `verify`
   FAILED exit 1, `ui-e2e` NOT_RUN, `verify.log` and `summary.json` present (`runs-fail1`).
   An earlier unplanned instance (Docker Desktop stopped) behaved identically.
2. *Stage `ui-e2e` fails:* an untracked temporary `TempInjectedFailE2ETest.java`
   (`@Test` calling `fail(...)`; the `*E2ETest` name puts it in the ui-e2e profile) was
   added, then deleted before the commit. `verify` PASSED exit 0, `ui-e2e` FAILED exit 1
   (41 tests, 1 failure), `verify-all` exit 1, both logs and `summary.json` kept
   (`runs-fail2`). `git ls-files` contains no such file and the tree is clean.

**Rework after review of `2b37048` (finding P2: native-command preference).**
Cause confirmed: with `$PSNativeCommandUseErrorActionPreference = $true` in the caller,
a nonzero stage exit threw before it was recorded, and `Write-Error` in `catch` ended the
script before `summary.json`. Fix in `fe51c6d877c68dd332d2d5d5926e4b8968d7e9d6`
(`tools/verify-all.ps1` only): `Invoke-Stage` sets function-local
`$ErrorActionPreference = 'Continue'` and `$PSNativeCommandUseErrorActionPreference =
$false`, records `$LASTEXITCODE`, and creates the stage log up front; `catch` writes
through `[Console]::Error` and still writes `summary.json`. A second defect was found
while simulating: a stage that prints nothing got no log file (`Tee-Object` creates none);
the up-front log creation fixes it.

**Simulations with the preference enabled** (each run launched as
`pwsh -NoProfile -Command '$PSNativeCommandUseErrorActionPreference = $true; & .\tools\verify-all.ps1 ...; exit $LASTEXITCODE'`;
temporary edits were reverted with `git checkout -- <file>`, never committed; final
`git status` clean and `git diff --check` clean):
1. *Stage `verify` exits 37:* a temporary `exit 37` line after `param()` in
   `tools/verify.ps1`. Wrapper exit 37; summary `verify` FAILED/37, `ui-e2e` NOT_RUN/null;
   `verify.log` and `summary.json` present (`runs-pref1c`). (Run `runs-pref1b`, before the
   log fix, had 37 and `summary.json` but no `verify.log`; `runs-pref1`, with the line
   placed before `param()`, was an invalid injection and is disregarded.)
2. *Stage `ui-e2e` exits 43:* a temporary first line in `mvnw.cmd`,
   `@echo %* | findstr /C:"-Pui-e2e" >nul && exit /b 43`, so only the `-Pui-e2e` call
   fails; the real `verify` stage ran and passed in full. Wrapper exit 43; `verify`
   PASSED/0 (318 tests), `ui-e2e` FAILED/43; both logs and `summary.json` present
   (`runs-pref2c`). Two earlier attempts: `runs-pref2` failed in `verify` because Docker
   Desktop had stopped (not a simulation result); `runs-pref2b` gave 43 but lacked the
   empty `ui-e2e.log`, which led to the log fix.

**Results on the corrected tree `fe51c6d` (clean working tree, default preferences):**
`verify-all.ps1` exit 0, summary PASSED. `verify` exit 0: secret-filter 99, packaging 31,
Maven 318 tests 0 failures/errors/skipped, OpenAPI 22 self-tests / 165 schemas / 2186
responses VALID. `ui-e2e` exit 0: 40 tests, 0 failures/errors/skipped. Both logs and
`summary.json` exist: scratchpad
`...\scratchpad\runs-final2\20261125-211646-9a60195a` (same base path as above). The
earlier "final tree `03d1df7`" results above are retained as history of the first
review round. The rework report commit changes only this file.

**Second rework (review of `fe51c6d`: log creation could fail silently).** Cause
reproduced first on the unfixed code: with a directory named `ui-e2e.log` in the run
directory, `New-Item` failed non-terminatingly, `ui-e2e` still ran and was recorded
`FAILED` with a "log" that was a directory (`runs-coll`). Fix in
`c83e26bc93dc5a1bcad15b1edef05886b3bfcf6d` (`tools/verify-all.ps1` only): the log is
created with `-ErrorAction Stop`, so the existing `catch` writes an `ERROR` summary and
the wrapper exits 1 before the stage starts; the catch now adds `NOT_RUN` for every stage
that has no record (finished stages are kept). Native stage exit handling is unchanged.

*Collision harness (temporary, not committed, reverted with `git checkout`):* a first line
after `param()` in `tools/verify.ps1` that finds the newest run directory under the
chosen `-OutputRoot`, creates a directory named `ui-e2e.log` in it and `exit 0`; plus a
first line in `mvnw.cmd` returning 43 for `-Pui-e2e`, so no real browser suite starts if the
fix were missing. Fixed code, preference `$PSNativeCommandUseErrorActionPreference = $true`
(`runs-coll3`): wrapper exit 1, `overall` ERROR, `verify` PASSED/0 retained, `ui-e2e`
NOT_RUN (reason "script error"), `verify.log` present. (An intermediate attempt,
`runs-coll2`, pointed the harness at a different directory and tested nothing; disregarded.)

*Rechecked with the preference enabled, on `c83e26b` plus the temporary edits:* stage
`verify` forced to `exit 37` (`runs-r37`): wrapper exit 37, `verify` FAILED/37, `ui-e2e`
NOT_RUN, `verify.log` and `summary.json` present. Stage `ui-e2e` forced to 43 (`runs-r43`,
the real `verify` stage ran and passed with 318 tests): wrapper exit 43, `verify`
PASSED/0, `ui-e2e` FAILED/43, both logs and `summary.json` present. All temporary edits
reverted; no harness or injection is in any commit.

*Results on the corrected tree `c83e26b` (clean, default preferences):* `git diff --check`
clean; `verify-all.ps1` exit 0, summary PASSED; `verify` exit 0 (secret-filter 99,
packaging 31, Maven 318 tests 0 failures/errors/skipped, OpenAPI 22 self-tests / 165
schemas / 2186 responses VALID); `ui-e2e` exit 0 (40 tests, 0 failures/errors/skipped);
both logs and `summary.json` present in the scratchpad (same base path as above) at
`runs-final3\20261125-214747-81eaff6b`. The report commit changes only this file.

**Deviations and gaps.** `pwsh` 7.6.8 from the existing local runtime (not the
system PATH). Docker Desktop had to be started manually once. Not yet verified: the CI
run on a PR, absence of the Node.js 20 / `setup-java@v4` warnings, and the browser
artifact. Publication is pending.

## Review and architect decision

Independent review passed on 2026-11-25 at
`ab01e2af56ace0a0021d34b6c54aed0eacfa40dd`. Report:
`.reviews/TASK-029-review.md`. The reviewer reproduced the log-path collision,
confirmed `ERROR` with `ui-e2e` skipped, and verified silent exit codes 37 and 43
and successful stage ordering with temporary child commands. The full local run
passed on the clean implementation, as documented in the executor report.

Architect decision: accepted for the approved scope. The wrapper preserves stage
evidence and detects a missing log before starting the stage. The CI runtime
migration, browser artifact and warning removal require confirmation on the PR.
