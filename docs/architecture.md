# Technical Foundation

## Runtime shape

TASK-001 provides one Spring Boot 3.5.16 application and one PostgreSQL 17.12 database, started together with Docker Compose. The application uses Java 21 and a single Maven module under the base package com.nurlan.loanassistant.

Compose keeps PostgreSQL on its private network and publishes only the application at 127.0.0.1:8080. A named volume stores PostgreSQL files. Compose waits for the database healthcheck before starting the application.

## Database ownership

Flyway owns schema changes. The first migration creates the technical project_metadata table and stores the project name. Hibernate uses ddl-auto=validate, so it checks the schema without creating or changing it.

Datasource connection settings come from environment variables. Local sample values are in .env.example; the real .env is ignored by Git.

## Health and verification

Only GET /actuator/health is exposed through HTTP. Spring Boot's database health contributor checks the datasource as part of the aggregate health status.

The integration test starts an actual PostgreSQL 17.12 container through Testcontainers. It verifies Spring context startup, migration execution, and the expected metadata row. GitHub Actions runs the same ./mvnw -B verify command.

## Scope boundary

This task does not add business loan entities, CRUD endpoints, application states, conversations, model prompts, OpenAI libraries, a user interface, registration, a message broker, or additional services. The application must start and tests must run without an OPENAI_API_KEY.
