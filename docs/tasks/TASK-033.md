# TASK-033 — Deduplicate CI triggers and correct dialogue version references

**Owner-approved and ready for execution.** Complexity S, low risk. The approved
guide corrections add no runtime behavior. Branch `task/033-ci-trigger-deduplication`
starts at verified `origin/main` `b1d6a1b026738984175319fc70a931bab6f18143`.

## Scope and acceptance criteria

1. In `.github/workflows/verify.yml`, restrict `push` to `main`. Preserve
   `pull_request`, `workflow_dispatch`, both required jobs (`verify`, `ui-e2e`),
   Java 21, the existing Maven caches, and browser artifact upload. A task branch
   push has no standalone run. Opening or updating a PR still triggers both jobs.
2. In `docs/ai/integration.md` and `docs/demo-web.md`, identify the current REAL
   dialogue pair as instruction `v4` (TASK-031) and schema `v1`. Identify `v3` as
   historical, and preserve historical version references and DEMO `v1`. Update
   the associated item in `docs/technical-debt.md` to reflect the correction in
   the same cycle.

The workflow change is limited to the trigger. Application behavior, flaky
browser test remediation, and provider calls are outside scope.

## Verification and publication

- Check the workflow diff and current-version references, run `git diff --check`
  and the full `tools/verify-all.ps1` command. Verify the resulting evidence against
  the exact implementation tree.
- Obtain independent review of the exact SHA in a separate Codex GPT-6.2 Sol
  session at High reasoning. Report: `.reviews/TASK-033-review.md`. No external
  review package is required.
- After architect acceptance and owner approval of the final HEAD, open one PR.
  Use GitHub CLI evidence for the approved HEAD to confirm no standalone task
  branch `push` run and green `verify` and `ui-e2e` on `pull_request`. Merge with
  an ordinary merge commit and confirm both jobs on the exact SHA in `main`.

## Executor report

Pending implementation and verification.

## Review and architect decision

Pending independent review and architect acceptance.
