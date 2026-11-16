# TASK-022 — Manager flow

Status: local implementation; verification recorded in the external handoff; not accepted or closed.
Base: 21f507b4138e94ad621d7a901d3e654de1c55d75.

The manager UI uses the existing review projection and immutable materials API.
It provides independent version/confirmation/review filters, preserved list
navigation, open AI explanation and confirmed facts with adjacent sources,
saved repayment totals/schedule, and a separate review action column.
TAKE and CLOSE retain their server semantics. Historical materials stay readable.
Manager drafts use versioned localStorage with validated BASE session migration
and explicit null tombstones. Conflicting text is retained separately for copying.
No backend, provider, calculation, fixture or entrepreneur contract changes.

Contract note for the architect: monetary fact/candidate schemas have no explicit
approximation property (BusinessFacts.java). Existing quotes retain words such as
"approximately"; the UI cannot reliably infer a structured approximation flag.
A structured indicator would need an additive contract decision and provenance
rules; TASK-022 does not invent one or change the backend.

Acceptance remains pending user walkthrough, independent whole-diff review,
fixes, architecture acceptance, authorized publication and exact-SHA CI.
