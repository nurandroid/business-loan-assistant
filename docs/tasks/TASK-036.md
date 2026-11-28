# TASK-036 — Version the V12 fact-dialogue provider response

**Closed.** The owner approved publication of
`36495594cfcdf749d435918d0ea88878e885654b` on 2026-11-28.
[PR #16](https://github.com/nurandroid/business-loan-assistant/pull/16) merged at
`2476fdebd79088d8ace396c7b1062cfbec603881`. Both `verify` and `ui-e2e` passed
in [PR CI](https://github.com/nurandroid/business-loan-assistant/actions/runs/46156927380)
and [merge-SHA CI on main](https://github.com/nurandroid/business-loan-assistant/actions/runs/46157454577),
confirmed through GitHub CLI. Live v5/v2 evaluation is a separate task.
Complexity M, medium risk. Branch `task/036-v12-model-response-schema`.
The implementation was based on `47fa5153cc5ae2fa99722d36b130ffc1488ebf6c`.
The branch includes that merge commit and `82568764c91af1a08084fb63ae645688cfc783e1`,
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

Executor: Claude (2026-11-28). Branch base for review `47fa5153cc5ae2fa99722d36b130ffc1488ebf6c`
(verified `origin/main`, carried into the branch by merge `e82bdf5`). Implementation commit
`f72ad2d0caff90946017e1f0474535ecabef8e9a`; the report commit that follows changes only this file.

**Design.** The server chooses the provider contract per operation, from the existing topic-column
boundary (`topicStorageAvailable()`, the pre-V12 compatibility boundary), before the provider call:
`FactDialogueContract.FACTS_ONLY` (V12 and later: instruction v5, schema v2, format `fact_dialogue_v2`)
or `QUESTION_AND_READINESS` (before V12: unchanged v4/v1, `fact_dialogue_v1`). It travels in
`FactDialogueInput` (`@JsonIgnore`, never sent to the provider). A five-argument constructor keeps the
pre-V12 contract as the default for callers that state none.

**Changed files** (`f72ad2d`):
- New `FactDialogueContract`; `fact-dialogue-schema-v2.json` (v1 without `question` and `sufficient`; the
  `facts` subtree, `$defs`, capacity envelope and `anyOf null` branch are identical to v1) and
  `fact-dialogue-instruction-v5.txt` (v4 evidence, absence, citation, UNKNOWN/NONE and repayment-source
  rules; the question, `sufficient` and five-round wording replaced by "facts only, never add question or
  sufficient"; the dialogue-progress paragraph rewritten for updating facts from the whole history). v1-v4
  files untouched.
- `OpenAiFactDialogueAdapter`: two `OpenAiExtractionCall`s (one per contract); `process` selects by the input.
  `INSTRUCTION_VERSION`/`SCHEMA_VERSION` keep naming the pre-V12 pair.
- `FactDialogueResponseValidator`: under `FACTS_ONLY` the `result` must have exactly `facts`; the question,
  readiness and round-limit checks are skipped, everything else (fact/evidence/provenance/size/diagnostics,
  validation order) is unchanged. `FactDialogueResult.validated` builds a facts-only wire for `FACTS_ONLY`,
  so a replacement adapter's question or readiness is ignored; trusted-link checks apply to both contracts.
- `FactAdvanceService`: picks the contract in `prepare`, records `instruction_version`/`schema_version` from
  it (REAL; DEMO stays `v1`/`v1`), and plans questions from `input.contract()` instead of re-querying.
- `DemoFactDialogueAdapter`: validates its pre-V12-shaped fixtures against the old contract view, so DEMO
  scenarios are unchanged.
- Docs: `docs/ai/integration.md`, `docs/demo-web.md`, `docs/decisions.md` (TASK-036 entry),
  `docs/requirements-evidence.md` (follow-up item 2), `docs/technical-debt.md` (S12-DIALOGUE-RULE stays
  open). The outdated Selenium acceptance note the owner approved for removal ("pending acceptance") was
  already removed by the architect in `34754f1`; nothing further to remove.

**Tests.**
- `OpenAiFactDialogueAdapterTest` (+4, 26 total): v5/v2 request (format name, strict schema equals the v2
  resource, schema differs from v1 only by dropping the two fields, instruction bytes, input carries no
  `contract` field) and the unchanged pre-V12 request; legacy extra fields, missing/extra/malformed facts,
  invalid evidence and provenance rejected with exact reasons and safe exceptions (v5/v2 metadata, one send);
  capacity response keeps its meaning; no question/readiness/round-limit rule applies (fifth-round evidence
  accepted); revalidation follows the input contract and still enforces trusted links. v4 file hash pinned.
- `S12OfflineDialogueRegressionTest` (3): production adapter on the stub over HTTP on V12: planner asks each topic
  once in order and ends in the summary on facts-only responses; UNKNOWN vs NONE saved with v5/v2; on a
  five-answer compatibility history a legacy-shaped response (question, readiness) is `FAILED/INVALID_RESPONSE`
  with the single event `reason=SHAPE`, no leak, progress saved, and a facts-only response then ends in the
  summary with no sixth question (replaces the TASK-032 fifth-round case, which cannot occur on V12).
- `FactDialogueContractUpgradeTest` (new, 1): one database. At V11 the old contract is sent and recorded
  (v4/v1, provider question published); after the V12 upgrade the saved operation, its result and its exact
  replay are unchanged (no provider call for the replay), and the next advance sends v5/v2, records v5/v2 and
  presents the summary (migrated legacy question).
- `FactDialogueRaceIntegrationTest`/`FactDialogueHttpIntegrationTest`: REAL records v5/v2 (reservation through
  finalization); former dialogue-rule HTTP cases replaced by "model question/readiness is ignored, planner decides",
  and a still-reachable reason (`FACT_STATE`) for the privacy, single-event and replay assertions.
  `AnalysisHttpIntegrationTest` (also run by `FactCorrectionHttpIntegrationTest`): the "no other purpose carries
  schema v2" assertion now excludes operations of a dialogue attempt.
- Reused, unchanged: the planner tests, replay/duplicate-send/expiry/accounting tests, UNKNOWN/NONE cases.

**Commands and actual results** (repository root, system JDK 21.0.13.1 and PowerShell 7, each command alone):
- Focused: the six classes above, 80 tests, 0 failures/errors/skipped. An earlier full run exposed the DEMO
  adapter and four stale tests; all fixed in the final tree.
- `git diff --check`: clean.
- `.\tools\verify-all.ps1` on the clean tree at `f72ad2d`: exit 0, summary PASSED. Stage `verify` exit 0:
  secret-filter 99, packaging 31, Maven 326 tests, 0 failures/errors/skipped, OpenAPI 165 schemas / 2201
  responses VALID. Stage `ui-e2e` exit 0: 41 tests, 0 failures/errors/skipped. Logs and `summary.json`:
  `C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261128-170917-60d92bad`, copied to
  `target\verify-all-f72ad2d` (Git-ignored).

**Scope review package.** `C:\Users\Gulfira\AppData\Local\Temp\bla-review\TASK-036\REVIEW.txt`, built with
`tools/package-review.ps1 -Format Text` (secret-filtered, written outside the repository): base
`47fa5153cc5ae2fa99722d36b130ffc1488ebf6c`, head `f72ad2d0caff90946017e1f0474535ecabef8e9a`, so it includes
the carried TASK-035 closeout; "complete for changed files: True"; SHA-256
`f316f18f597e9f39b49be85a2d5daca3697f6abde2015e3657c4e311ef66f4f2`. Context files added: `ClarificationPlanner`,
`DialogueValidationReason`, `OpenAiExtractionCall`. Verification report used by the script:
`...\bla-review\TASK-036\verification.md`. The owner sends it.

**Acceptance.** (1) A stub verifies schema v2 and instruction v5 on V12; a valid reply omits both fields;
legacy extra fields, malformed facts and invalid evidence are rejected safely; capacity unchanged. (2) Request,
validator and persisted operation use the matching contract, versions checked from reservation through finalization
and failure; the upgrade test covers V11 then V12 with saved operations and exact replay unchanged. (3) Topic order,
once per topic, summary after exhaustion, UNKNOWN vs NONE, invalid responses preserve progress, replay no duplicate
sends/rounds: covered by the S12/race/planner tests above. (4) `git diff --check` and `verify-all` pass on the final
implementation. No paid request was made.

**Deviations and gaps.** DEMO fixtures are validated against the old contract view (they are pre-V12-shaped by
design). The pre-V12 path is exercised by the upgrade test and the adapter tests, not by a separate large suite. Live
compliance of the model with v5/v2 is not verified (separate owner-approved stage). `S12-DIALOGUE-RULE` stays open.
Nothing pushed.

### Executor report, correction round (2026-11-28)

Corrected implementation commit `de3558e6fff0377aa5bf2d8c7b630f7f006a7c9c` (from `cb9a45f`); the report
commit that follows changes only this file.

- **P2 transport bounds.** `OpenAiExtractionCall.boundedFormat()` now names `fact_dialogue_v1`, `fact_dialogue_v2` and
  `credit_analysis_v1` explicitly, so the 1 MiB serialized request and 2 MiB raw HTTP response checks run for both
  dialogue contracts. `requestAndRawResponseLimitsApplyToBothProviderContracts` (replaces the v1-only request-limit test):
  for each contract an oversized serialized request never reaches the loopback server (`capacity exceeded`, sends 1,
  contract schema version in the metadata), an oversized raw response (2 MiB + 1 byte of padding before a valid body) is
  rejected in the network interceptor before SDK decoding with exactly one request and no retry, and a normal response is
  still decoded. Pre-V12 behavior, retry and accounting paths are untouched. I did not revert the production line to watch
  the new test fail; the V2 case follows from the old two-name check.
- **P3 guides.** `docs/demo-web.md`: the section is now "Ending the clarification and the saved `sufficient` flag": on V12 the
  server ends the clarification when eligible topics are exhausted or at five answers; the summary may keep UNKNOWN and an
  unresolved CONFLICT with saved `sufficient=false` while the attempt is `SUMMARY_READY`; the provider readiness rule is
  scoped to pre-V12; REAL version history stays in `docs/ai/integration.md`. `docs/requirements-evidence.md`: every v4/v1
  live observation names its real version (v4/v1 before V12, v1–v3 for the pilot) and states that v5/v2 is stub-only.
- **Scope cleanup (Gemini).** Removed the unused `OpenAiFactDialogueAdapter.INSTRUCTION_VERSION`/`SCHEMA_VERSION`; one shared
  `OpenAiBusinessFactsExtractorTest.factsOnlyResponse()` fixture (S12, upgrade and adapter tests) and one `input(rounds, contract)`
  helper replace the copies; the transport lifecycle and the adapter structure are unchanged.
- **Process note.** One edit during this round (replacing three `emptyWire()` calls in `S12OfflineDialogueRegressionTest`) was
  made with `sed -i` instead of the Edit tool, against the repository rule. The content is a plain rename and is in the commit.
- **Results** (repository root, each command alone): focused 7 classes, 67 tests, 0 failures/errors/skipped;
  `git diff --check` clean; `.\tools\verify-all.ps1` on the clean tree at `de3558e`: exit 0, PASSED; `verify` exit 0 (secret-filter
  99, packaging 31, Maven 326 tests, OpenAPI 165 schemas / 2201 responses VALID); `ui-e2e` exit 0 (41 tests); 0 failures/errors/skipped.
  Logs and `summary.json`: `C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261128-182343-0efe7883`, copied to
  `target\verify-all-de3558e` (Git-ignored).
- **Refreshed package.** `C:\Users\Gulfira\AppData\Local\Temp\bla-review\TASK-036\round2\REVIEW.txt`, secret-filtered
  (`-Format Text`), base `47fa5153cc5ae2fa99722d36b130ffc1488ebf6c`, head `de3558e6fff0377aa5bf2d8c7b630f7f006a7c9c`
  (includes the carried TASK-035 closeout), "complete for changed files: True", SHA-256
  `1e072a4ec911feb547bd9c9d455f63bd6a5fa6dec790cb240953845b2c8b3ac1`. It contains the verification summary
  (`...\round2\verification.md`). It is built at the implementation HEAD, so it does not contain this report commit.
  No paid or live provider request was made; nothing pushed.

## Review and architect decision

**Changes requested.** Primary review of
`095f11755c2ad2a46d7152281e9d634093cff84f`, report
[`.reviews/TASK-036-review.md`](../../.reviews/TASK-036-review.md). The reviewer
ran `git diff --check` and 60 focused tests successfully, and inspected the
executor's full-gate logs at `f72ad2d0caff90946017e1f0474535ecabef8e9a`.
Provider checks used loopback stubs.

- Restore the 1 MiB serialized HTTP request and 2 MiB raw HTTP response bounds
  for `fact_dialogue_v2`. Prove both on the V12 path with local transport tests.
- Correct the DEMO guide: V12 may reach `SUMMARY_READY` after eligible topics
  are exhausted even with `CONFLICT` and saved `sufficient=false`. Scope the
  provider readiness rule to pre-V12. Keep REAL version history in the AI
  integration guide and label v4/v1 observations in the evidence table as
  historical for V12.
- Gemini's scope review independently flagged the missing bounds and suggested
  targeted cleanup of legacy version aliases, duplicated test fixtures and
  assertions. Apply local simplifications that retain distinct behavioral
  coverage. Keep the existing transport lifecycle and avoid a broader adapter
  refactor. The Selenium edit was limited to the obsolete acceptance marker as
  approved. The executor report was added after the HEAD used for the Gemini
  package. Gemini reported an incomplete attachment and did not verify the
  gate output.

The executor must rerun the required gates on the corrected implementation and
return the exact SHA, results and log references, and the refreshed filtered
`REVIEW.txt` path for both repeat reviews. Include the verification summary in
the package and record its exact range and any review limits.

### Repeat reviews and architect acceptance (2026-11-28)

- **Primary review: PASS** at `5e02efb4045aeb9de475f4d3156ba6dd335c7965`.
  P2 and P3 are closed, with no new findings. The reviewer reproduced the
  transport regression for both contracts with a loopback stub and ran
  `git diff --check`. The reviewer inspected the executor's successful
  `verify` and `ui-e2e` logs from clean `de3558e6fff0377aa5bf2d8c7b630f7f006a7c9c`.
  Only the TASK executor report changed between those SHAs. Report:
  [`.reviews/TASK-036-review.md`](../../.reviews/TASK-036-review.md).
- **Gemini scope review: no excess complexity or new findings.** The
  round-two package covered `47fa5153cc5ae2fa99722d36b130ffc1488ebf6c` through
  `de3558e6fff0377aa5bf2d8c7b630f7f006a7c9c`. Gemini reviewed the complete diff
  and confirmed that the test cleanup preserved distinct behavioral coverage.
  The attachment truncated part of the full-source sections and the
  verification summary. Gate evidence was checked locally by the primary
  reviewer. The package path and hash are in the correction-round report above.
- **Architect decision: accepted.** The V12 transport limits, DEMO stopping
  rule and scope findings are resolved. The executor disclosed the edit-tool
  deviation, and the affected test change was included in the reviewed diff.
  Live model behavior with v5/v2 still requires the separate approved evaluation.
  The owner subsequently approved the exact publication HEAD recorded above.
