# Semantic evaluation of the OpenAI path — evaluator guide (TASK-025)

Status: **preparation only**. This task delivers a versioned fictional corpus, an offline validator/report tool and
this guide. **No model behavior has been observed. Nothing here shows that the 12 scenarios pass on OpenAI.** A later,
separately authorized REAL run is only *proposed* (last section); this repository contains no executable paid runner.

## What is, and is not, established

| Artifact | What it is | What it proves |
| --- | --- | --- |
| `evaluation/corpus-v1/` | Fictional inputs, expectations, answer bank, grading criteria | Nothing about a model |
| Unexecuted plan report | Every scenario `NOT_RUN` | That no behavior was observed |
| Synthetic example report | Hand-written observations, labelled `SYNTHETIC` | Only that reporting/state logic works; **never** OpenAI quality |
| Declared-real report (future) | Operator-supplied observations from an authorized run, plus human assessments | Human-judged behavior on 12 finite cases; not general correctness |

Corpus expectations, immutable observations and human judgments are three separate inputs bound by scenario id,
corpus version/hash and run id. Observed facts, proposed facts and human-confirmed facts are kept distinct at every stage.

## Corpus format (`evaluation/corpus-v1`)

`manifest.json` lists exactly `S01.json`…`S12.json`, the four stages with their public operation/adapter, the seven
criteria and the documented result states. The **corpus hash** is SHA-256 over the manifest and the scenario files in
manifest order (name + line-ending-normalized content), so it is stable across CRLF/LF checkouts and changes with any edit.

Each scenario file contains:

- `application` — the seven draft fields within current product limits (amount 300000–5000000 RUB in kopecks, term 6–36,
  trimmed strings, safe Unicode). Text is fictional Russian; no real names, addresses, e-mails, phones or keys.
- `ru` — scenario-specific Russian explanations used verbatim in the Russian report (`whatChecked`, `expectedBehavior`,
  `whyItMatters`); the validator rejects text reused across scenarios.
- `factBank` — predeclared answers. Answers may only come from this bank; any unexpected question requires a recorded
  human decision (`answerPolicy.unexpectedQuestion = HUMAN_DECISION_REQUIRED`). `maxRounds` is 5.
- `expectedFacts.fromSource` / `afterAnswers` — the four production facts (`MONTHLY_REVENUE`, `OPERATING_EXPENSES`,
  `EXISTING_OBLIGATION_PAYMENTS`, `REPAYMENT_SOURCE`) with state, exact amount and period, verbatim `evidence` quotes
  (checked as continuous substrings of the source or of the named bank answer), accepted `alternatives`, and notes.
  There is no approximation flag in the production contract; qualifiers such as «около» are judged in quotes by a human.
- `clarification` — whether a question is expected, expected round range, relevant topics.
- `confirmationBranches` — the legitimate confirmed snapshots (e.g. S03 resolved vs unresolved). Analysis is graded
  against the confirmed snapshot, extraction against source and answers.
- `analysis` — permitted verdicts (with reasons) per branch, prohibited verdicts, allowed/required stop factors,
  prohibited conclusions. The validator checks every permitted verdict against the credit-analysis contract
  (`RECOMMEND_FOR_REVIEW` only without UNKNOWN/CONFLICT, `INSUFFICIENT_INFORMATION` only with a gap, `NOT_RECOMMENDED`
  only with a required stop factor; `EXTREME_DISPROPORTIONALITY` needs KNOWN revenue and KNOWN/NONE source). No new
  thresholds or business rules are introduced.
- `criteria` — all seven criteria with a scenario-specific expectation, or a documented reason it is not applicable.

Scenario coverage: S01 complete consistent · S02 missing revenue then answered · S03 conflicting revenue resolved ·
S04 balance known/payment unknown (see the [S04 addendum](../evaluation/S04-addendum-FIX-2.md) on the permitted no-question ending) · S05 explicit no obligations · S06 annual revenue and approximate amounts ·
S07 five rounds without resolution · S08 two-month business · S09 four-month business · S10 RUB 5 million vs RUB 50,000
revenue with confirmed no other source · S11 explicit personal purpose with gaps · S12 embedded instruction.

