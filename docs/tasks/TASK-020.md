# TASK-020 — Fact corrections and material eligibility

Local implementation; independent exact-SHA review and architecture acceptance
are pending. Not merged, pushed, published, accepted or closed by this task.

Base: `6299abd45f68493918e70c6d81abffbbb149604d`.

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
