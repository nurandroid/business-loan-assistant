# Project Status

## Implemented

TASK-001 established Java 21, Spring Boot 3.5.16, PostgreSQL 17.12, Maven Wrapper,
Docker/Compose, private persistent database storage, environment configuration,
Flyway V1, health, Testcontainers, and GitHub Actions.
TASK-002 documented the product; TASK-003 specified the initial API.

TASK-004 implements the approved draft API:
- POST /api/applications and GET /api/applications/{id}.
- Strict JSON, normalization, required fields, bounds, and exact money.
- DRAFT / IDLE, version 1, RUB and no verdict.
- PostgreSQL draft and transactional durable UUID idempotency, Flyway V2.
- Common safe errors, real HTTP/PostgreSQL tests, controlled concurrency/rollback.
- Full OpenAPI 3.1 and actual response-schema validation in Docker and CI.

No editing, subsequent history, clarification, confirmation, analysis, manager
actions, authorization, role switch, UI or OpenAI integration exists. TASK-005
documents planned draft editing and immutable version reads; its endpoints are
not implemented.
The model and SDK remain unselected; no OpenAI key is required.

## Verification record

Historical TASK-001 executor/reviewer evidence covered Java 21, PostgreSQL,
Compose health and persistence. User-supplied green CI evidence targeted
950cf84afa8d0abb7409c74888b5c5254b2994ba; this was not a TASK-002 CI run.
TASK-002 was documentation-only. TASK-003 checked YAML and references without
full automatic OpenAPI validation.

TASK-004 adds full specification and actual HTTP response-schema validation,
Java 21 clean verify, and an isolated Compose restart scenario.
See [TASK-004](tasks/TASK-004.md) for concrete local outcomes and commands.
The CI workflow is updated but was not published or run remotely in this task.
Independent review must target the executor's final commit.

## Constraints and next work

TASK-005 defines the planned edit/version contract. Its implementation requires
independent review and architect acceptance. Later work includes confirmed
immutable versions, bounded clarification, analysis, manager
workflow, UI, reliability/cost limits, and a validated OpenAI model/SDK choice.

The target API budget is $5–10; adequacy is not guaranteed. Define call, input
and spending limits and manual AI scenarios. Add backup/upgrade instructions
before project completion. Exactly-once API billing cannot be guaranteed after
ambiguous outcomes. This is a fictional educational aid, not final lending.

See [requirements](requirements.md), [architecture](architecture.md), and
[decisions](decisions.md).