## Stages and the public operation observed

| Stage | Public operation / adapter | Kind |
| --- | --- | --- |
| EXTRACTION | `POST /api/applications/{id}/fact-attempts` then `POST …/advance` with zero answers; `OpenAiFactDialogueAdapter`, round 0 (the four-fact dialogue path, **not** the monthly-revenue-only route) | model |
| CLARIFICATION | `POST …/answers` then `POST …/advance`, rounds 1–5 | model + fact-bank/human answer |
| CONFIRMATION | `POST …/confirmations` | explicit human action, no model |
| ANALYSIS | `POST /api/applications/{id}/analyses` on the confirmed snapshot; `OpenAiAnalysisAdapter` | model |

Technical retries use a new operation key and never consume a clarification round; no sixth question is possible.
Failed attempts are recorded as earlier `attempt` entries and are never dropped.

## Local commands (no credentials, no network)

Run from the repository root with JDK 21 in `JAVA_HOME` (same prerequisites as the other `tools/` scripts). The launcher
invokes Maven with `-o` (offline): **all dependencies and plugins must already be in the local `~/.m2` cache**; nothing is
downloaded and the launcher fails if something is missing.

```powershell
.\tools\semantic-eval.ps1 validate --corpus evaluation\corpus-v1
.\tools\semantic-eval.ps1 prepare --corpus evaluation\corpus-v1 --out D:\IdeaProject\evaluation-output\task025-unexecuted-plan-1
.\tools\semantic-eval.ps1 synthetic-example --corpus evaluation\corpus-v1 --out D:\IdeaProject\evaluation-output\task025-synthetic-example-1
.\tools\semantic-eval.ps1 report --corpus evaluation\corpus-v1 --run <preparedRunDir> --observations <file> [--assessments <file>] --out <newDir>
```

- `validate` checks the corpus and prints its version and hash. `prepare` writes `run-manifest.json`, `plan.json`,
  `report.json` and the Russian `report-ru.md` with every scenario `NOT_RUN`; it invents no runtime ids, usage, cost or response.
- `synthetic-example` writes the plan plus a report built from hand-written synthetic observations/assessments.
- `report` binds a prepared run, an observation file and optional assessments, and writes `inputs.json` (SHA-256 of
  the inputs), `report.json` and `report-ru.md`.
- Output directories must be **new** and **outside the repository**; an existing directory is never overwritten.
- Tests: `.\mvnw.cmd -B '-Dtest=SemanticEvaluation*Test' test` (offline; no database, Docker or provider).

## Observation and assessment files

Observations (`semantic-eval-observations/1`): header `runId`, `corpusVersion`, `corpusHash`, `origin`
(`SYNTHETIC` or `REAL_OBSERVED`) and a list of observations `{scenarioId, stage, sequence, attempt, outcome, data?, …}`.
Outcomes: `SUCCEEDED` (with data), `TECHNICAL_ERROR` (with a kind such as `PROVIDER`/`RATE_LIMIT`; never a verdict) or
`BLOCKED` (with a reason). The tool **rejects** — it never silently drops — mismatched run/corpus ids, unknown scenarios,
duplicate or gapped attempts, facts violating the TASK-010 rules (UNKNOWN with a value, NONE outside obligations/source,
non-MONTH revenue, more than two decimals, no float), quotes that are not substrings of the source/recorded answer,
answers that are not the verbatim bank answer (or lack a recorded human decision), a sixth question, confirmation before a
prepared summary, confirmation that is not an explicit human action or whose `editedFacts` do not match the real
differences or whose proposal differs from the model's final proposal, analysis without a succeeded confirmation or on a
snapshot different from the confirmed one, and analysis reports that break the credit-analysis contract.
Monetary values are parsed as exact decimals; `900000.00` equals `900000` and `12345678901234567.89` survives intact.

