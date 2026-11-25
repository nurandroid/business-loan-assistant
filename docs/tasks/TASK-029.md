# TASK-029 — GitHub Actions runtime and sequential local verification

**Status: owner-approved and ready for execution.** Approved on 2026-11-25.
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

Pending implementation and checks. Record the changed files, commands and actual
results, evidence identifying the final tree, and the method used for each
simulated failure. Include deviations and remaining gaps.

## Review and architect decision

Pending independent review and architect acceptance.
