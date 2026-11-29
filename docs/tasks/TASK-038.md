# TASK-038 — Clarify conflict resolution and retain rejected evaluation output

**Closed on 2026-11-29.** The owner approved publication of
`01bd674c09da4dc7f679c3c1626d346be40e3f27`.
[PR #17](https://github.com/nurandroid/business-loan-assistant/pull/17) merged at
`96cf6a8c09dd0c8c454a6e0c436f3c2e21703d9f`. GitHub CLI confirmed that
`verify` and `ui-e2e` passed in
[PR CI](https://github.com/nurandroid/business-loan-assistant/actions/runs/46244991000)
and [merge-SHA CI on main](https://github.com/nurandroid/business-loan-assistant/actions/runs/46245489413).
The owner approved implementation on 2026-11-28.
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

**Changes requested (2026-11-29).** Independent primary review of
`d5335ac1bc65b73d71868012a213eea0f167a3bf`, report
[`.reviews/TASK-038-review.md`](../../.reviews/TASK-038-review.md).
The reviewer ran `git diff --check` and 57 focused tests successfully and
inspected the full-gate logs from `6d4fcaa05350710ea6a5084cf1b67353c0e41aaa`
(336 verify tests and 41 browser tests). All provider checks used local stubs.

- **P2 — capture coverage.** Capture the explicit capacity envelope and
  validator-level oversized text when the HTTP body passed the transport
  bound. Apply the agreed byte bound for capture. Preserve the original
  `INVALID_RESPONSE` reason, including `CAPACITY` and `TEXT_BOUNDS`, and
  distinguish these tests from oversize HTTP rejection before validation.
- **P2 — output destination.** Resolve the actual output location before
  validating Git ancestry and writing. Reject destinations inside a checkout,
  including paths reached through symlinks or junctions. Cover a linked
  destination in an isolated test directory and document the restricted
  directory or mount required for evaluation.
- **P2 — S07 instruction.** State explicitly that inability to choose between
  two existing incompatible claims preserves `CONFLICT` and both original
  citations. Scope the inability-to-answer `UNKNOWN` rule to missing
  information without an existing conflict.
- **P3 — frozen evidence.** Use the frozen S03 and S07V12 descriptions and
  answers. Drive the real service through initial and post-answer operations
  using loopback responses. Verify persisted transitions, citations and
  preceding operation history, including the S07 revenue answer before the
  expense answer. Verify the public failure and durable accounting when
  enabled capture cannot write.

Rerun the focused regressions and full local gates on the corrected
implementation. Return the exact HEAD, check results and log paths for
independent repeat review. TASK-037 remains paused pending publication and
green merge-SHA CI.

## Executor report — correction round

Corrected implementation commit `50d7b225c34f1654c097499af312a2ff8f3717e8`
(based on `334d00fc81d18d119ea60061bb78b9851347105b`). Local stubs only; no paid calls.

- **Capture coverage.** `FactDialogueResponseValidator` now captures the `CAPACITY`
  envelope as well as every `Rejected` reason; the original kind and reason are
  unchanged. The bound is the UTF-8 size of the text, at most 2,097,152 bytes (the
  raw response limit), so `TEXT_BOUNDS` text above 262,144 units that fits the bound is
  saved. Tests: capacity envelope and `TEXT_BOUNDS` captured through the adapter; text
  above the byte bound (ASCII and multi-byte) and an HTTP body above 2 MiB create no
  artifact.
- **Destination.** `DialogueOutputCapture.enabled` resolves `toRealPath()` before the
  Git-ancestry, directory and writability checks and keeps the real path; each write
  re-resolves and refuses a changed destination. A symlink or junction into a
  checkout is refused (test creates a symlink, else an NTFS junction, in an isolated
  temp directory); a link to a directory outside Git is accepted.
- **Instruction v6** (still unpublished, edited in place): the inability rule applies
  only to genuinely missing information; with two incompatible claims already present,
  "cannot say which is right / keep both" keeps `CONFLICT` with both original
  citations and adds no candidate.
- **Frozen inputs.** `src/test/resources/task038/frozen-scenarios.json` holds S03 and
  S07V12 copied unchanged from the TASK-037 frozen file (CI has no evaluation-output
  folder). `FrozenScenarioDialogueIntegrationTest` drives the real HTTP service and
  production adapter with loopback responses: S03 (CONFLICT, one revenue question,
  explicit answer, KNOWN 650000 citing the answer; first operation unchanged), S07V12
  (four topics asked once in order, revenue answer before the expense answer, five
  operations, expense CONFLICT with both original citations, no USER_ANSWER
  candidate), and an enabled-capture write failure compared with a successful write:
  same public failure, `ai_extractions` row (status, error code, sends, accounting,
  reservation) and `ai_provider_sends` ledger; payload absent from API and logs.
- **Results.** `git diff --check` clean. Focused run (conflict/capture, frozen
  integration, adapter, S12, upgrade, race tests) passed. `.\tools\verify-all.ps1`
  PASSED on this tree: `verify` 342 tests, `ui-e2e` 41 tests, zero failures, errors
  or skips. Logs: `C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261129-095355-828e810d`
  (`verify.log`, `ui-e2e.log`, `summary.json`).
- **Gaps.** Live v6 behavior remains unverified (TASK-037 continuation).

### Repeat review and architect decision (2026-11-29)

**Changes requested** on `dcdfc0cbf609bcadc62b4cf608179fe95f424a4b`.
The [independent repeat review](../../.reviews/TASK-038-review.md) closed
the four original findings and reported two remaining issues.

- **P2 — preserve rejected text losslessly.** The SDK can expose a Java string
  with an unpaired UTF-16 code unit. Capture currently replaces it with `?`
  during UTF-8 encoding. Keep the existing UTF-8 artifact for representable
  text. For unpaired code units, use a reversible, clearly identified encoding
  if it fits the existing byte cap. If exact retention fails, treat it as a
  capture failure and produce no altered artifact. Preserve the original
  validation reason, send count and accounting. Add a synthetic SDK or loopback
  regression that compares the recovered UTF-16 code units with the original,
  and verifies the byte bound and absence of partial or altered output.
- **P3 — document the destination.** Next to the opt-in settings in
  `docs/decisions.md`, require an access-restricted host directory or
  dedicated evaluation mount outside Git for the isolated fictional REAL run.

The reviewer ran `git diff --check` and 63 focused tests. The executor's
correction-round logs describe a dirty tree at `334d00f`, so the reviewer
reran the full gate on clean `dcdfc0c`. Both stages passed: 342 verify tests
and 41 browser tests. Logs: `%TEMP%\bla-verify-all\20261129-101238-aeb2fddf`.
All provider checks were offline. Rerun the focused regressions and both
gates on the next clean implementation commit. Return the exact HEAD and
log references for independent review. TASK-037 remains paused.

## Executor report — repeat-review correction

Corrected implementation commit `a1b1d490332d9925ea4d78f3d4f1903b7a8cbffc`
(based on `4732c836c99d02d47a11dd313128ba7b7583f95c`). Local stubs only; no paid calls.

- **P2 — unpaired UTF-16.** `DialogueOutputCapture` saves well-formed text as UTF-8
  `*.txt`. Text with an unpaired surrogate is saved as raw UTF-16LE code units in a
  separately named `*.utf16le.bin` file (reversible, within the 2 MiB cap measured on
  the written bytes). No altered artifact is ever written. Regression
  (`FrozenScenarioDialogueIntegrationTest`): a loopback SDK response whose output text
  ends in U+D800 reaches the validator, is rejected as `INVALID_RESPONSE`/`JSON_SYNTAX`,
  sends=1, with `ai_extractions` accounting and `ai_provider_sends` ledger equal to an
  ordinary rejected run, and the recovered code units equal the input.
- **P3 — operating condition.** `docs/decisions.md` (next to the opt-in settings) and a
  comment in `AiExtractionConfiguration` state that capture is for the isolated
  fictional REAL evaluation with an access-restricted host directory or dedicated
  evaluation mount outside Git; the application checks location and writability only.
- **Results.** `git diff --check` clean; focused regressions passed;
  `.\tools\verify-all.ps1` PASSED on the clean implementation commit: `verify` 344
  tests, `ui-e2e` 41 tests, zero failures, errors or skips. Logs:
  `C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261129-105005-b34501b0`
  (`verify.log`, `ui-e2e.log`, `summary.json`).
- **Gaps.** Live v6 behavior remains unverified (TASK-037 continuation).

### Review of the second correction and architect decision (2026-11-29)

**Changes requested** on `210e6ed9a11acd5395c2946f24924e436bd5b668`.
The [independent review](../../.reviews/TASK-038-review.md) confirmed lossless
recovery of the unpaired code unit and the restricted-directory requirement.
The architect keeps the remaining correction within the capture boundary
and its operating documentation.

- **P2 — publish complete artifacts only.** Write and close a temporary
  file in the validated destination directory before atomically renaming it
  to the final capture name. If writing or atomic publication fails, the
  final name must not appear. Attempt temporary-file cleanup and preserve
  the original validation failure, send count and accounting. Test failure
  after some bytes have been written and verify that no final artifact exists.
- **P3 — document one byte cap for both formats.** Describe UTF-8 `*.txt`
  and raw UTF-16LE code units `*.utf16le.bin` together. Apply the common cap
  of 2,097,152 written bytes per artifact to either format.

The reviewer reproduced `git diff --check` and 18 focused tests and inspected
the executor's successful gates on clean `a1b1d490332d9925ea4d78f3d4f1903b7a8cbffc`
(344 verify tests and 41 browser tests). The intervening commit contains only
the executor report. All provider checks used local stubs. Run focused checks
and both full local gates on the corrected implementation and return its
exact HEAD and log references for repeat review. TASK-037 remains paused.

## Executor report — atomic capture write

Corrected implementation commit `4af9ce4c3725cf039bc7463aa7dc5718fba5ed56`
(based on `bc5c242c39235f335f1a9187483a514f11b0c77e`). Local stubs only; no paid calls.

- **P2 — atomic write.** `DialogueOutputCapture` writes and closes a temporary
  `.capture-*.tmp` file in the validated real directory, then renames it atomically to
  the final name. On a write or rename failure it removes the temporary file (best
  effort), leaves no final artifact, logs only safe metadata and keeps the original
  validation failure. Regression `interruptedWriteLeavesNoFinalArtifactOrTemporaryFile`
  fails after half the bytes are written: same reason as an uncaptured run,
  sends=1, no final or temporary file, payload absent from the exception. The earlier
  integration test still compares public failure, `ai_extractions` and the send ledger
  for a failed write.
- **P3 — formats.** `docs/decisions.md` documents UTF-8 `*.txt` and raw UTF-16LE
  `*.utf16le.bin` together with the 2,097,152-byte per-file cap on written bytes in
  either format; a regression covers the cap for the raw format (over the cap: no
  file; just within: exactly 2 bytes per code unit).
- **Results.** `git diff --check` clean; focused regressions passed;
  `.\tools\verify-all.ps1` PASSED on the clean implementation commit: `verify` 347
  tests, `ui-e2e` 41 tests, zero failures, errors or skips. Logs:
  `C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261129-111713-a6a7747d`
  (`verify.log`, `ui-e2e.log`, `summary.json`). Live v6 behavior remains unverified
  (TASK-037 continuation).

### Final review and architect acceptance (2026-11-29)

- **Primary review: PASS** on `bb36b038e9595b0106a3cfc738a67acdd553b4eb`.
  The final static review closed P3. The documentation now gives the two
  capture formats and the same 2 MiB limit per file. The preceding review
  at `cf8a5c799188fc3bd53c06e1ab302c8bb24ee6fc` closed P2 and reproduced
  68 focused tests, including interruption after a partial temporary write.
  See [the independent report](../../.reviews/TASK-038-review.md).
- Both full local gates passed on clean implementation
  `4af9ce4c3725cf039bc7463aa7dc5718fba5ed56` (347 verify tests and 41 browser
  tests). The reviewed HEAD adds only the executor report and capture
  documentation relative to that implementation. `git diff --check` passed.
- **Architect decision: accepted.** The offline evidence and final review
  meet the correction and capture criteria. Live v6 behavior remains to be
  checked in TASK-037. The owner subsequently approved the publication HEAD
  recorded above. Both merge-SHA jobs passed.