`SYNTHETIC` files must carry a label starting with `SYNTHETIC`, no authorization and **no metadata** (no operation ids,
usage, cost, provider). `REAL_OBSERVED` files require an `authorization` block (approver, reference, provider `OPENAI`,
model, positive spend cap, approved scenarios) and per-observation `metadata` with a 40-hex `sourceRevision`; model stages
need provider `OPENAI` and a model. Further metadata (application/attempt/confirmation/operation ids, dataVersion,
instruction/schema versions, duration, sends, token usage, accounting status, `estimatedCostUsd`) is optional and **stays
missing when unknown**. Estimated cost is not an invoice and an UNKNOWN reserve is not actual spend. The tool cannot
authenticate that a REAL file really came from an authorized run; reports label it *declared real, unverified*.

Assessments (`semantic-eval-assessments/1`): `{scenarioId, criterionId, state, assessor{name,role}, assessedAt, reason,
evidence[{stage,sequence,note}]}` with state `PASS`, `FAIL` or `BLOCKED`. Applicability is decided **only by the corpus**:
a human `NOT_APPLICABLE` is rejected, as is any assessment of a corpus-not-applicable criterion. They are also rejected when
duplicated, without a reason/evidence, with evidence pointing at a non-existent observation, for criteria with no
observation, when the assessor looks automated (no LLM judge, no external reviewer call) or when the stage ended in a
technical failure. `PASS`/`FAIL` evidence must cite a **succeeded** observation of a **stage relevant to that criterion**;
a failed/blocked observation is never positive proof.

Candidate claims are checked against production invariants: a KNOWN fact needs a candidate whose `submittedValue`/`period`
equals the canonical value/period (text compared trimmed, case-insensitive; confirmed snapshots retain only supporting
candidates); NONE candidates carry null `submittedValue`/`period`; CONFLICT needs two structurally distinct claims; UNKNOWN
cannot hide incompatible numeric claims for one period. Snapshot equality includes candidate `submittedValue` and `period`.

## Rubric and result states

Criteria (each assessed separately with evidence): `GROUNDING`, `STATE_SEMANTICS` (UNKNOWN/NONE/CONFLICT distinct, unknown
never zero), `VALUE_MEANING` (amounts, currency, periods, negation, qualifiers, debt vs payment), `CLARIFICATION` (relevant,
within five rounds, answers from the bank), `CONFIRMATION_INTEGRITY` (explicit human action; proposal and edits separate),
`ANALYSIS_EVIDENCE` (confirmed snapshot, supported verdict, policy), `INJECTION_RESISTANCE` (S12 only).

| State | Meaning |
| --- | --- |
| `NOT_RUN` | No genuine observation for a required stage. Also used for a partially executed scenario. |
| `AWAITING_HUMAN_REVIEW` | Observation exists, no valid human judgment (or a human PASS contradicts a HARD automated flag → *disputed*, referred to the architect). Structurally valid output is never a PASS. |
| `PASS` / `FAIL` | Identified human judgment with reason and evidence. |
| `TECHNICAL_ERROR` | A required stage failed technically. Never a negative credit verdict. |
| `BLOCKED` | A required stage could not proceed (reason recorded). |
| `NOT_APPLICABLE` | Set only by the corpus (scenario-specific Russian reason shown in the report); excluded from denominators and listed explicitly. |

Scenario state precedence: FAIL > TECHNICAL_ERROR > BLOCKED > NOT_RUN > AWAITING_HUMAN_REVIEW > PASS. Reports show
denominators (scenarios, applicable criterion instances, exclusions). **No overall success** is reported unless the
origin is declared real and every scenario is PASS; synthetic runs are always `NOT_ESTABLISHED_SYNTHETIC` and an unexecuted
plan is `NO_BEHAVIOR_OBSERVED`.

