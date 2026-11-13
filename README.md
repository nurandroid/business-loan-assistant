# Business Loan Assistant

Technical foundation for a local Spring Boot application that will pre-process fictional business loan applications.

## Requirements

- Docker Desktop with Docker Compose v2
- Java 21 (only needed to run Maven outside Docker)
- Internet access on the first Maven Wrapper and Docker image downloads

The application uses Spring Boot 3.5.16, Maven Wrapper, and PostgreSQL 17.12. It does not require an OPENAI_API_KEY.

## Configure

Copy the example environment file:

```bash
cp .env.example .env
```

The values in .env.example are local demonstration credentials. Change them for any non-local use. The real .env file is ignored by Git.

## Start

```bash
docker compose up --build -d
```

The application is bound to 127.0.0.1:8080. PostgreSQL is available only on the Compose network and is not published on the host. Compose waits for PostgreSQL's healthcheck before starting the application.

## Check readiness

```bash
curl http://localhost:8080/actuator/health
```

Wait until the response reports "status":"UP". The health endpoint includes the database health indicator. No other Actuator endpoint is exposed over HTTP.

## Stop and data

```bash
docker compose down
```

This stops and removes the containers but preserves database data in the named postgres-data volume. Starting Compose again reuses that data. To permanently delete the local database, run:

```bash
docker compose down --volumes
```

Removing the volume permanently deletes its database contents.

## Run tests

The integration test starts a real PostgreSQL container through Testcontainers, so Docker must be available.

```bash
./mvnw -B verify
```

On Windows PowerShell, use:

```powershell
.\mvnw.cmd -B verify
```

The same ./mvnw -B verify command runs in GitHub Actions.

## Project scope

TASK-001 creates only the application and database foundation, migration, health endpoint, automated verification, and documentation. Business loan entities, application workflows, user interface, and LLM integration are intentionally outside this task.

## Project documentation

- [Requirements](docs/requirements.md) — agreed product scope and behavior.
- [Architecture](docs/architecture.md) — implemented foundation and planned system shape.
- [Decisions](docs/decisions.md) — key decisions and their rationale.
- [Project status](docs/project-status.md) — implemented work, verification, limits, and next steps.
- [Application draft API behavior](docs/api/application-draft.md) — specified future create/read draft contract.
- [OpenAPI specification](docs/api/openapi.yaml) — OpenAPI 3.1.0 contract; endpoints are not implemented yet.
- [TASK-001](docs/tasks/TASK-001.md) — technical foundation task.
- [TASK-002](docs/tasks/TASK-002.md) — documentation baseline task.
- [TASK-003](docs/tasks/TASK-003.md) — application draft API contract task.
