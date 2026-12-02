# Business Loan Assistant

A fictional, educational assistant for small-business loan applications. An
entrepreneur describes the business, an AI helper proposes structured facts, the
entrepreneur confirms them, and a manager reviews a **preliminary** opinion. It is
not a bank decision and no real lending happens.

## Why this project is interesting

- **AI proposes, Java verifies.** The model proposes facts, including monetary ones,
  with quotations. Java checks every quotation that is provided (an `UNKNOWN` fact may
  have none) against its declared source: the application text or a specific answer
  round. An invented quotation is rejected.
  This does *not* prove the fact is right: a real quotation can still be attached to
  the wrong fact. That was observed in the live evaluation
  ([TASK-039](docs/tasks/TASK-039.md)), so a person confirms every fact.
- **The loan schedule is not AI output.** Java computes the annuity schedule of the new
  loan and saves it; the AI report only refers to it. An `UNKNOWN` required fact can never
  produce `RECOMMEND_FOR_REVIEW`.
- **Paid calls are bounded.** A durable local budget (default USD 5) is reserved before
  any provider send. If the outcome of a send is unknown, the reserve is kept. Normal
  startup and CI make no paid calls. See [AI integration](docs/ai/integration.md).
- **The real model was evaluated, with honest results.** The project defines a
  12-scenario evaluation corpus ([guide](docs/ai/semantic-evaluation.md)). Live runs
  covered it only in part, including a text with unrelated content. They ended at 56
  operations and USD 0.197821 settled *estimate* (not a provider invoice). They recorded
  mismatches, such as a wrong-fact citation and an extra stop factor. They did not show
  that every scenario passes. See [TASK-039](docs/tasks/TASK-039.md) and the
  [requirements evidence table](docs/requirements-evidence.md).
- **Roles under owner control.** An architect plans and accepts, an executor implements,
  independent reviewers read the final diff, and the owner approves publication. See the
  [engineering standard](docs/AI-Assisted-Engineering-Standard.md) and [AGENTS](AGENTS.md).

### DEMO versus REAL

- **DEMO** (default, no key): answers and analyses are *prepared fixtures* that match
  exact inputs. Nothing is interpreted and no model is called.
- **REAL** calls OpenAI only on explicit actions and is never used by the demo below.
  Observations of REAL behavior exist only in the evaluation records linked above.
- Every verdict is a **preliminary** opinion, not an approval or refusal.

### Clean-start DEMO (about 5 minutes)

Demo video (DEMO mode, no voice, ~4 min): <https://youtu.be/3-WO9o00yIQ>

```powershell
$env:LOAN_AI_MODE = 'DEMO'                  # force DEMO even if OPENAI_API_KEY is set
$env:APP_PORT = '8094'
docker compose -f compose.yaml -p bla-demo down --volumes   # only the project named bla-demo
docker compose -f compose.yaml -p bla-demo up --build -d
```

Run these from the repository root. Always pass both `-f compose.yaml` and `-p <name>`:
they take the file and the project name from the command line, not from an inherited
`COMPOSE_FILE` or `COMPOSE_PROJECT_NAME`, so the commands cannot touch any other project
or volume. Choose a name and a free port of your own.

Open <http://localhost:8094> once `/actuator/health` reports `UP`. Details are in the
[DEMO walkthrough](docs/demo-web.md); the recording plan is the
[video script](docs/demo/video-script.md).

| Verdict | Route (DEMO) | Screenshot |
| --- | --- | --- |
| `RECOMMEND_FOR_REVIEW` | **Быстрый пример: пекарня** → assistant → confirm → result; then manager takes and closes | [04](docs/demo/screenshots/04-verdict-recommend.png), [06](docs/demo/screenshots/06-manager-detail-closed.png) |
| `INSUFFICIENT_INFORMATION` | **Полный пример: мастерская** → answer «Не знаю» → confirm → result | [08](docs/demo/screenshots/08-verdict-insufficient.png) |
| `NOT_RECOMMENDED` | Bakery example, but change *Цель кредита* to `Личный отпуск` before continuing | [10](docs/demo/screenshots/10-verdict-not-recommended.png) |

