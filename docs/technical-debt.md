# Confirmed technical debt

## Incomplete provider usage accounting

The TASK-007 adapter exposes token usage only for the last response. After two
possible sends, or a sent request without complete usage, the operation cannot
derive a reliable total cost. The consequence is conservative budget depletion:
the entire $0.604608 reservation remains accounted as `UNKNOWN`, even if actual
spend was lower. The temporary behavior is deliberate and avoids releasing
potentially spent budget. Remove this limitation when the adapter can durably
account for every possible send and reconcile uncertain network outcomes without
turning unknown usage into zero.

Schedule: review and implement the required accounting correction after the
educational UX/DEMO work is complete, before paid REAL semantic evaluation.
TASK-022 does not fix or close this debt and authorizes no new provider spending.
UNKNOWN must never be replaced with zero.

## N+1 reads in fact-attempt listing

`FactAttemptRepository.list` loads the attempts of an application with one query and
then calls `map` for each row. `map` issues a dialogue query and an operation-history
query per attempt and, for a CONFIRMED attempt, one more confirmation query. The number of
queries is therefore `1 + 2N + C` for N attempts, C of them confirmed. This was
confirmed in TASK-023 review; it is an older condition, not introduced by TASK-023, and
has not been changed. Remove it in a separate future task with batched reads (one query per
table for all attempts of the application) that keeps every response contract, ordering and
saved representation unchanged. The open provider-usage debt above is unaffected.

## Unified interface color palette

The web interface uses colors that evolved task by task. Deferred task: unify the palette
to dark green, white `#FFFFFF`, dark gray and neutral shades, without changing the
structure, layout or behavior of the interface (colors and contrast only, with a check of
the contrast of text, links, badges and the DEMO hints on 1360/390/320 px). The palette is
deliberately not changed now, including in TASK-023.
