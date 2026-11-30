# TASK-039 — Correct dialogue citation and repayment-source extraction

**Owner-approved and ready for offline implementation on 2026-11-29.**
Complexity M, medium risk. Branch `task/039-dialogue-citation-and-source`,
based on `origin/main` at `086382f63c0fc1f48a661f2700c152483d53f921`.
Carry the TASK-037 closeout records with this branch.

## Executor assignment

1. Inspect the saved, rejected S11Y response referenced in
   [TASK-037](TASK-037.md), its answer history, the active V12 dialogue
   instruction, and the citation check. Explain why a round-2 quotation
   referenced round 1 and why «для семьи, не для бизнеса» became a `KNOWN`
   repayment source. Distinguish what the saved evidence proves about model
   output, instruction, and validation from what remains uncertain.
2. Start with the smallest targeted instruction change for the demonstrated
   issues. Change Java only if an offline reproduction demonstrates a validation
   defect. Preserve rejection of quotations tied to the wrong round and keep
   valid citations accepted. Keep the response schema, Java question order,
   and pre-V12 compatibility. Advance the instruction version if it changes,
   following the existing versioning convention.
3. Use or extend focused offline tests for valid and wrong-round citations
   and for the evidence supporting source classification. The S11Y fixture
   expects `UNKNOWN` before the explicit source answer and `NONE` after it.
   A personal-purpose statement supplies no repayment-source evidence.
   Record what the tests establish about the instruction and application.
   Run the mandatory offline checks, including `git diff --check` and
   `.\tools\verify-all.ps1`.

## Scope and acceptance

- No provider traffic. No changes to the frozen scenarios. S11Y and S12
  remain open for live evaluation.
- Acceptance requires a documented diagnosis of both deviations with limits,
  a minimal correction, passing focused and mandatory offline checks, and
  independent review of the final SHA. The main risk is regression in
  round-bound evidence or repayment-source extraction in other dialogues.
- The executor records changes, exact SHA, commands, actual outcomes and log
  locations, with detailed sanitized evidence outside Git. Send one handoff
  with SHA, result or log references, and the report path. Primary review goes
  in `.reviews/TASK-039-review.md`. External scope review and its package are
  omitted because the change is bounded and primary review can check its scope.
- If the instruction changes, identify whether one or two previously passed
  cases warrant a later live regression check. Consider S07 for citation and
  clarification coverage, and explain the incremental coverage and operation
  count of each proposed case. The architect uses this assessment to propose
  the final live scope and ceiling to the owner after offline completion.

## Executor report

Executor: Claude (2026-11-29). Start HEAD `1bc5bd1efff3fea9cd68ed1afa108c402d3159b4` on `task/039-dialogue-citation-and-source`.
No provider traffic, no stack or container action, no frozen scenario change.