Manager list at 1360 px: [05](docs/demo/screenshots/05-manager-list-1360.png).

### Кратко по-русски

Видео демонстрации (режим DEMO, без озвучки, около 4 минут): <https://youtu.be/3-WO9o00yIQ>

Это учебный помощник по заявкам малого бизнеса. ИИ предлагает факты, в том числе денежные, с
цитатами, а Java проверяет каждую предоставленную цитату (у неизвестного факта её может
не быть) по указанному тексту или ответу; выдуманную цитату система отклоняет, но
настоящая цитата всё же может относиться не к тому факту, поэтому факты подтверждает
человек. График платежей нового кредита рассчитывает Java. Платные вызовы ограничены
бюджетом. В режиме DEMO используются подготовленные ответы без модели; результат всегда
предварительный и не является решением банка. Запуск: команды выше, затем
[сценарий показа](docs/demo/video-script.md).

Лицензия: MIT, см. [LICENSE](LICENSE).

## Requirements

- Docker Desktop with Docker Compose v2.
- Java 21 and PowerShell 7.4 or newer, only for running Maven and the verification
  scripts outside Docker (see [development](docs/development.md)).
- Internet access on the first Maven Wrapper and Docker image downloads.

The application uses Spring Boot 3.5.16, Maven Wrapper and PostgreSQL 17.12. DEMO mode
needs no API key. Roles in the web interface are educational: there is no authentication.

## Run

```powershell
$env:LOAN_AI_MODE = 'DEMO'
$env:APP_PORT = '8096'
docker compose -f compose.yaml -p bla-local up --build -d
```

The application listens on `127.0.0.1:$APP_PORT` (default 8080 if unset); pick a free
port. Spring Boot serves the Russian web
interface and the REST API on the same origin; no Node/npm is needed. PostgreSQL is
not published on the host. Check readiness with `/actuator/health`, which must report
`"status":"UP"`.

```powershell
docker compose -f compose.yaml -p bla-local down            # keeps the named database volume
docker compose -f compose.yaml -p bla-local down --volumes  # permanently deletes this project's database
```

A different project name (`-p`) means a different database. Copy `.env.example` to
`.env` for local settings; `.env` is ignored by Git.

## Tests

```powershell
.\tools\verify-all.ps1
```

This runs the full local verification (`tools/verify.ps1`: Maven `clean verify`,
OpenAPI checks, secret-filter checks), then the browser suite
`.\mvnw.cmd -B -Pui-e2e verify`. GitHub Actions runs the same checks as the separate
`verify` and `ui-e2e` jobs. Both must pass. Normal tests and CI make no paid AI calls.
Details and troubleshooting: [development](docs/development.md) and
[API verification](docs/api/verification.md).

## REAL mode and budget

`LOAN_AI_MODE=REAL` with a server-side `OPENAI_API_KEY` uses the pinned OpenAI adapter
only on explicit actions; there is no fallback to DEMO, and the key never enters the
browser or Git. Paid sends are limited by a durable local budget (default USD 5)
that is reserved before each send. Pricing, timeouts, error kinds, the manual smoke
command and how to change the limit are in [AI integration](docs/ai/integration.md).
Paid runs need a separately approved scope and budget.

## Database recovery

Backup, restore into a new empty volume, schema upgrade and returning to the previous
version are described in [database recovery](docs/database-recovery.md).

## Project documentation

- [Requirements](docs/requirements.md) and the [evidence table](docs/requirements-evidence.md).
- [Architecture](docs/architecture.md) and [decisions](docs/decisions.md).
- [Project status](docs/project-status.md) and [technical debt](docs/technical-debt.md).
- [DEMO walkthrough](docs/demo-web.md), [video script](docs/demo/video-script.md).
- [Development and verification](docs/development.md).
- API contracts: [`docs/api/`](docs/api/), including the
  [OpenAPI specification](docs/api/openapi.yaml).
- [AI integration](docs/ai/integration.md) and
  [semantic evaluation](docs/ai/semantic-evaluation.md).
- [Engineering standard](docs/AI-Assisted-Engineering-Standard.md); task history in
  [`docs/tasks/`](docs/tasks/).

License: MIT, see [LICENSE](LICENSE).
