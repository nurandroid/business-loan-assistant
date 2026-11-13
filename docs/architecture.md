# Architecture

## Implemented foundation (TASK-001)

## Runtime shape

TASK-001 provides one Spring Boot 3.5.16 application and one PostgreSQL 17.12 database, started together with Docker Compose. The application uses Java 21 and a single Maven module under the base package com.nurlan.loanassistant.

Compose keeps PostgreSQL on its private network and publishes only the application at 127.0.0.1:8080. A named volume stores PostgreSQL files. Compose waits for the database healthcheck before starting the application.

## Database ownership

Flyway owns schema changes. The first migration creates the technical project_metadata table and stores the project name. Hibernate uses ddl-auto=validate, so it checks the schema without creating or changing it.

Datasource connection settings come from environment variables. Local sample values are in .env.example; the real .env is ignored by Git.

## Health and verification

Only GET /actuator/health is exposed through HTTP. Spring Boot's database health contributor checks the datasource as part of the aggregate health status.

The integration test starts an actual PostgreSQL 17.12 container through Testcontainers. It verifies Spring context startup, migration execution, and the expected metadata row. GitHub Actions runs the same ./mvnw -B verify command.

## Planned application shape

The agreed product is a local educational application with a simple web interface, a REST API, one Spring Boot project, PostgreSQL, Docker Compose, and GitHub Actions. A real OpenAI integration with schema-constrained JSON responses is required; an explicitly labeled prepared-response mode is also planned. These are requirements, not implemented components. The model and SDK remain open pending an integration check.

The planned workflow stores application versions, the conversation, extracted facts with evidence, a user-confirmed summary, analysis reports, and manager actions. It keeps lifecycle status, AI-processing status, AI verdict, and manager decision separate. Java owns input validation, persistence, state transitions, round limits, model calls, response validation, and exact calculations. The LLM extracts and evaluates facts, identifies gaps and contradictions, asks follow-up questions, and writes the preliminary verdict and explanation. Reports refer to an immutable confirmed version; edits and new analysis preserve prior history.

## Specified initial application API (TASK-003)

The future API contract defines `POST /api/applications` to create an initial draft and `GET /api/applications/{id}` to read it. Creation stores a RUB application with business-data version 1, lifecycle status `DRAFT`, AI status `IDLE`, and no verdict. It does not start dialogue or AI analysis, and the draft is not in the manager's completed-application queue. The contract specifies UUID idempotency keys, replay and conflict behavior, validation, error responses, and database uniqueness/atomicity guarantees. The OpenAPI document is a specification artifact only: TASK-003 does not implement or expose these endpoints. See [Application Draft API](api/application-draft.md) and [OpenAPI specification](api/openapi.yaml).

Authentication remains absent in the local demonstration; a demonstrative role switch is not access control. Database schema, persistence implementation, locking mechanism, and future version progression remain for later implementation tasks.

See [requirements](requirements.md) for behavior and [decisions](decisions.md) for rationale. The planned shape does not imply that these domain components exist yet.

## Scope boundary of TASK-001

This task does not add business loan entities, CRUD endpoints, application states, conversations, model prompts, OpenAI libraries, a user interface, registration, a message broker, or additional services. The application must start and tests must run without an OPENAI_API_KEY.
