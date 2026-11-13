# TASK-003: Application Draft API Contract

## Goal

Specify a small, unambiguous REST contract for creating and reading an initial loan application draft. This is documentation for a later implementation task; it does not implement endpoints.

## Scope

- Document `POST /api/applications` and `GET /api/applications/{id}` in the behavior document and OpenAPI 3.1.0.
- Define normalized input, persisted response, errors, UUID idempotency, concurrency, PostgreSQL atomicity guarantees, and examples.
- Update architecture, decisions, project status, and README navigation.
- Do not add Java, dependencies, migrations, UI, running endpoints, or OpenAI calls.

## Acceptance and future verification plan

| Case | Expected behavior |
| --- | --- |
| Amount 300000 and 5000000; term 6 and 36; age 0 | Accepted and saved as a draft |
| Amount/term outside boundaries, amount 300000.001, or any amount not a multiple of 0.01 | `400 VALIDATION_FAILED`; no rounding |
| Amounts 300000, 300000.00, and 300000.000 with same key | Accepted and equivalent for idempotency |
| Edge whitespace in a string | Java `String.strip()` behavior is applied; interior text remains unchanged |
| `businessName` length boundary: 198 ASCII `a` plus emoji versus 199 ASCII `a` plus emoji | First has 200 UTF-16 units and passes; second has 201 and fails after trimming |
| String length/blank validation | Server checks non-emptiness and `String.length()` after normalization; OpenAPI does not use misleading input `minLength`/`maxLength` |
| Missing or null fields; blank normalized string | Rejected (`VALIDATION_FAILED` for missing/blank values; null/wrong JSON type is `INVALID_REQUEST`) |
| Unknown property or duplicate JSON property name | `400 INVALID_REQUEST` |
| Valid but unknown UUID | `404 APPLICATION_NOT_FOUND` |
| Malformed UUID in path or idempotency header; missing header | `400 INVALID_REQUEST` |
| Same key and equivalent normalized payload | Same application id, Location, and `201` |
| Same completed key with different payload | `409 IDEMPOTENCY_KEY_CONFLICT` |
| Two simultaneous requests with same key | One may receive `409 OPERATION_IN_PROGRESS`; retry after completion replays result |
| Retry after application restart | Completed result remains recognizable from PostgreSQL |
| Creation request | No dialogue or AI call; lifecycle DRAFT, AI IDLE |

These are planned checks for implementation, not tests already written or executed.

## Task checks

- Compare behavior document and OpenAPI constraints and response shapes.
- Review examples against schemas.
- Check that documentation links target existing files.
- Run `git diff --check`.
- Parse YAML with an already available parser if present; do not install tools for this task.
- Do not run application build, Docker, or application tests.
- Full OpenAPI validation is not required if no validator is already available; record that limitation.

## Result

The contract and OpenAPI specify Java `String.strip()` followed by UTF-16 `String.length()` checks, and BigDecimal numeric-value precision (`stripTrailingZeros().scale() <= 2`) without rounding. String length and blank checks are server-side because ordinary JSON Schema does not fully express post-normalization semantics. Duplicate JSON property names are rejected during parsing; `additionalProperties: false` alone does not detect duplicates. No business contradiction with requirements, architecture, or decisions was found. YAML parsing and full OpenAPI validation were not available without installing tools; neither was installed. Architect review is the next step. This branch is not to be merged or published by the executor.

- Base commit: `6f03562a1f550a3024e2fe753fb351205228722e` (`main`).
- Checks performed: documentation/schema cross-review; README and Markdown relative-link existence scan; `git diff --check` clean.
- YAML parser and full OpenAPI validator were unavailable; no tools were installed. Build, Docker, and application tests were not run, as required.
- Changed files: `README.md`, `docs/api/application-draft.md`, `docs/api/openapi.yaml`, `docs/architecture.md`, `docs/decisions.md`, `docs/project-status.md`, `docs/tasks/TASK-003.md`.
