# Project Status

## Implemented

TASK-001 established the technical foundation only:

- One Java 21, Spring Boot 3.5.16 Maven application.
- PostgreSQL 17.12, Dockerfile and Docker Compose with a private database network and persistent named volume.
- Environment-based datasource configuration, sample local credentials, and a Flyway migration for `project_metadata`.
- Hibernate schema validation and `GET /actuator/health` with database health.
- A PostgreSQL Testcontainers integration test and GitHub Actions verification workflow.
- Setup, operation, and foundation-boundary documentation.

There are no business loan entities, loan workflow, role switch, web interface, conversation, model prompts, or OpenAI integration yet. The API model and Java SDK have not been selected. The current application does not require an OpenAI key.

## Specified, not implemented

TASK-003 documents the initial draft API in [behavior](api/application-draft.md) and [OpenAPI 3.1.0](api/openapi.yaml): create and read a draft, request validation, idempotency, error format, and future verification cases. The OpenAPI file is a contract for later implementation, not a connected Swagger UI or a claim that endpoints exist. No Java code, schema migration, endpoint, or API test was added by TASK-003.

## Verification record

The TASK-001 executor and independent reviewer reported that local Java 21 build, PostgreSQL integration test, Compose startup, health, and data persistence were checked. The user provided a screenshot showing both GitHub Actions Verify runs for `main` and the TASK-001 branch green at commit `950cf84afa8d0abb7409c74888b5c5254b2994ba`. That CI result is user-provided evidence, not a check performed as part of TASK-002.

TASK-002 is documentation-only. Its checks are limited to repository/commit preconditions, documentation review, link/path review, and `git diff --check`; it does not repeat build or tests.

## Constraints and open questions

- The target API budget is $5–10, but adequacy is not guaranteed. Add explicit call, token/input, and spending limits.
- Select and validate the OpenAI model and Java SDK during integration work; do not treat candidates as already integrated.
- Define acceptable outcomes for manual AI scenarios and keep results, model, instruction, and schema versions with the test record.
- Add database upgrade and backup instructions before project completion.
- Exactly-once API billing is not guaranteed when request delivery has an ambiguous network outcome.
- The product is a fictional educational aid. Final lending decisions remain outside the application.

## Recommended next work

1. Have the architect independently review the TASK-003 commit and issue the next implementation task against the approved contract.
2. Verify a candidate OpenAI model/SDK integration and structured JSON Schema response behavior before fixing the technical choice.
3. Implement the domain model, immutable application versions, lifecycle and AI states, and persistence/migrations.
4. Add the bounded clarification and confirmation flow, then analysis and manager review.
5. Add the web interface, reliability/cost controls, automated tests, and manual AI scenario records.
6. Document backup and upgrade procedures and prepare README screenshots and a short demonstration video.

See [requirements](requirements.md), [architecture](architecture.md), and [decisions](decisions.md) for the agreed target and rationale.