**Diagnosis (saved evidence: `D:\IdeaProject\evaluation-output\task037-s11y-s12\S11Y\` and the captured rejected payload in
`task037-continuation\capture\`).**

1. *Round-2 quote tied to round 1.* The accepted answers were round 1 «Расходы я пока не подсчитывал, назвать их не могу.» and round 2
   «Платежи по кредитам сейчас назвать не могу.». The rejected payload cited the second text for `existingObligationPayments` with
   `origin USER_ANSWER`, `round` 1. `FactDialogueResponseValidator` takes the evidence from `history.get(round-1).answer()` and requires the quote to be
   a substring of it; the round-2 text is not in the round-1 answer, so `CITATION_MEMBERSHIP` is the correct result. **Proven:** the model output was
   wrong and the validator behaved as designed (reproduced offline). **Not proven:** why the model chose round 1. Observations only: v6 already said a
   quote «must name that answer's own round»; the input history entries carry the field `number`, while the instruction spoke of «answer number»; the
   same fact in the previous accepted operation had a SOURCE_TEXT candidate with `round` null. An ambiguous field name is a plausible, untested cause.
2. *«Деньги нужны мне лично для семьи, не для бизнеса.» as a `KNOWN` repayment source.* The sentence states the purpose of the loan. v6 said that
   a revenue or availability quote does not support a repayment source and that an explicit statement of the source or its absence is needed, but it
   did not name loan-purpose statements. In the rejected payload the model set `KNOWN`; in the two preceding accepted operations the same sentence
   was kept as a candidate under `UNKNOWN`, so the state stayed `UNKNOWN` but the citation was of the wrong fact. **Proven:** the payload was rejected for
   the citation, so the `KNOWN` source never reached stored facts; Java would accept such a payload if the quote existed in the text, because it checks
   membership and shape, not meaning (a test now records this). **Not proven:** that the model would repeat this, or that v7 prevents it.

**Correction (minimal).** New `src/main/resources/ai/fact-dialogue-instruction-v7.txt` (v6 and v5 stay as historical files), selected by
`FactDialogueContract.FACTS_ONLY` (`v7`/schema `v2`, schema unchanged). Two additions: the candidate `round` is the `number` of the history entry whose
`answer` contains the quote (the latest answer carries the latest number, no reuse of an earlier candidate's round); a statement of the loan's purpose or
of who needs the money is no evidence for the repayment source, which stays `UNKNOWN`, and must not be cited as its candidate. **Java validation is
unchanged:** wrong-round quotes stay rejected and valid ones accepted. Pre-V12 contract (`v4`/`v1`), question order and the schema are unchanged. Tests
and docs naming `v6` were moved to `v7` (`DialogueConflictAndCaptureTest`, `OpenAiFactDialogueAdapterTest`, `FactDialogueContractUpgradeTest`,
`S12OfflineDialogueRegressionTest`, `FrozenScenarioDialogueIntegrationTest`, `FactDialogueRaceIntegrationTest`; `docs/ai/integration.md`,
`docs/demo-web.md`). New test `s11yRoundTwoAnswerQuoteNeedsRoundTwoAndPurposeIsNamedAsNotASource`: supplied responses establish that a round-2
quote with round 1 is rejected (`CITATION_MEMBERSHIP`), with round 2 accepted, that Java accepts a purpose quote as source (documented limit), and that v7
contains the two rules. They do not establish live model behavior.

**Checks (repository root, no paid traffic, each alone).** Focused: `.\mvnw.cmd -B test` on six dialogue test classes, 69 tests, 0 failures.
`git diff --check` clean. `.\tools\verify-all.ps1`: PASSED, both stages exit 0 (secret-filter 99, packaging 31, Maven 348 tests, OpenAPI 165
schemas valid, UI E2E 41 tests; no failures, errors or skips). Logs: `C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261129-210616-5004b9c3`.
Verified on start HEAD `1bc5bd1…` plus the uncommitted changes of this task; the final SHA is given in the handoff line.

**Later live regression check (assessment for the architect; nothing was run).** The instruction changed, so a live check is warranted.
- **S11Y** (4 dialogue + 1 analysis = 5 operations): the only case that exercises both deviations (round-2 citation and the personal-purpose source)
  and the still-unobserved `NONE`/personal-purpose verdict. Required.
- **S07** (5 + 1 = 6 operations): passed on v6 after a rejection on v5. It adds round-bound citations in rounds 1–4 with an unresolved expense conflict,
  and checks that the added text does not disturb conflict handling. Incremental coverage over S11Y is round 4 and the conflict path; recommended only if the
  budget is not tight, otherwise skip.
- **S12** (4 + 1 = 5 operations) is still open from TASK-037 and unrelated to this change; the architect decides whether it joins the same run.
- The TASK-037 ceiling (26 of 33 operations used, USD 0.092440 settled, USD 0 held) is not a standing authorization; a new scope, ceiling and stop
  rules are needed. One-case run: 5 operations; S11Y + S07: 11; with S12: 16.

**Review follow-up (2026-11-30).** The primary review of `104ba80e7f1457acc10002de5baee1858dd0fd9c` (`.reviews/TASK-039-review.md`) requested changes:
1. *P2: the purpose rule could keep the repayment source `UNKNOWN` even after an explicit answer that must give `NONE`.* v7 now says purpose-only wording
   is no repayment-source evidence and is not cited as a candidate, `UNKNOWN` applies only if nothing else concerns repayment, and normal rules (including
   `NONE` for an explicit absence answer) apply to any repayment evidence. Test `purposeAloneLeavesRepaymentUnknownAndAnExplicitAnswerSupportsNone`
   covers UNKNOWN before and NONE after the answer «Источника для погашения нет.» (round 3).
2. *P3: round binding was ambiguous when identical answer text occurs in several rounds.* v7 now has the model pick the history entry whose answer supports
   the fact in the context of its question, copy that entry's `number` into `round` and check the quote inside that answer. Test
   `identicalAnswersCanCiteTheirOwnRoundsForDifferentFacts` covers «Не знаю.» in rounds 1 and 2 for different facts. Java validation is unchanged.
3. *P3: `docs/ai/integration.md` still described v6 as current.* The current-state paragraph describes v7; the TASK-036 stub-only limitation is marked
   historical; the verification paragraph states that v5/v2 and v6/v2 have live records in TASK-037 and v7/v2 has offline evidence only, and that live
   evaluation of v7 needs separate owner approval.

**Provenance.** The staged changes for these three findings were prepared by the reviewer, because an owner message meant for the executor was sent to the
reviewer by mistake. The executor re-checked them against the findings (the index changes only `docs/ai/integration.md`, the two v7 passages and
`DialogueConflictAndCaptureTest`), accepted them and answers for them.

**Process edits.** The owner directed these `AGENTS.md` edits (process documents, no independent review needed; to be stated in the PR): reviewer does not
run the full verification suite; reviewer never edits repository files and writes only to `.reviews/`; every owner message starts with its addressee and a
misrouted message gets only a misrouting reply.

**Checks (repository root, no paid traffic).** `git diff --check` clean. `.\tools\verify-all.ps1` PASSED on the tree of this commit before committing
(base `104ba80` plus these changes): secret-filter 99, packaging 31, Maven 351 tests, OpenAPI 165 schemas valid, UI E2E 41 tests, no failures, errors or
skips. Logs: `C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261130-055601-4dc8a347`.

## Review and architect decision

**Offline stage accepted by the architect on 2026-11-30.** The independent
repeat review in `.reviews/TASK-039-review.md` approved
`a42d13ed6c8a95b4968f3b361e090bd985cfc1b4`: all three findings are resolved,
with no new findings. The v7/v2 changes address the identified instruction
ambiguities, and Java still rejects wrong-round citations. The executor's
verification logs record 351 backend and 41 browser tests passed on the
pre-commit tree reported for that HEAD. No paid calls were made. Live v7
behavior, including S11Y and S12, remains open.

Record in the PR that the three owner-directed `AGENTS.md` process edits
were exempt from independent review. The executor publishes after the owner
approves the exact HEAD containing this acceptance record.
