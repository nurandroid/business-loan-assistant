# TASK-031 — Distinguish an undetermined repayment source from explicit absence

**Owner-approved and ready for execution.** Complexity S, medium risk.
Branch `task/031-repayment-source-unknown`, based on verified `origin/main` at
`3d9e4ba65a0a1d7659411769c536ce34f51c34b1`.

## Scope and acceptance criteria

Address [TASK-030-S12](../technical-debt.md). Publish a new version of the REAL
dialogue instruction that explicitly maps an undetermined repayment source to
`UNKNOWN` and an explicit statement that no source exists to `NONE`. Use distinct
examples in the instruction. The examples must avoid the S12-A3 wording
“пока не определён”; keep the canonical S12-A3 answer in the evaluation case.
Preserve the previous instruction and record the new version in metadata for new
REAL dialogue operations.

Use a local provider stub to verify that the production REAL adapter sends the
new instruction and records its version. Exercise separate scripted `UNKNOWN`
and `NONE` responses and verify the distinction in the saved operation and public
summary. These checks establish instruction delivery and state handling.

Java semantic classification, dialogue planning, public contracts, migrations,
historical records, and model selection are outside scope. Preserve DEMO, pilot
data, and existing UNKNOWN cost reservations. Live model effectiveness remains
unverified until a separately owner-approved paid run. This task authorizes no
paid provider request.

## Verification and publication

Run focused offline checks, `git diff --check`, and the full `verify-all.ps1`
command. Obtain independent exact-SHA review in a separate Codex GPT-6.2 Sol
session at High reasoning. Save the report to `.reviews/TASK-031-review.md`.
No external review export is required for this S task. Follow the usual exact-HEAD
owner approval, PR checks, ordinary merge, and merge-SHA CI verification.

## Executor report

Pending implementation and verification. Hand off the exact SHA, results or log
references, and report path together.

## Review and architect decision

Pending independent review and architect acceptance.