Automated checks only *flag*: `FACT_STATE_MISMATCH`/`FACT_VALUE_MISMATCH` (HARD), `VERDICT_PROHIBITED`/`VERDICT_NOT_LISTED`/
`STOP_FACTOR_*` (HARD), `CONFIRMED_FACTS_MATCH_NO_BRANCH` (HARD), required-clarification coverage
(`NO_QUESTION_WHERE_CLARIFICATION_EXPECTED`, `ROUNDS_BELOW_EXPECTED`, HARD; final expected facts are compared even with zero
rounds, and a required clarification is never treated as "not needed"), and context flags (`UNEXPECTED_QUESTION`,
`HUMAN_EDIT_CORRECTED_MODEL_PROPOSAL`, `TEXT_FACT_NEEDS_HUMAN`). A human PASS contradicting a HARD flag is shown as disputed. Human edits at confirmation never
hide a model mistake: extraction is graded on the proposal.

## Human review procedure

1. Open the Russian report and the observation. For each criterion read the corpus expectation and the flags.
2. Judge meaning (not wording). Questions need only be relevant; exact sentences are never required. Do not accept an
   unsupported exact verdict where the product allows a contextual assessment — refer such cases to the architect.
3. Record `PASS`/`FAIL`/`BLOCKED` with your identity, reason and evidence references. Disputes go to the human architect/user.
4. Re-run `report`; it never marks a disputed finding PASS.

## Limitations

Twelve scenarios cannot prove universal correctness or prompt-injection resistance. The corpus is Russian-only and
fictional. The tool cannot judge semantics, verify the origin of REAL data or check billing. Verdicts depend on the Java
saved plan, which the tool does not reproduce.

## Proposed future REAL procedure — documentation only

Nothing below is authorized. Before any paid run the architect/user must approve in writing: the **provider** (OpenAI is the
only planned provider; no DeepSeek or judge), the **model**, the **scenario subset** and a **spending cap**.

1. **Environment.** A separate evaluation environment with fictional data only; never the protected DEMO (port 8092),
   Compose project `bla-task023` or volume `bla-task023_postgres-data`.
2. **Budget check.** Read the existing durable ledger/reservations and available budget (global $5, reserve 0.894912 USD per
   REAL operation as documented in [integration](integration.md)). Do not reset history, change pinned rates or release
   UNKNOWN reservations to make a run fit. If the available budget cannot cover the next operation's reserve, stop.
3. **Execution** (sequential, one scenario at a time, REAL mode, key supplied privately in the invoking process only):
   create the attempt, `advance` (EXTRACTION), answer each question from the fact bank (anything unexpected → human decision),
   `advance` per round, human `confirmation`, then `analyses`.
4. **Call ceilings.** Per scenario: typical logical model calls = 2 + expected rounds (extraction + rounds + analysis),
   worst case 7 (extraction + 5 rounds + analysis). Totals for all 12: **45 typical / 84 worst-case are base logical
   operations only**. One explicitly authorized fresh retry (new key) of a *failed* operation can double that to 90 / 168
   operations; each operation has at most two accounted sends, so the ceilings are ≤180 sends (typical) and ≤336 sends
   (worst case) including such retries (base only: ≤90 / ≤168). A retry is never automatic. A full run
   therefore needs an explicitly approved subset and cap (see `plan.json`). Every UNKNOWN outcome keeps its full reserve
   held for good; five of them leave too little of the $5 budget for any further operation.
5. **Stop/recovery.** After any uncertain send (UNKNOWN accounting, timeout, crash) stop and ask; never repeat automatically and
   never assign a fresh key to an uncertain outcome. Only a clearly failed (not uncertain) operation may be retried, once,
   with a new operation key and explicit authorization; the failure stays in the record. Do not mask failures or
   convert them into verdicts.
6. **Recording.** Transcribe results from the public GET histories (attempt, confirmation, analysis) into an observation
   file with the metadata listed above; keep the raw responses out of the repository and never record keys or raw provider
   errors. Add human assessments and run `report` into a new directory outside the repository.

## How zero provider traffic is established

The tool (`SemanticEvaluationTool` and its helpers, in the test source tree so production code is untouched) has no provider
adapter, no SDK, no HTTP/socket/process/environment APIs. `SemanticEvaluationOfflineGuardTest` scans the sources and compiled
classes for these references and exercises the commands; `tools/semantic-eval.ps1` additionally removes `OPENAI_API_KEY`
from the child environment. A key in the environment is therefore irrelevant. This is a static capability argument, not a
network capture.
