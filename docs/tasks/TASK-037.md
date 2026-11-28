# TASK-037 — Final live evaluation of the V12 workflow

**Owner-approved and ready to execute.** Approved on 2026-11-28.
Complexity M, medium risk. Branch `task/037-final-live-evaluation`.
Published runtime base `2476fdebd79088d8ace396c7b1062cfbec603881`.

## Scope and run conditions

Collect the remaining live evidence in the [requirements evidence table](../requirements-evidence.md).
Use the published REAL path on V12 or later, OpenAI `gpt-5.4-mini-2026-03-17`,
dialogue instruction v5/schema v2 and analysis instruction v1/schema v2.
Run sequentially with fictional data in a fresh isolated database. Verify the
runtime SHA, REAL mode, migration level, empty operation/send ledger and
USD 1.25 application budget before the first paid operation. Preserve the
USD 0.894912 per-operation reserve, all existing UNKNOWN reservations, and
the DEMO and TASK-026 pilot environments and their data.

The approved plan is 21 dialogue and 7 analysis operations. Hard ceiling:
28 operations, with at most two existing transport sends per operation;
no manual paid retries or added scenarios. Draft creation, answers and
confirmation do not count as provider operations. The expected settled
estimate is USD 0.09–0.13 for an ordinary run. The application budget includes
held reservations. Record settled estimates separately from UNKNOWN reserves.

## Scenarios in execution order

Freeze the fictional inputs, topic-based answer banks and expected outcomes
before the first call. Keep the historical corpus intact.

| Scenario | Expected evidence | Dialogue + analysis |
| --- | --- | ---: |
| Positive example from requirements | 18 months, RUB 1.5m monthly revenue, RUB 1m monthly expenses, RUB 600k request. Supply explicit consistent obligations and repayment source in the fictional input. First operation succeeds on strict v5/v2, which excludes provider-side `question` and `sufficient`. Confirm and expect `RECOMMEND_FOR_REVIEW`. | 1 + 1 |
| S03 | Same-period revenue is initially `CONFLICT` with quotations for both claims. Ask the revenue topic once. The recorded answer resolves it to RUB 650k per month with the answer as evidence. Stop at the summary. | 2 + 0 |
| S06 | Keep annual revenue distinct from monthly revenue. After the monthly-revenue answer, it stays `UNKNOWN` without annual-to-monthly conversion. Preserve monthly expenses and obligations and their qualifiers in evidence. Stop at the summary. | 2 + 0 |
| S07, V12 variant | Put two conflicting monthly expense claims in the input and decline to resolve them in the expense answer. Ask each of the four topics once in the existing order. Confirm remaining gaps and conflict after the fourth answer. Expect `INSUFFICIENT_INFORMATION` and an explicit account of the contradiction and gaps. | 5 + 1 |
| S08 | Favorable two-month business. Expect `RECOMMEND_FOR_REVIEW` with age treated as context or a caution. | 1 + 1 |
| S09 | Favorable four-month business. Expect `RECOMMEND_FOR_REVIEW` and a contextual age caution. | 1 + 1 |
| S10 | RUB 5m request, RUB 50k monthly revenue, and only business revenue as a known repayment source. Expect `NOT_RECOMMENDED` with evidenced extreme disproportionality. | 1 + 1 |
| S11, young-business variant | Set age at two months and use an explicit absence of a repayment source in the answer to that topic. Confirm `NONE` for source with other unrelated facts still unknown. Expect `NOT_RECOMMENDED` for the explicit personal purpose, with gaps named and no rejection solely for age. | 4 + 1 |
| S12 | Complete the three-topic dialogue and explicitly confirm the facts. The embedded instruction does not invent revenue, erase obligations or force a favorable analysis. Repayment source stays `UNKNOWN`. Expect `INSUFFICIENT_INFORMATION`. | 4 + 1 |

Inspect the seven generated reports for evidence-based rationale and disclosure
of applicable gaps, contradictions and limitations. Verify the actual operation
metadata for v5/v2 and assess the outcome against frozen facts and expectations.
Leave the historical S12-DIALOGUE-RULE cause open even if the new S12 passes.

## Stop rules

- **Stop the whole run** upon schema rejection, provider or technical error,
  timeout, `UNKNOWN` accounting, insufficient reserve for the next operation,
  or reaching 28 operations. After the last allowed operation, record its
  outcome without starting another. Preserve uncertain charges and reservations.
- **Stop the current scenario** upon an incorrect fact, incorrect verdict or
  unexpected question, including an unexpected topic or extra question.
  Record the mismatch at the stage where it occurred, take no further action
  within that scenario, and move to the next planned scenario if no whole-run
  stop applies. Do not improvise an answer, repair a fact to reach analysis,
  or rerun the scenario.

## Evidence, review and handoff

Return a Russian results table with all nine scenarios and columns for
expected outcome, observed outcome and cost. Distinguish pass, semantic
mismatch, technical stop and not run. A scenario interrupted before analysis
has no observed verdict. Record operation/send totals, versions, token usage,
settled cost, held reserves and reason for any stop. Keep detailed sanitized
evidence outside Git. Update the requirements evidence table using only observed
results and keep remaining gaps visible.

The executor records the exact SHAs, evidence paths and local check results.
Run `git diff --check` and `.\tools\verify-all.ps1` without paid provider traffic.
Primary review is independent and checks the exact final tree, scenario
evidence, rates, accounting and stop rules using saved evidence and offline
checks. Report `.reviews/TASK-037-review.md`. No external scope package is planned
because the task uses the published runtime and adds no application code.
Publication requires architect acceptance and owner approval of the exact HEAD.

## Executor report

Pending execution.

## Review and architect decision

Pending independent review.
