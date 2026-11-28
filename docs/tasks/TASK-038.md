# TASK-038 — Clarify conflict resolution and retain rejected evaluation output

**Owner-approved and ready for implementation.** Approved on 2026-11-28.
Complexity M, medium risk. Branch `task/038-v6-dialogue-corrections`, based on
published `origin/main` at `2476fdebd79088d8ace396c7b1062cfbec603881`.

## Instruction v6

- Version the V12 REAL instruction to v6. Keep provider schema v2 and version
  metadata consistent throughout the operation. Preserve pre-V12 v4/v1,
  Java topic selection, historical results and the public contract.
- Resolve a conflict only when an accepted answer explicitly identifies the
  correct value for the same fact and period and disavows the conflicting claim.
  For S03, retain the verbatim answer as active evidence for `KNOWN` RUB 650,000
  monthly revenue for June. The superseded claim remains in the original
  description and saved operation history. An ambiguous answer, additional
  value without a correction, or different period leaves the existing conflict.
- For S07, inability to choose between two existing claims retains `CONFLICT`
  with both original verbatim citations. It adds no numerical claim. For every
  fact, quote an exact contiguous substring from the correct source or answer.
  Preserve meaningful spelling, punctuation, period and qualifications. Use
  an empty candidate list for an UNKNOWN fact with no relevant quotation.
  Keep strict citation membership in the existing validator.

## Evaluation-only capture

- Provide explicit opt-in in the isolated REAL evaluation environment with
  fictional data and a dedicated local evaluation-output directory outside Git.
  Configure the destination on the server at startup. Default to disabled
  and keep it disabled in ordinary REAL, DEMO and normal CI.
- At the dialogue validator boundary, save the original model output text
  passed to validation when it returns `INVALID_RESPONSE`. Preserve it without
  reformatting and correlate it with the attempt, round and safe reason code.
  Successful responses are not captured. Write only bounded output, at most
  the existing raw response size limit. Use unique filenames derived from
  trusted metadata and a restricted host directory or evaluation-only mount.
- Exclude full HTTP bodies, headers, request payloads, provider errors and
  credentials from capture. Keep artifacts out of the database, public API,
  application logs, Git, review packages and published materials. If the file
  cannot be written, preserve the original failure, accounting and stop
  behavior. Any capture diagnostic contains safe metadata only.
- The scope is dialogue output that reaches Java validation. Provider errors,
  transport failures, oversize HTTP bodies and responses rejected before
  output text reaches the validator remain outside capture. Past discarded
  responses cannot be recovered through this change.

## Acceptance and verification

1. With local stubs and frozen S03/S07 inputs, verify the v6/v2 wire request
   and operation metadata, the expected state transitions for explicit
   correction and unresolved conflict, and unchanged pre-V12 selection.
   These offline checks verify application behavior with supplied responses.
2. Verify exact citation acceptance and rejection of near-matches and exact
   citations tied to the wrong answer. With capture enabled, a rejected
   fictional response is saved exactly and can be correlated to its failure.
   With capture disabled, the same failure creates no artifact. Verify
   successful responses produce no artifact and write failure leaves the same
   result, send count and accounting. Check that the test payload is absent
   from the API and logs.
3. Run `git diff --check` and `.\tools\verify-all.ps1` on the final implementation
   with no paid calls. Obtain independent exact-SHA review in a separate
   Codex GPT-6.2 Sol High session. Report in `.reviews/TASK-038-review.md`.
   The primary review includes scope and retention guardrails. Skip a separate
   external scope review because the change is limited to one instruction
   revision and one opt-in validation boundary.
4. After architect acceptance and owner authorization of the exact HEAD, the
   executor publishes through one PR and verifies both CI jobs on the PR and
   merge SHA. Live confirmation is part of the separately approved TASK-037
   continuation, on the published runtime after both main jobs pass.

## Executor report

**Changed files.** `fact-dialogue-instruction-v6.txt` (new; v5 kept as history);
`FactDialogueContract` (FACTS_ONLY → v6/v2); `DialogueOutputCapture` (new);
`FactDialogueResponseValidator`, `OpenAiFactDialogueAdapter`,
`AiExtractionConfiguration` (opt-in `loan.ai.evaluation-output.enabled` and
`.directory`, REAL only, default off); new `DialogueConflictAndCaptureTest`;
v5→v6 expectations in four existing tests; `docs/ai/integration.md`,
`docs/demo-web.md`, `docs/decisions.md`.

**Results (no paid calls).**
- Focused tests (`DialogueConflictAndCaptureTest`, `OpenAiFactDialogueAdapterTest`,
  `S12OfflineDialogueRegressionTest`): passed.
- `git diff --check`: clean.
- `.\tools\verify-all.ps1`, run 1: `verify` PASSED (336 tests, 0 failures/errors/skips);
  `ui-e2e` FAILED: 42 run, 0 failures, 4 errors, all `UnreachableBrowser`
  (the Selenium container died mid-run; no assertion failed).
- Run 2: not executed (Docker Desktop stopped; `verify` failed to start, `ui-e2e` NOT_RUN).
- Run 3, after Docker was restored, on implementation commit
  `6d4fcaa05350710ea6a5084cf1b67353c0e41aaa`: `verify-all` PASSED.
  `verify` 336 tests, 0 failures/errors/skips; `ui-e2e` 41 tests, 0 failures/errors/skips.
  Logs: `%TEMP%\bla-verify-all\20261128-214236-c74e8882`. No UI file was changed.

**Final HEAD.** The implementation tree is `6d4fcaa`; the final HEAD is the commit
that records this report (see the handoff line).

**Deviations/gaps.** Live v6 behavior is not verified (TASK-037 continuation).
No REVIEW.txt (not requested for this task).

## Review and architect decision

Pending independent review.
