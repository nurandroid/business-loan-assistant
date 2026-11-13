# Business Loan Assistant

A local Spring Boot application that creates and reads fictional business loan application drafts.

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

The foundation and HTTP integration tests start real PostgreSQL containers through Testcontainers, so Docker must be available.

```bash
./mvnw -B clean verify
```

On Windows PowerShell, use:

```powershell
.\mvnw.cmd -B clean verify
```

GitHub Actions runs Maven followed by full OpenAPI 3.1 and actual HTTP response-schema validation:

~~~bash
docker build -t loan-assistant-openapi-validator tools/openapi
docker run --rm -v "$PWD:/workspace:ro" loan-assistant-openapi-validator --self-test --responses target/http-contract-samples.json
~~~

In PowerShell use `-v "${PWD}:/workspace:ro"`. See [API verification](docs/api/verification.md) for coverage and the Compose restart scenario.

## Project scope

TASK-004 implements draft creation and current-draft reading on the TASK-001 foundation. TASK-005 documents planned editing and historical-version reading; those endpoints are not implemented. The system does not start dialogue, AI analysis or a credit decision. Confirmation, manager actions, authorization, UI and OpenAI integration remain future work.

## Create and read a draft

Keep one UUID idempotency key for an operation and its retries:

~~~bash
curl -i http://localhost:8080/api/applications \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: 6f6a7890-1234-4abc-8def-0123456789ab' \
  -d '{"businessName":"North Star Bakery","industry":"Food production","businessAgeMonths":0,"requestedAmount":300000.00,"termMonths":6,"loanPurpose":"Initial equipment","businessDescription":"A new bakery. Financial details later."}'
~~~

The response is `201 Created` with `Location: /api/applications/{id}`. Read the returned ID:

~~~bash
curl -i http://localhost:8080/api/applications/REPLACE_WITH_RETURNED_UUID
~~~

Reading returns 200. Equivalent same-key POSTs replay the saved draft and 201, including after restart. Changed data returns `409 IDEMPOTENCY_KEY_CONFLICT`; unfinished same-key work returns `409 OPERATION_IN_PROGRESS`. Invalid input occupies no key.

All seven fields are required and non-null. Strings are stripped before blankness and UTF-16 length checks. Amounts are 300,000–5,000,000 RUB in exact kopecks, term 6–36 months, and age a non-negative int32. Unknown/duplicate properties and wrong types are rejected. See the [contract](docs/api/application-draft.md) for all rules and errors.

## Project documentation

- [Requirements](docs/requirements.md) — agreed product scope and behavior.
- [Architecture](docs/architecture.md) — implemented foundation and planned system shape.
- [Decisions](docs/decisions.md) — key decisions and their rationale.
- [Project status](docs/project-status.md) — implemented work, verification, limits, and next steps.
- [Application draft API behavior](docs/api/application-draft.md) — implemented create/read draft contract.
- [Application draft versioning](docs/api/application-versioning.md) — planned edit and historical-version contract.
- [OpenAPI specification](docs/api/openapi.yaml) — implemented TASK-004 and planned TASK-005 OpenAPI 3.1.0 contract.
- [TASK-001](docs/tasks/TASK-001.md) — technical foundation task.
- [TASK-002](docs/tasks/TASK-002.md) — documentation baseline task.
- [TASK-003](docs/tasks/TASK-003.md) — application draft API contract task.

- [TASK-004](docs/tasks/TASK-004.md) — application draft API implementation and verification.
- [TASK-005](docs/tasks/TASK-005.md) — planned draft versioning contract and verification plan.
