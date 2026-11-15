# TASK-020 — Fact corrections and material eligibility

Local implementation; independent exact-SHA review and architecture acceptance
are pending. Not merged, pushed, published, accepted or closed by this task.

Base: `6299abd45f68493918e70c6d81abffbbb149604d`.

## FIX-1 — material no-op and SQL evidence

Fix base: `6c99cab0353ec8eb4c56b5c4c03c242abc7d2b9c` (preserved).
The validator compares the fully assembled effective fact with the base again,
so rebuilding an omitted inherited USER_EDIT cannot create a material correction
or claim new audit ownership. Unit and real HTTP/PostgreSQL regressions cover
source-plus-edit and edit-only bases, key reuse, unchanged eligibility and mixed
corrections, including exact `9007199254740993.27` carried into the next node.

Direct SQL fixtures now construct coherent response IDs, bindings, facts, time
and Location, with a committed positive control. Negative cases assert SQLSTATE
and the expected guard/constraint diagnostic for missing parent, cross-binding,
self-reference, fork, immutable cycle rewiring, historical version, source
operation and processed-round mismatches. Production guards/migrations are unchanged.
A separate test gates the actual reservation while application/budget locks are
held, observes the correction waiting in PostgreSQL before provider invocation,
then permits reservation commit and correction during the provider call.

Unsupported DEMO launch rejection (409 before operation/key reservation) is an
intentional API behavior change accepted for TASK-020; old stored responses and
replay remain unchanged. F2 query/index restructuring is deferred. The final
executed test counts/tree and new fix SHA belong to the external FIX-1 report;
previous review results do not approve this fix commit.

Scope: immutable post-confirmation corrections for the four financial facts,
root/current semantics, live context, manager material eligibility, authoritative
DEMO capability preview and PostgreSQL/concurrency protection. See the
[API contract](../api/fact-corrections.md) and OpenAPI. V10 follows unchanged V1–V9.

The old attempt/proposal/dialogue, immutable confirmation/analysis/action bodies,
product conditions, AI budget/recovery and shared RUNNING mutex remain intact.
The only existing UI changes consume current confirmation/eligibility and explain
an unanalyzed successor or unsupported DEMO input. No correction editor, paid
model call, auth, banking decision, exporter change or TASK-021–023 work is included.

Verification uses `tools/verify.ps1` (clean Maven, fresh HTTP captures, Docker
OpenAPI/self-tests), followed by `mvnw -B -Pui-e2e verify`. New capture:
`target/http-fact-correction-samples.json`, required by local verification and CI.
Tests cover full chains, inherited edits, exact large money, no-op/key reuse,
application-wide identities, both commit orders, direct SQL guards, in-flight
analysis/late completion, independent attempts, read-only DEMO preflight,
populated V9 upgrade and durable replay through PUT/product change/restart.
Browser coverage includes reconstruction without browser history and unavailable
manager actions after correction. Final executed outcomes and tested tree belong
to the external handoff/verification report, not an acceptance claim here.
