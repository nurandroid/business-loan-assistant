# TASK-033 — Deduplicate CI triggers and correct dialogue version references

**Architect accepted.** Publication awaits owner approval. Complexity S, low risk. The approved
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

Executor: Claude (2026-11-27). Base `b9e4c09` (TASK definition on `b1d6a1b`).
Implementation commit `0ed9cbf9d427b56de27fd7b42ba58a90386a12d9`; the report commit that
follows changes only this file.

**Changed files** (in `0ed9cbf`):
- `.github/workflows/verify.yml`: `push.branches` changed from `["**"]` to `[main]`. Nothing
  else touched: `pull_request`, `workflow_dispatch`, jobs `verify` and `ui-e2e`, Java 21,
  Maven caches and the browser artifact upload are unchanged.
- `docs/ai/integration.md`: v3 section headed "(historical)" with a note that TASK-031
  superseded it; current-state paragraph attributed to TASK-031 (v4, schema v1, v3 kept as
  history, v1/v2/v3 rows keep recorded versions); the TASK-027 envelope sentence names the
  current v4/v1; the TASK-023 historical note says "now `v4`". Other historical text unchanged.
- `docs/demo-web.md`: current pair `v4`/`v1`; DEMO `v1`; historical `v1`/`v2`/`v3`; v3
  attributed to TASK-026 FIX-2 as superseded by v4.
- `docs/technical-debt.md`: the stale-version entry is marked CLOSED by TASK-033.
- `docs/decisions.md` and earlier task records are historical and were left unchanged.

**Commands and actual results** (repository root, system JDK 21 and PowerShell 7, each
command alone):
- `git diff --check`: clean. Diff: 4 files, 25 insertions, 21 deletions.
- `.\tools\verify-all.ps1` on the clean tree at `0ed9cbf`: exit 0, summary PASSED. Stage
  `verify` exit 0: secret-filter 99, packaging 31, Maven 321 tests, 0 failures/errors/skipped,
  OpenAPI 165 schemas / 2201 responses VALID. Stage `ui-e2e` exit 0: 40 tests, 0
  failures/errors/skipped. Logs and `summary.json`:
  `C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261127-190149-98994753`, copied to
  `target\verify-all-0ed9cbf` (Git-ignored).

**Acceptance.** Criterion 1 and 2 implemented as scoped. No application code changed, no
paid request made.

**Gaps.** The trigger change cannot be exercised locally: that a task-branch push starts no
standalone run, and that a PR starts both jobs, is verified only after the PR is opened (GitHub CLI
evidence at publication). Nothing pushed.

## Review and architect decision

Independent review passed on 2026-11-27 at
`8b704391c4d8a7a9914e370c0596465c87e2ce53`. Report: `.reviews/TASK-033-review.md`.
The reviewer confirmed the push filter, preserved jobs and settings, and the
owner-approved completion plan. Two targeted tests passed, and both full local
gates were corroborated from logs at `0ed9cbf9d427b56de27fd7b42ba58a90386a12d9`.

Architect decision: accepted for the approved scope. The guide versions match
the current behavior. GitHub-hosted trigger behavior remains a publication check:
no standalone branch push run, both jobs on the PR, and both jobs on the merge SHA.
