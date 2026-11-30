# Business Loan Assistant

A fictional, educational assistant for small-business loan applications. An
entrepreneur describes the business, an AI helper proposes structured facts, the
entrepreneur confirms them, and a manager reviews a **preliminary** opinion. It is
not a bank decision and no real lending happens.

## Why this project is interesting

- **AI proposes, Java verifies.** The model proposes each fact together with a
  quotation. Java checks every quotation against its declared source: the
  application text or a specific answer round. An invented quotation is rejected.
  This does *not* prove the fact is right: a real quotation can still be attached to
  the wrong fact. That was observed in the live evaluation
  ([TASK-039](docs/tasks/TASK-039.md)), so a person confirms every fact.
- **Money and schedules are never AI output.** Java computes the annuity schedule and
  saves it; the AI report only refers to it. An `UNKNOWN` required fact can never
  produce `RECOMMEND_FOR_REVIEW`.
- **Paid calls are bounded.** A durable local budget (default USD 5) is reserved before
  any provider send. If the outcome of a send is unknown, the reserve is kept. Normal
  startup and CI make no paid calls. See [AI integration](docs/ai/integration.md).
- **The real model was evaluated, with honest results.** A 12-scenario corpus was run
  against the real model, including a text with unrelated content. The runs ended at 56
  operations and USD 0.197821 settled *estimate* (not a provider invoice). They recorded
  mismatches, such as a wrong-fact citation and an extra stop factor. They did not show
  that every scenario passes. See [TASK-039](docs/tasks/TASK-039.md), the
  [evaluation guide](docs/ai/semantic-evaluation.md) and the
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

```powershell
docker compose -p bla-demo down --volumes   # only your own demo project
$env:APP_PORT = '8094'
docker compose -p bla-demo up --build -d
```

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

Это учебный помощник по заявкам малого бизнеса. ИИ предлагает факты с цитатами, а Java
проверяет, что цитата действительно есть в указанном тексте или ответе; выдуманную цитату
система отклоняет, но настоящая цитата всё же может относиться не к тому факту, поэтому
факты подтверждает человек. Расчёт графика платежей делает Java. Платные вызовы ограничены
бюджетом. В режиме DEMO используются подготовленные ответы без модели; результат всегда
предварительный и не является решением банка. Запуск: команды выше, затем
[сценарий показа](docs/demo/video-script.md).

## Web interface (TASK-019)

