# TASK-031 — Distinguish an undetermined repayment source from explicit absence

**Architect accepted for offline scope.** Publication awaits owner approval.
Complexity S, medium risk.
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

Review the `AGENTS.md` process changes as a separate item in the full branch
diff. Commit `c5438697baaf39364c7eb290f738dc0f15e10f7e` adds the executor's
verification command rules on this task branch. The follow-up adds the
Edit/Write-only file-editing rule. Explicitly list both process changes in the
PR description alongside the REAL dialogue instruction change.

Run focused offline checks, `git diff --check`, and the full `verify-all.ps1`
command. Obtain independent exact-SHA review in a separate Codex GPT-6.2 Sol
session at High reasoning. Save the report to `.reviews/TASK-031-review.md`.
No external review export is required for this S task. Follow the usual exact-HEAD
owner approval, PR checks, ordinary merge, and merge-SHA CI verification.

## Executor report

Executor: Claude (2026-11-27). Base `cc1c740` (TASK-031 definition on `3d9e4ba`).
Implementation commit `fd6c9636f2470aebe3969da907fa0680729ba3b2`; the report commit that
follows changes only this file (`git diff fd6c963..HEAD`).

**Changed files** (8 in `fd6c963`):
- `src/main/resources/ai/fact-dialogue-instruction-v4.txt` (new): the whole v3 text plus
  one paragraph. An undetermined or not-yet-chosen repayment source maps to `UNKNOWN`
  (null value, never `NONE`); only an explicit statement that no source exists maps to
  `NONE`. Examples: "Ещё не решил, из чего платить.", "Затрудняюсь назвать источник
  погашения." (UNKNOWN) and "Источника для погашения нет.", "Погашать кредит нечем."
  (NONE). The S12-A3 wording "пока не определён" is not used, and a test asserts it is absent
  from the added text; the canonical S12-A3 answer stays in the evaluation case.
- `OpenAiFactDialogueAdapter.java`: `INSTRUCTION_VERSION` v3 → v4 and the resource name.
  v1–v3 files untouched; v3 is now pinned by SHA-256 `3009EF5B…199F31` in the historical-content test.
- `OpenAiFactDialogueAdapterTest`: v3 wiring test became the v4 test (v4 starts with v3,
  request carries exactly the v4 bytes, version in metadata); version assertions v3 → v4.
- `S12OfflineDialogueRegressionTest`: new test through the public HTTP API, PostgreSQL V12,
  production REAL adapter and the loopback stub. Two scripted runs of the S12 dialogue end
  in `SUMMARY_READY`: the canonical S12-A3 with the provider proposing `UNKNOWN`, and an
  explicit "Источника погашения нет." with `NONE`. Checked in each: all four stub requests
  carry the v4 instruction bytes; the public summary state is `UNKNOWN` / `NONE` with a
  null value; the last operation's `result.facts` equals the summary `facts`; the saved
  `fact_result` state matches; all operations record `v4` (metadata and
  `ai_extractions.instruction_version`). The test raises the isolated test database's
  `ai_budget` limit (the stub reports no usage, so each send keeps its reservation).
- `FactDialogueRaceIntegrationTest`: mock metadata strings v3 → v4.
- Docs: `docs/ai/integration.md`, `docs/demo-web.md` (current version), `docs/decisions.md`
  (new TASK-031 decision with verified and not-verified statements).

No Java semantic classification, planning, contract, migration, model or DEMO change.

**Commands and actual results** (repository root, system JDK 21.0.13.1 and PowerShell 7.7.0,
`JAVA_HOME`/`PATH` as configured):
- Focused: `OpenAiFactDialogueAdapterTest` 22, `S12OfflineDialogueRegressionTest` 2,
  `FactDialogueRaceIntegrationTest` 16 — 40 tests, 0 failures/errors/skipped. (An earlier
  focused run failed with `AI_BUDGET_EXCEEDED` in the new test; fixed by the limit raise above.)
- `git diff --check` clean on the implementation diff.
- `.\tools\verify-all.ps1` on the clean tree `fd6c963`: exit 0, summary PASSED. Stage
  `verify` exit 0: secret-filter 99, packaging 31, Maven 319 tests, 0 failures/errors/skipped,
  OpenAPI 22 self-tests / 165 schemas / 2186 responses VALID. Stage `ui-e2e` exit 0:
  40 tests, 0 failures/errors/skipped. Logs and `summary.json`:
  `C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261127-112115-4a846ba0`, copied to
  `target\verify-all-fd6c963` (Git-ignored).
- An earlier `verify-all` run on the same commit was interrupted by an app restart and is
  not counted.

**Acceptance.** Instruction v4 is published with distinct examples and preserved
predecessors; new REAL dialogue operations send and record `v4`; scripted `UNKNOWN` and
`NONE` stay distinct in the saved operation and the public summary. These checks prove
instruction delivery and state handling only.

**Gaps.** Live model effectiveness is NOT verified: no paid request was made or authorized,
and TASK-030-S12 stays open until a separately approved paid run. The browser replay
flake recorded in the project status did not occur in this run.

## Review and architect decision

Independent review passed for offline scope on 2026-11-27 at
`7b2cee0ab19b0238a604f386a6f65de357c4e923`. See `.reviews/TASK-031-review.md`.
The reviewer reproduced 40 tests with zero skips, corroborated the full local
gates from executor logs, and reviewed both `AGENTS.md` changes separately.

Architect decision: accepted for offline scope. The review confirmed v4
transmission and metadata and distinct persisted `UNKNOWN` and `NONE` outcomes.
The non-blocking version wording in `docs/ai/integration.md` and `docs/demo-web.md`
is deferred for a documentation follow-up. The active REAL pair is v4/v1.
No paid call was made. Live effectiveness and TASK-030-S12 remain open.
