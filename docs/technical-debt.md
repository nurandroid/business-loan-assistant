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