Run `docker compose up --build -d`, then open [http://localhost:8080](http://localhost:8080).
Spring Boot serves both the Russian HTML/vanilla JavaScript interface and the REST
API on the same origin. No Node/npm, browser extension, separate UI server or CDN
is required. See the exact [DEMO walkthrough](docs/demo-web.md).

As entrepreneur, fill the seven fields (or use **Быстрый пример: пекарня** / **Полный пример: мастерская** in DEMO), create
the draft, start an attempt and explicitly process it. Save an answer, then process
it separately. Review the editable facts, explicitly confirm, then separately request
the recommendation. Saved reports include immutable terms and the complete schedule.
Switch to **Менеджер**, open the analysis, take it and close with a comment.
The role switch and server demo actors are educational; there is no authentication
or API protection. Manager closure is not a bank approval or refusal.

The header reads `/api/ui/config`, sourced from server `loan.ai.mode`:
DEMO uses prepared answers without OpenAI; REAL calls OpenAI only for explicit
processing/analysis actions and consumes the application's budget. Refresh/open/read
does not call AI. Unknown mode disables AI actions. The client cannot switch mode.

PostgreSQL stores versions, dialogue, confirmations, analyses and manager history.
**Заявки этого браузера** stores only known IDs locally, not the entire database.
Browser storage also retains exact requests for explicit recovery after an uncertain
network outcome; retry uses the same key/body. Form drafts use session storage.
Use the same browser/origin to recover a request; clearing storage removes these
local conveniences, but does not delete server records. No API keys enter storage.

New dependencies: vendored MIT `lossless-json 4.3.3` is runtime JavaScript for exact
JSON numbers ([source/hash/license](src/main/resources/static/vendor/README.md)).
Selenium Java `4.27.0` and Testcontainers Selenium `1.21.4` are test scope only;
Docker Chrome is pinned to `selenium/standalone-chrome:4.27.0-20241204`.
No separate host installation is needed; Maven/Docker resolve test artifacts.

Ordinary `tools/verify.ps1` runs backend/HTTP/OpenAPI checks without a browser.
The separate required browser command is `./mvnw.cmd -B -Pui-e2e verify`
(`./mvnw -B -Pui-e2e verify` on Linux). CI has separate `verify` and `ui-e2e` jobs.
Both must pass before review; see [development](docs/development.md).

## TASK-018 manager review

The manager API lists each successful analysis separately, reads its saved version,
dialogue, confirmation and report, and records TAKE/CLOSE with immutable history and
exact replay. reviewStatus (NEW/IN_PROGRESS/CLOSED) is separate from lifecycle/AI/verdict.
Historical reads remain available; new actions require the current dataVersion.
MANAGER_DEMO is a demo actor, not authentication. CLOSE is not credit approval/refusal.
See the [manager contract](docs/api/manager-review.md). The local implementation
awaits independent review and acceptance.

## TASK-017 current capability (SPEC-REVISION 2)

Confirmed facts can now be analyzed with POST/list/get analyses. GET /api/loan-product provides current fictional loan terms. Default nominal annual rate is 18%, monthly rate 1.5%, ANNUITY/MONTHLY. Java saves the period-based schedule and conditions beside the preliminary AI report. Configure LOAN_PRODUCT_VERSION and LOAN_PRODUCT_ANNUAL_RATE_PERCENT together when changing rate; never reuse a version for different terms. Algorithm/bound changes also require coordinated code/API/migration changes. See [credit-analysis contract](docs/api/credit-analysis.md). Earlier milestone descriptions below are historical.


A local Spring Boot application that creates and edits fictional business loan drafts, keeps immutable version history, persists fact collection attempts, and extracts explicit monthly revenue from a saved version.

## Requirements

- Docker Desktop with Docker Compose v2
- Java 21 (only needed to run Maven outside Docker)
- Internet access on the first Maven Wrapper and Docker image downloads

The application uses Spring Boot 3.5.16, Maven Wrapper, and PostgreSQL 17.12. Default DEMO mode does not require an API key.

## Monthly revenue extraction

Set `LOAN_AI_MODE=DEMO` (default) for prepared responses. Supported exact descriptions are `Месячная выручка — 900000 рублей. Расходы — 600000 рублей` and `Выручка пока не указана.`. Other text produces a saved `FAILED/DEMO_UNSUPPORTED_INPUT` operation. DEMO does not use the network or AI budget.

Set `LOAN_AI_MODE=REAL` and provide `OPENAI_API_KEY` server-side to use the pinned OpenAI adapter. There is no fallback to DEMO. No paid call is made during normal startup or CI. The POST body never contains source text or mode:

~~~http
POST /api/applications/{id}/ai-extractions
Idempotency-Key: <UUID>
Content-Type: application/json

{"dataVersion":1}
~~~

The returned `Location` identifies `GET /api/applications/{id}/ai-extractions/{operationId}`. A matching completed key replays the saved result. Active work is visible only in current draft GET; historical snapshots and saved create/edit responses remain IDLE.

REAL operations reserve $0.604608 before any provider send against a durable local $5 limit. To change that limit explicitly without losing accounting history, connect to the Compose database and execute `UPDATE ai_budget SET limit_usd = 10.000000 WHERE id = 1;` in a transaction. Review existing usage first with `SELECT limit_usd FROM ai_budget WHERE id=1;` and `SELECT accounting_status, reserved_usd, estimated_usd FROM ai_extractions WHERE mode='REAL';`. Startup never rewrites an existing limit. Usage estimates are not provider invoices; unknown possible-send cost retains the full reserve.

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

For backup, restore into a new empty volume, schema upgrade and returning to the previous version, see [database recovery](docs/database-recovery.md).

## Run tests

The foundation and HTTP integration tests start real PostgreSQL containers through Testcontainers, so Docker must be available.

For the complete local verification flow, environment setup and review-package instructions, see [Development](docs/development.md). Run it from the repository root or a Git worktree:

```powershell
.\tools\verify.ps1
```

GitHub Actions runs Maven followed by OpenAPI 3.1 and actual HTTP response-schema validation. See [API verification](docs/api/verification.md) for validator coverage and the Compose restart scenario.

## Project scope

TASK-009 implements application-linked monthly revenue extraction from immutable draft versions. It does not start a dialogue or make a credit decision. Confirmation, manager actions, authorization and UI remain future work.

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

Reading returns 200. Equivalent same-key POSTs replay the original version-1 snapshot and 201, including after edits and restart. Changed data returns `409 IDEMPOTENCY_KEY_CONFLICT`; unfinished same-key work returns `409 OPERATION_IN_PROGRESS`. Invalid input occupies no key.

All seven fields are required and non-null. Strings are stripped before blankness and UTF-16 length checks. Amounts are 300,000–5,000,000 RUB in exact kopecks, term 6–36 months, and age a non-negative int32. Unknown/duplicate properties and wrong types are rejected. See the [contract](docs/api/application-draft.md) for all rules and errors.

## Edit and read history

PUT fully replaces the same seven fields and adds required integer
`expectedDataVersion`. Use a UUID key for each operation and retain it for retries:

~~~bash
curl -i -X PUT http://localhost:8080/api/applications/REPLACE_WITH_RETURNED_UUID \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: 6f6a7890-1234-4abc-8def-0123456789ac' \
  -d '{"expectedDataVersion":1,"businessName":"North Star Bakery","industry":"Food production","businessAgeMonths":0,"requestedAmount":300000.01,"termMonths":6,"loanPurpose":"Additional equipment","businessDescription":"A new bakery. Financial details later."}'
curl -i http://localhost:8080/api/applications/REPLACE_WITH_RETURNED_UUID/versions/1
~~~

A content change returns 200 with version 2; normalized equal fields are a
no-op. Current GET returns the latest version. Historical GET returns that
version's immutable fields and the original creation time. A new operation
with a stale expected version returns `DATA_VERSION_CONFLICT`, even for a
no-op. A completed PUT retry returns its saved response after later edits.
PUT keys are scoped to one application and separate from POST keys.

Flyway V3 copies existing V2 drafts into version-1 history and preserves their
creation keys. V1/V2 remain unchanged. See the [versioning contract](docs/api/application-versioning.md)
and [verification](docs/api/verification.md) for validation, concurrency and
the isolated restart check.

## Persist fact collection attempts (TASK-012)

Use a current DRAFT/IDLE application and a new UUID key:

~~~bash
curl -i http://localhost:8080/api/applications/REPLACE_WITH_APPLICATION_UUID/fact-attempts \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: 6f6a7890-1234-4abc-8def-0123456789ad' \
  -d '{"dataVersion":1}'
curl -i http://localhost:8080/api/applications/REPLACE_WITH_APPLICATION_UUID/fact-attempts
curl -i http://localhost:8080/api/applications/REPLACE_WITH_APPLICATION_UUID/fact-attempts/REPLACE_WITH_ATTEMPT_UUID
~~~

Creation returns 201 and Location with COLLECTING, zero rounds, null facts and
empty history. It makes no model call. Multiple keys can create attempts for the
same version; the collection survives restart. A content-changing PUT marks all
unconfirmed attempts SUPERSEDED; POST retry still returns its original saved
COLLECTING response. Advance, questions, answers and confirmation remain planned.
See the [facts contract](docs/api/business-facts-dialog.md).

## Project documentation

- [Requirements](docs/requirements.md) — agreed product scope and behavior.
- [Architecture](docs/architecture.md) — implemented foundation and planned system shape.
- [Decisions](docs/decisions.md) — key decisions and their rationale.
- [Project status](docs/project-status.md) — implemented work, verification, limits, and next steps.
- [Application draft API behavior](docs/api/application-draft.md) — implemented create/read draft contract.
- [Application draft versioning](docs/api/application-versioning.md) — implemented edit and historical-version contract.
- [OpenAPI specification](docs/api/openapi.yaml) — implemented OpenAPI 3.1.0 contract.
- [TASK-001](docs/tasks/TASK-001.md) — technical foundation task.
- [TASK-002](docs/tasks/TASK-002.md) — documentation baseline task.
- [TASK-003](docs/tasks/TASK-003.md) — application draft API contract task.
- [TASK-004](docs/tasks/TASK-004.md) — application draft API implementation and verification.
- [TASK-005](docs/tasks/TASK-005.md) — draft versioning contract and verification plan.
- [TASK-006](docs/tasks/TASK-006.md) — draft versioning implementation and verification.

## Manual OpenAI extraction check (TASK-007)

The official SDK is pinned to 4.101.0 after approved replacement of unavailable
4.104.0. The model is gpt-5.4-mini-2026-03-17. Normal startup and clean verify
never call OpenAI, even with a key present; all AI tests use a local HTTP stub.
The user reported a successful real smoke on 2026-11-13. This user-run result
was not independently rerun or verified by the executor; see the integration record.

After privately setting OPENAI_API_KEY in a Java 21 PowerShell process, the
separate opt-in command is:

~~~powershell
.\tools\smoke-task007.ps1 -EnablePaidCall
~~~

This makes one logical extraction of a fixed fictional example, with at most
two sends. The conservative estimate is $0.011 for two sends, below the $0.05
smoke target, not an enforced application-wide spending cap. Read
[AI integration](docs/ai/integration.md) for prices, timeouts, error kinds,
secret handling and the complete command setup; see [TASK-007](docs/tasks/TASK-007.md)
for verification and the remaining real-model acceptance step.
