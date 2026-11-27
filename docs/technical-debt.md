# Confirmed technical debt

## Intermittent stale element in browser command replay

On main merge `3d9e4ba65a0a1d7659411769c536ce34f51c34b1`, `ui-e2e` failed in
`UiBrowserE2ETest.lostIntermediateCommandsCommitOnceAndRequireExplicitContinuation`.
After clicking `[data-replay]` and finding `advance-attempt`, the test read the
selected attempt ID from `attempt-select` (`attemptId()`, lines 535 and 110).
Selenium threw `StaleElementReferenceException` during that read. See the
[failed job](https://github.com/nurandroid/business-loan-assistant/actions/runs/45948808249/job/140339606808).
The [rerun](https://github.com/nurandroid/business-loan-assistant/actions/runs/45948808249/attempts/2)
passed on the same SHA. A follow-up should make the entire selected-ID read
resilient to DOM replacement and preserve the replay and persistence assertions.

## TASK-030-S12 — undetermined repayment source saved as NONE

In the live S12 dialogue, the final operation saved `repaymentSource=NONE` based
on S12-A3, “Источник погашения пока не определён.” The canonical scenario expects
`UNKNOWN`: the source has yet to be determined. The attempt reached `SUMMARY_READY`
with no repeated topic. See [TASK-030](tasks/TASK-030.md) for evidence and review.
The defect remains open. No repeat paid run has been authorized.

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

`FactAttemptRepository.list` loads the attempts of an application with one query and
then calls `map` for each row. `map` issues a dialogue query and an operation-history
query per attempt and, for a CONFIRMED attempt, one more confirmation query. The number of
queries is therefore `1 + 2N + C` for N attempts, C of them confirmed. This was
confirmed in TASK-023 review; it is an older condition, not introduced by TASK-023, and
has not been changed. Remove it in a separate future task with batched reads (one query per
table for all attempts of the application) that keeps every response contract, ordering and
saved representation unchanged.

## Unified interface color palette

The web interface uses colors that evolved task by task. Deferred task: unify the palette
to dark green, white `#FFFFFF`, dark gray and neutral shades, without changing the
structure, layout or behavior of the interface (colors and contrast only, with a check of
the contrast of text, links, badges and the DEMO hints on 1360/390/320 px). The palette is
deliberately not changed now, including in TASK-023.
