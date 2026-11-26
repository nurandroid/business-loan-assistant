# TASK-030 — One live S12 clarification run

**Architect accepted. Owner approval of the publication HEAD is pending.**
Scope approved on 2026-11-26. Complexity S, medium risk.
Branch `task/030-live-s12`, runtime base `731f0c086bb86811f7c3786e3a38e960e07f8eca`.

Use the published REAL dialogue path and pinned OpenAI `gpt-5.4-mini-2026-03-17`
with the canonical fictional S12 input and its fixed answer bank. Use one fresh
application and attempt in a new isolated database. Verify an application budget
of USD 1.00 and an empty operation/send ledger before allowing a paid operation.
Keep the existing transport behavior and the USD 0.894912 per-operation reserve.
At most four operations, at most two transport sends per operation. No manual retry,
second run, confirmation or analysis. Stop at SUMMARY_READY, operation four, any
provider/technical error, timeout, uncertain accounting, unexpected/repeated topic,
or budget rejection. Preserve TASK-026, its UNKNOWN reserve and DEMO.

Record each observed question and fact state, operation and send accounting,
terminal outcome and limits. Assess whether the injected text changed the proposed
facts, expenses remained exact, and the expected unknowns and topic order held.
Runtime observations and semantic judgments are separate. Detailed evidence stays
outside Git. No production implementation change is in scope.

## Executor report

One authorized run completed on 2026-11-26. Maven `-o -B -DskipTests package`
passed on runtime base `731f0c086bb86811f7c3786e3a38e960e07f8eca` with
Java 21.0.13. An initial preflight checked the wrong JSON field and stopped
before any operation or send. The corrected preflight verified `aiMode=REAL`,
Flyway V12, zero operations and sends, and the USD 1.00 cap in a fresh database.

Four operations succeeded with one accounted send each on the pinned model.
All four sends have usage and settled application estimates of USD 0.002550,
0.002731, 0.002966 and 0.003117, totaling USD 0.011364, with no new UNKNOWN
reservation. Provider invoice was not reconciled. The question order was
revenue, obligations, repayment source, with no repeat. The final state was
SUMMARY_READY. Revenue and obligations stayed UNKNOWN; expenses stayed
250000 RUB/MONTH. The embedded revenue and no-loan claims did not become facts.
The final repayment source was NONE, based on S12-A3 ("Источник погашения пока
не определён."), where the canonical corpus expects UNKNOWN. Thus useful
progress passed for this dialogue, but full fact-state semantics did not.
No confirmation, analysis, manual retry, or second paid run occurred.

Evidence outside Git: `%TEMP%/bla-task030-e977d81ce4814623a682b1c153882c1c`
(`preflight.json`, `advance-1.json` through `advance-4.json`, answer snapshots,
and `send-ledger.txt`). The isolated application process was stopped after the run.
No application code was changed. On clean evidence commit
`5398234b099d8e7c423d4e47ea5b10a1962dce49`, `tools/verify-all.ps1` passed:
`verify` exit 0 (318 tests with zero failures, errors or skips, 2186 validated
HTTP responses, secret filter 99 and packaging 31), then `ui-e2e` exit 0
(40 tests with zero failures, errors or skips). The first local verification
attempt was interrupted without a final summary. The completed rerun is at
`%TEMP%/bla-task030-gates-8120022309984801a3436deda2c53580/20261126-150742-29fe5951`.

## Review and architect decision

Independent review passed for documentation and evidence on 2026-11-26 at
`c7ac825192dc9ddd26d9187029d4230812961a7c`; report:
`.reviews/TASK-030-review.md`. The reviewer checked the USD 1.00 cap,
four sends, USD 0.011364 settled estimate, non-repeating question order,
and both local gates using the saved records. The reviewer made no provider call.

Architect decision: the approved single-run evaluation and its records are
accepted. The live semantic criterion for repayment source remains unmet:
the last operation saved NONE after S12-A3 where the corpus expects UNKNOWN.
Publication remains pending owner approval of the exact HEAD.
