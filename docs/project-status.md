# Project Status

## Implemented

TASK-001 established Java 21, Spring Boot 3.5.16, PostgreSQL 17.12, Maven Wrapper,
Docker/Compose, private persistent storage, Flyway V1, health and CI.
TASK-002 documented the product; TASK-003 specified the initial API.
TASK-004 implemented draft POST/current GET, strict normalized input, exact money,
durable creation idempotency, V2, and real HTTP/PostgreSQL/OpenAPI verification.
TASK-005 specified editing and immutable historical versions.

TASK-006 implements that accepted contract:
- PUT /api/applications/{id} and GET /api/applications/{id}/versions/{dataVersion}.
- Sequential immutable snapshots; current GET follows the latest version.
- Expected-version checks, no-op behavior, DRAFT/IDLE-only edits.
- Durable POST and PUT result replay after subsequent changes and restart.
- PostgreSQL scoped edit keys, bounded row locks and atomic snapshot/current/result writes.
- V3 backfills populated V2 databases; V1 and V2 remain byte-for-byte unchanged.
- Real HTTP/PostgreSQL, deterministic concurrency, rollback and migration tests.
- Extended raw-response OpenAPI checking and isolated Compose restart verification.

No clarification, confirmation, analysis, manager actions, authorization, role
switch, UI or OpenAI integration exists. The model and SDK remain unselected;
no OpenAI key is required.

## Verification and acceptance

On 2026-11-13, Java 21 clean verify passed 17 tests with no failures/errors/skips.
The OpenAPI check passed all 30 Schema Objects, 252 freshly captured responses,
and 8 validator regressions, including lossless Decimal and historical-path selection.
A populated V2 database was migrated and served over HTTP; snapshots, exact
money/text/time, keys and original POST replay after editing were preserved.

TASK-006's isolated Compose restart outcome and exact commands are recorded in
[TASK-006](tasks/TASK-006.md). Generated evidence remains under target/.
No user volumes were removed. CI uses the same commands; it has not been
published or run remotely for TASK-006.

The executor's commit awaits independent review and architect acceptance.
No merge or publication is included in executor work.

## Constraints and next work

Later work includes confirmed immutable versions, bounded clarification,
analysis, manager workflow, UI, reliability/cost controls and a validated
OpenAI model/SDK choice. Positive int32 dataVersion cannot advance past its maximum.

The target API budget is $5–10; adequacy is not guaranteed. Define call, input
and spending limits and manual AI scenarios. Add backup/upgrade instructions
before project completion. Exactly-once API billing cannot be guaranteed after
ambiguous outcomes. This is a fictional educational aid, not final lending.

See requirements.md, architecture.md and decisions.md.
