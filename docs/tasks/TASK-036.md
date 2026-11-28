# TASK-036 — Version the V12 fact-dialogue provider response

**Owner-approved and ready for implementation.** Approved on 2026-11-28.
Complexity M, medium risk. Branch `task/036-v12-model-response-schema`.
Last recorded verified `origin/main` is `47fa5153cc5ae2fa99722d36b130ffc1488ebf6c`.
The branch includes this merge commit and `82568764c91af1a08084fb63ae645688cfc783e1`,
which carries the TASK-035 closeout into the same PR. The owner also approved
removing the outdated Selenium acceptance note in [technical debt](../technical-debt.md).

## Scope

- Version the provider response schema and matching instruction for REAL fact
  collection on databases at V12 or later. A successful `result` contains only
  `facts` with evidence. Preserve the capacity response, `capacityExceeded: true`
  with `result: null`. Keep strict shape, evidence and provenance checks, size
  limits and bounded diagnostics.
- Keep Java in charge of question selection, fixed wording and the transition
  to the summary. Ask the first eligible unasked topic in the existing order:
  monthly revenue, operating expenses, payments on existing obligations,
  repayment source. Each topic may be asked once per attempt. When eligible
  topics are exhausted, present the summary even if facts remain unresolved.
- Use the existing pre-V12 compatibility boundary and keep the old provider
  schema, instruction and question/readiness behavior on that path. Reuse the
  existing request, validation and persistence logic where practical. Keep the
  public REST contract, historical records, replay semantics, DEMO scenarios,
  credit analysis, provider model, limits and accounting behavior unchanged.
- Update the AI integration guide and evidence references affected by the
  change. Keep paid evaluation, backup/recovery and final demonstration in
  their separately approved stages. Preserve the DEMO and pilot environments,
  data and existing `UNKNOWN` cost reservations. Leave `S12-DIALOGUE-RULE` open
  pending evidence about its original cause.

## Acceptance criteria and verification

1. A local provider stub verifies that the V12 REAL request selects the new
   strict schema and matching instruction. A valid reply omits `question` and
   `sufficient`. Replies with legacy extra fields, malformed facts or invalid
   evidence are rejected safely. The capacity response retains its meaning.
2. The request, validator and persisted operation use the matching contract.
   Verify instruction and schema versions from reservation through finalization,
   including failure handling. An upgrade test exercises the old provider contract
   before V12 and the new one after V12. Previously saved operations and exact
   replay remain readable with their original versions.
3. Offline tests cover deterministic topic order, single questions per topic,
   summary after existing eligible topics are exhausted, and the distinction
   between `UNKNOWN` and `NONE`. Verify that invalid responses preserve saved
   progress and that replay preserves history without duplicate sends or rounds.
   Reuse existing regression coverage and add cases for the new contract where
   the existing tests leave gaps.
4. From the repository root, run `git diff --check` and the mandatory
   `tools/verify-all.ps1` on the final implementation. Record the exact tree,
   commands, results and log paths. A local stub provides offline evidence.
   Live provider acceptance and semantic evaluation belong to a follow-up task
   with separate owner approval of scope, model, budget and stop conditions.

## Independent review and publication

- Primary review: separate Codex GPT-6.2 Sol session, High reasoning, reviewing
  the exact final implementation HEAD. Report `.reviews/TASK-036-review.md`.
- Scope review: Gemini Hydrogen, High reasoning, via the owner. The executor
  generates a secret-filtered `REVIEW.txt` outside the repository with
  `tools/package-review.ps1 -Format Text` and records its path in the report.
  The approved diff range is from the verified `origin/main` base of TASK-036
  through the exact final implementation HEAD, including the carried TASK-035
  closeout. Record both SHAs. The owner sends the package. Review unnecessary
  duplication, abstractions, dependencies, tests and missed reuse.
- The architect records the review outcome and acceptance in a separate TASK
  commit, then presents the publication HEAD and the diff since review to the
  owner. Apply the review rules in [AGENTS.md](../../AGENTS.md). After the owner
  approves the exact publication HEAD, the executor pushes the branch and
  opens one PR. The executor uses `gh pr checks <PR> --watch` to confirm both
  `verify` and `ui-e2e`, stops and reports if PR CI fails, otherwise merges with
  an ordinary merge commit and uses `gh run watch <run-id>` to verify both
  jobs on the exact merge SHA in `main`. The executor reports the PR, merge
  SHA and CI evidence together.

## Executor report

Pending implementation.

## Review and architect decision

Pending independent reviews.
