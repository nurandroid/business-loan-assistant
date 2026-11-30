# Confirmed technical debt

## Stale REAL dialogue instruction versions in guides — CLOSED by TASK-033

Historical statement: TASK-031 switched new REAL fact-dialogue operations to
instruction `v4` with schema `v1`, but `docs/ai/integration.md` still described the
current provider envelope as `v3/v1` and used present tense in its v3 section, and
`docs/demo-web.md` attributed the current instruction to TASK-026 FIX-2 and omitted
v3 from the historical versions. See [TASK-031](tasks/TASK-031.md) for the
non-blocking review finding.

TASK-033 corrects both guides: the current REAL pair is `v4`/`v1` (TASK-031), `v3`
is labeled historical, and DEMO `v1` and the historical version references are kept.
`docs/decisions.md` and earlier task records are historical and unchanged.

## Intermittent stale element in browser command replay — addressed by TASK-034

TASK-034 keeps the whole selected-ID read in one bounded wait with retry on DOM
replacement; see [TASK-034](tasks/TASK-034.md). Historical statement follows.

On main merge `3d9e4ba65a0a1d7659411769c536ce34f51c34b1`, `ui-e2e` failed in
`UiBrowserE2ETest.lostIntermediateCommandsCommitOnceAndRequireExplicitContinuation`.
After clicking `[data-replay]` and finding `advance-attempt`, the test read the
selected attempt ID from `attempt-select` (`attemptId()`, lines 535 and 110).
Selenium threw `StaleElementReferenceException` during that read. See the
[failed job](https://github.com/nurandroid/business-loan-assistant/actions/runs/45948808249/job/140339606808).
The [rerun](https://github.com/nurandroid/business-loan-assistant/actions/runs/45948808249/attempts/2)
passed on the same SHA. A follow-up should make the entire selected-ID read
resilient to DOM replacement and preserve the replay and persistence assertions.

## TASK-030-S12 — undetermined repayment source saved as NONE — CLOSED

In the live S12 dialogue, the final operation saved `repaymentSource=NONE` based
on S12-A3, “Источник погашения пока не определён.” The canonical scenario expects
`UNKNOWN`: the source has yet to be determined. The attempt reached `SUMMARY_READY`
with no repeated topic. See [TASK-030](tasks/TASK-030.md) for evidence and review.
The later v4 series matched the expected state in 6 of 6 completed dialogues:
two explicit absence cases stayed `NONE`, three other uncertainty formulations
and one canonical S12 run stayed `UNKNOWN`. The seventh dialogue stopped with
the separate defect below, and the eighth was not started. After TASK-032 was
published, two separately approved canonical v4 runs on main
`4b44ee20b2f5bd68c578f901ee125321ca4db0ba` each reached `SUMMARY_READY`
with `UNKNOWN` in both the saved operation and public summary. Their settled
estimates were USD 0.011434 and USD 0.011642 (USD 0.023076 total, eight sends,
no new UNKNOWN reserve). The agreed semantic closure criterion is met.

## S12-DIALOGUE-RULE — rejected response interrupts final clarification — CLOSED for V12

On 2026-11-27, the second canonical S12 run in the v4 series failed on the fourth
operation, after accepting S12-A3. Operation `7da05f57-b6ef-4f35-8912-dfe6f2a2af8b`
saved `FAILED / INVALID_RESPONSE`, with no result. The attempt stayed `COLLECTING`
with three accepted answers and two processed rounds. The existing log emitted
`DIALOGUE_RULE`, which does not identify the exact failed check. No raw provider
response was retained. TASK-026 saw `INVALID_RESPONSE` at the same stage on v3,
with no recorded reason. The connection between the two failures is unknown.
The evaluation stopped without a retry. TASK-032 published finer offline-tested
diagnostics through [PR #11](https://github.com/nurandroid/business-loan-assistant/pull/11).
Neither of the two later approved canonical runs reproduced the rejection. Its
original cause was not established.

TASK-032 (offline) split `DIALOGUE_RULE` into `SUFFICIENT_WITH_QUESTION`,
`INSUFFICIENT_WITHOUT_QUESTION`, `QUESTION_AT_ROUND_LIMIT` and
`SUFFICIENT_WITH_CONFLICT`, so a future rejection by those checks names its exact
condition. The change preserves all acceptance rules.

TASK-036 later removed `question` and `sufficient` from the provider response on V12, so
these four codes are reachable only on the pre-V12 contract.

Closed for the current workflow on 2026-11-30. Canonical S12 on v7/v2
preserved `UNKNOWN` and reached `INSUFFICIENT_INFORMATION` in
[TASK-039](tasks/TASK-039.md). The original pre-V12 cause remains unknown.
The old contract remains for compatibility. The numerical comparison error
in the S12 analysis is a separate report-quality observation.

## Incomplete provider usage accounting — CLOSED by TASK-024

Historical statement (TASK-007 to TASK-023): the adapter exposed token usage only for
the last response, so after two possible sends, or a sent request without complete
usage, no reliable total could be derived and the entire reservation ($0.604608
monthly, $0.894912 dialogue/analysis) stayed `UNKNOWN`.

TASK-024 closes this for all three paths (monthly/business-facts extraction, fact
clarification, credit analysis). Every possible send is durably recorded per
operation before it happens (`ai_provider_sends`, migration V11) and a shared rule
settles the sum of all sends only when each has complete, in-bound usage. Missing,
partial or malformed usage and uncertain network outcomes still keep the full
reservation as `UNKNOWN`; UNKNOWN is never replaced with zero. Operations created
before V11 have no ledger rows and keep their recorded accounting.

Remaining limits (not debt of this item): there is no reconciliation against
provider invoices or a billing API, and no paid REAL evaluation was run; local
verification used only loopback/test adapters. See [decisions](decisions.md) and
[integration](ai/integration.md).

## N+1 reads in fact-attempt listing

**Resolved in TASK-042:** `FactAttemptRepository.list` now uses four SELECT statements regardless of the number of attempts
(attempts, dialogues, operation histories, confirmations), covered by `FactAttemptListQueryCountIntegrationTest`. The text below is the historical description.

`FactAttemptRepository.list` loads the attempts of an application with one query and
then calls `map` for each row. `map` issues a dialogue query and an operation-history
query per attempt and, for a CONFIRMED attempt, one more confirmation query. The number of
queries is therefore `1 + 2N + C` for N attempts, C of them confirmed. This was
confirmed in TASK-023 review; it is an older condition, not introduced by TASK-023, and
has not been changed. Remove it in a separate future task with batched reads (one query per
table for all attempts of the application) that keeps every response contract, ordering and
saved representation unchanged.

## Unified interface color palette

**Resolved in TASK-042:** all concrete colors are defined in one custom-property block of `styles.css`; contrast and screenshots are recorded in the TASK-042 report.
The text below is the historical description.

The web interface uses colors that evolved task by task. Deferred task: unify the palette
to dark green, white `#FFFFFF`, dark gray and neutral shades, without changing the
structure, layout or behavior of the interface (colors and contrast only, with a check of
the contrast of text, links, badges and the DEMO hints on 1360/390/320 px). The palette is
deliberately not changed now, including in TASK-023.
