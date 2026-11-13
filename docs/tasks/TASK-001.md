# TASK-001: Project Foundation

## Goal

Create a reproducible technical foundation for the educational Business Loan Assistant project. The Spring Boot application and PostgreSQL must start with Docker Compose, Flyway must manage the initial schema, and automated checks must pass.

## Technical decisions

- Java 21
- Spring Boot 3.5.16
- Maven Wrapper, one Maven module
- Base package: com.nurlan.loanassistant
- Spring Web, Validation, Spring Data JPA, and Actuator
- PostgreSQL 17.12
- Flyway with PostgreSQL support
- JUnit, Spring Boot Test, and Testcontainers

## Implementation requirements

1. Add a minimal Spring Boot application and complete Maven Wrapper files.
2. Add a Dockerfile and Compose definition for the application and PostgreSQL. Use a named data volume, a PostgreSQL healthcheck, database readiness ordering, and bind the application only to local port 8080. Do not publish PostgreSQL to the host.
3. Configure database access through environment variables.
4. Add a Flyway migration for project_metadata(metadata_key, metadata_value) with one row: project_name = business-loan-assistant.
5. Set spring.jpa.hibernate.ddl-auto=validate.
6. Expose GET /actuator/health, including database availability, without exposing other management endpoints.
7. Add .env.example, .gitignore, and .dockerignore; never commit a real .env.
8. Add GitHub Actions to run ./mvnw -B verify, without secrets or paid APIs.
9. Document requirements, setup, start, readiness, stop, tests, persistence behavior, architecture boundaries, and this task.
10. Add a Testcontainers integration test using real PostgreSQL that starts the Spring context, applies the migration, and reads the expected metadata.

## Acceptance criteria

- On an empty database, docker compose up --build -d starts the application as described in the README.
- The health endpoint reports UP only after PostgreSQL is available; it does not report UP when the database is unavailable.
- Flyway applies the migration and repeated application starts do not create duplicate metadata or migration errors.
- Data survives docker compose down and a later start when the named volume is retained.
- ./mvnw -B verify passes, and GitHub Actions runs the same command.
- No real secrets are present in tracked files.
- No OpenAI key is needed to start the application or run tests.

## Explicit exclusions

Do not add credit domain entities, CRUD, application states, dialogue, OpenAI SDK or prompts, UI, registration, message broker, or extra services.
