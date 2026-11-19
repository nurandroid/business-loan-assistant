# TASK-026 FIX-1 — Analysis strict-schema compatibility

Status: implemented and independently reviewed (No findings); all local verification
passed; awaiting architect acceptance. No new paid call authorized.
Base: `b624dfe8377f33d7c8d5e7a5512c6315f314a32a`.

## Evidence and uncertainty

The real S01 extraction succeeded, then CREDIT_ANALYSIS failed with safe PROVIDER
after one send. No usage was returned; USD 0.894912 remains UNKNOWN. The application
discarded the provider HTTP status/body, so the exact cause cannot be recovered.
Do not claim that a specific original HTTP error was proven.

Offline inspection found five `uniqueItems: true` constraints in the analysis
response schema, passed unchanged to strict Structured Outputs. OpenAI documents
a subset of JSON Schema and lists minItems/maxItems for arrays, not uniqueItems:
https://developers.openai.com/api/docs/guides/structured-outputs . This is a strong
schema-compatibility hypothesis, not proof of the original provider response.
Current loopback tests return canned success and do not enforce provider dialect.

## Required correction

- Preserve `credit-analysis-schema-v1.json` byte-for-byte as historical material.
  Add a v2 provider schema with the same response structure and constraints except
  removal of the five unsupported uniqueItems keywords. Keep other bounds/refs.
- New REAL analysis calls use this v2 resource and report schemaVersion v2, on
  success, configuration errors, provider errors and other terminal paths.
  Initial/reserved persisted operation metadata must also identify the intended
  v2 schema; do not retrospectively rewrite old operations or their errors/costs.
- Shared transport must accept the schema version explicitly where needed while
  retaining existing constructors/default v1 behavior for other adapters.
  Instruction remains v1. DEMO and historical analysis metadata remain v1.
  Do not change the pinned model, rates, prompts or financial/business rules.
- Java `AnalysisResponseValidator.refs` must still reject duplicate inputRefs.
  Removing a provider constraint must not permit duplicate refs at our boundary.
- Add a meaningful offline regression on the ACTUAL serialized analysis request
  captured by the loopback SDK test: strict format, v2 schema resource identity,
  no uniqueItems at any schema node, same bounds/refs/required fields. A comparison
  of parsed v1/v2 after removing only uniqueItems must demonstrate the narrow diff.
  Protect the historical v1 resource. Include duplicate-ref negative regression.
- Verify metadata v2 and the durable RESERVED/RUNNING/failure path for new REAL
  operations, plus unchanged DEMO/other-adapter defaults. Use only loopback/stubs
  and isolated Testcontainers; no actual provider, no protected DEMO resource.
- Document that compatibility tests validate documented request structure, not
  actual remote acceptance or semantic quality. New REAL retry requires a later
  explicit decision; never release UNKNOWN reserves or manufacture paid success.

## Boundaries and verification

No new branches/worktrees/source copies, commits or publication. No database
migration or history mutation. Do not rebuild/restart the running pilot app on
8093 during implementation; preserve its two original operations and data.
Preserve DEMO 8092, bla-task023 and bla-task023_postgres-data.

Use JDK21 and offline Maven. Run relevant adapter/validator/transport/metadata tests;
when service persistence is affected, run corresponding PostgreSQL integration
checks in isolated containers. Record exact commands/results and remaining gaps.
Reports remain outside the code tree. Stop before independent review.

Safe provider error diagnostics are a separate scope; do not add arbitrary raw
body/message logging or public API fields in this correction.

## Verification (2026-11-18)

Architect JDK21 offline default suite: 297 tests, zero failures/errors/skips.
Browser profile (`-Pui-e2e test`): 40 tests, zero failures/errors/skips.
Isolated OpenAPI validator: 22 self-tests, 165 Schema Objects and 2170 captured
HTTP responses passed. `git diff --check` passed. DeepSeek Harness read-only review
returned No findings; its stated E2E/OpenAPI gaps were closed by the subsequent
architect runs without further production changes. This does not prove remote
acceptance. Pilot remains on its original runtime with old v1 operations and
unchanged UNKNOWN reserve. No new paid call, restart, commit or publication.
