# Architecture

## TASK-020 correction chains and eligibility

V10 extends fact_confirmations with an immutable nullable predecessor link,
partial root/successor/key uniqueness, composite chain binding and insert guards.
FactCorrectionService validates immutable intent/provenance, replays before live
checks and serializes new successors through the shared application row lock.
It has no provider/recovery/budget dependency and permits existing RUNNING analysis.
FactConfirmationRepository and the recursive live view separate root/current
identity from saved HTTP bytes. Old attempt confirmationId remains the root.

ConfirmationContextService reconstructs unanalyzed successors and advisory launch
availability. Manager projections add eligibility and linked successful reviews;
review status and dataVersion scope remain independent of supersededness.
AnalysisCapability and DemoAnalysisAdapter share the exact prepared matcher.
Production DEMO launches recheck support before reservation. Existing analysis
finalization remains unchanged so in-flight ancestors finish into history.
See [contract](api/fact-corrections.md); no new correction editor is included.


## TASK-019 same-origin interface

Spring serves buildless HTML/CSS/ES modules alongside the existing REST controllers.
The only added endpoint, GET /api/ui/config, projects loan.ai.mode without provider,
database or recovery dependencies. The role selector is navigation, not authorization.
Hash routes retain application/attempt/report identity; render generations discard
late reads from a previously selected screen, including canonical URL changes.

The API module reads response.text() through vendored lossless-json. Financial
values/candidates remain exact objects and text decimal inputs; only bounded known
integers are converted to Number. Reports/terms/schedules render saved server data.
DOM nodes use textContent/text nodes, never user-controlled HTML.

Before a mutation, the command module persists method, relative URL, UUID key,
serialized body and screen context. Uncertain outcomes remain explicitly replayable
after refresh, including 202 operation linkage. There is no background mutation
queue or automatic POST retry. Limited read-only polling only observes saved state.
After terminal replay the UI rereads live materials, so replaying TAKE after CLOSE
cannot roll the screen back. Storage failure before reservation prevents sending.

Proposals, editable review forms and immutable confirmations are distinct. Confirmation
and analysis are separate human actions. Draft and manager conflict refreshes preserve
input and require explicit acknowledgement before rebasing expectations. Original
answer text is submitted without trim. PostgreSQL invariants and business algorithms
are unchanged; one named exact DEMO analysis case connects the prepared walkthrough.

## TASK-018 manager review

ManagerReviewController/Service/Repository read successful analyses and their saved
bindings. The list is one SQL projection without full reports/dialogues. Materials
reuse public application/attempt/confirmation/analysis structures under read-only
REPEATABLE_READ. Manager state derives from append-only actions independently for
each analysis; no mutable workflow aggregate or application state changes are needed.

Commands validate before replay, recheck durable replay after the shared bounded
application lock and atomically insert action/key/201 HTTP result. No AI, recovery,
budget or active-product dependency participates. V9 guards exact successful-analysis
binding and transitions, rejects history/result mutations and requires a completed
replay row at commit. History uses a unique order for timestamp ties. Historical
reads/replay survive PUT/restart; new historical actions fail. See [contract](api/manager-review.md).

## Current credit-analysis extension (TASK-017 SPEC-REVISION 2)

The credit package separates product policy/configuration, immutable version registry, pure BigDecimal annuity calculation and analysis orchestration/persistence. The ai package owns SDK-free analysis input/report, strict validator and REAL/explicit DEMO adapters. V8 binds each operation to confirmation/version, immutable product and saved plan; one shared RUNNING index and budget cover all purposes. Explicit analysis finalization participates in existing recovery without circular service dependencies. GET never recalculates or recovers. Earlier milestone descriptions below are historical. See [contract](api/credit-analysis.md).


## Runtime and persistence

One Java 21 / Spring Boot 3.5.16 application runs with PostgreSQL 17.12.
Compose publishes the application on loopback and keeps PostgreSQL private.
Datasource settings come from environment variables; a named volume retains data.
Flyway owns the JDBC tables. Hibernate retains ddl-auto=validate for its mappings.

V1 creates project metadata. V2 creates application_drafts and creation keys.
V3 relaxes the version-1 restriction, backfills application_versions without
transforming fields, and adds edit keys. V1 and V2 are unchanged.

application_drafts is the current representation: stable UUID, original
createdAt, latest fields and dataVersion. application_versions stores complete
immutable representations keyed by (id, data_version); an UPDATE/DELETE trigger
rejects snapshot mutation. A deferred composite FK requires the current version
to exist at commit. The snapshot FK back to the application is immediate.

Creation keys retain their existing application association and gain a fixed
result_version of 1. Edit keys use (application_id, idempotency_key), store the
request's expected version and reference the completed result snapshot.
Comparing its seven fields plus expected version recognizes exact normalized
PUT retries. A no-op references the existing snapshot. No response is rebuilt
from mutable current data. Fixed status/Location come from the HTTP contract.

## Request path

Strict Jackson parsing rejects unknown/duplicate properties, wrong types and
trailing tokens. The PUT deserializer removes expectedDataVersion as BigInteger
and delegates the seven business fields to the unchanged TASK-004 deserializer.
The shared validator strips strings, checks UTF-16 length and lossless PostgreSQL
storage, and validates exact BigDecimal bounds/kopecks without double or rounding.
PUT range-checks expectedDataVersion before any key lookup, including int32 overflow.

The controller checks UUID/header/path syntax and invokes the transactional service.
Current GET reads application_drafts. Historical GET checks application existence,
then reads the requested snapshot with its own fields and original createdAt.
ApiExceptionHandler returns the existing safe error envelope. No operation invokes AI.

## Transactions and bounded concurrency

Creation keeps the TASK-004 READ COMMITTED mechanism: reserve the creation UUID
key with INSERT ON CONFLICT, insert the draft and snapshot, then commit.
A deferred creation-key FK requires its version-1 result. Existing keys load
version 1 and compare normalized fields. POST therefore replays its original
201 and Location even after edits.

For a new PUT key, an independent short transaction first locks the application
and commits recovery of an expired AI extraction, if present. A completed edit
key can replay its saved response before this phase. The edit action then uses
one READ COMMITTED transaction:

1. Reserve the scoped key with INSERT ON CONFLICT. A conflicting committed key
   loads its result and compares normalized fields and expected version.
2. A new operation locks the current application with SELECT FOR UPDATE.
3. Check DRAFT/IDLE and expected version against the locked current row.
4. For a content change, update current fields and append the next snapshot.
   A no-op leaves both unchanged.
5. Store the result-version reference and commit before emitting HTTP 200.

Key reservation uses transaction-local lock_timeout=10ms; a blocked unique-key
insert yields 409 OPERATION_IN_PROGRESS and rollback. It is reset after reservation.
The application lock and subsequent edit SQL use lock_timeout=3s. If another
operation commits within this bound, READ COMMITTED locks its updated row:
a content change makes the waiting expected version stale; a no-op leaves it
usable. A row-lock timeout also returns OPERATION_IN_PROGRESS and rolls back
the reservation. These bound database lock waits, not total HTTP latency.

All coordination is PostgreSQL uniqueness, row locks and transactions, across
processes and restarts. Rollback removes reservations, snapshots and mutations.
There is no committed PROCESSING state, JVM lock, hash or recovery worker.
Positive int32 versions cannot advance past 2147483647; a content change there
returns DATA_VERSION_CONFLICT while a no-op remains possible.

## Verification and scope

Real HTTP/PostgreSQL tests preserve the TASK-004 regressions and cover history,
saved operation replay, version validation, scoped keys, rollback at writes,
and bounded waits. Latches and observed PostgreSQL lock waits control concurrent
tests without sleep-based races. A separate test migrates a populated V2 database,
starts the real HTTP server on V3, edits it and verifies original POST/history reads.

The existing isolated OpenAPI tool checks actual raw HTTP responses, including
PUT and historical paths, with lossless Decimal parsing and negative regressions.
CI runs Java 21 clean verify followed by the validator. An isolated Compose
scenario checks replay after real process restart with its volume retained.

Draft create/edit/read/history, monthly revenue extraction, fact attempt create/list/get and health exist.
Clarification, confirmation, analysis, manager actions, authorization and UI
remain future work in requirements.md and decisions.md.

TASK-010 specifies the future [business facts and dialogue contract](api/business-facts-dialog.md):
attempts bind to immutable draft versions, accepted answers count at most five
rounds, and explicit confirmation creates an immutable fact snapshot. This is
documentation only; no new endpoint or table is implemented by TASK-010.

## Isolated extraction adapter (TASK-007)

MonthlyRevenueExtractor exposes only domain result/error/metadata types.
OpenAiMonthlyRevenueExtractor owns the official SDK 4.101.0 and versioned
monthly-revenue instruction/schema. It is constructed only by a separate
explicit manual smoke entry point or loopback HTTP tests, with no Spring bean
or HTTP path. Production URL is fixed; tests always use a fictional key.
The response is parsed with exact BigDecimal and checked independently of
Structured Outputs. There are at most two send attempts and a shared 25s
network operation budget. No persistence or application state is involved.
A positive real smoke was reported by the user on 2026-11-13; the executor did
not independently verify it. See [integration](ai/integration.md).

## Application-linked extraction contract (TASK-008)

The documentation-only TASK-008 contract adds POST and GET paths for a
`MONTHLY_REVENUE_EXTRACTION` operation linked to an immutable application
version. It defines durable scoped idempotency, one active operation per draft,
short transaction boundaries around a provider call outside transactions,
server-selected DEMO/REAL mode, a 60-second database-time active lifetime,
terminal recovery, and persistent atomic REAL budget reservation. OpenAPI records
that only current GET may show `aiStatus=RUNNING`; create/edit saved responses
and historical snapshots require IDLE. A matching same-key POST expires stale
RUNNING work itself before choosing 202/201. Insufficient budget is a
pre-persistence 409 and leaves the key reusable. One atomic finalization check
protects operation, application and reservation from late completions. Since
TASK-007 reports usage for the last response only, a possible unaccounted send
retains the full logical-call reserve. TASK-008 specified the contract; TASK-009
implements it below. See
[TASK-008](tasks/TASK-008.md) and [operation contract](ai/integration.md).

# TASK-009 extraction persistence

The first application-linked AI operation is a narrow monthly revenue extraction
over an immutable draft snapshot. V4 adds `ai_extractions`, its per-application
idempotency constraint and one-RUNNING partial index, and one persistent
`ai_budget` row. No general task engine is involved. A short preflight
transaction recognizes existing keys and commits expiry recovery before a new
POST action. The action takes a fresh application lock and rechecks key,
version, state and budget. PUT uses the same separate recovery/action boundary;
its action rolls back a rejected edit key or snapshot without undoing recovery.
If expiry crosses the phase boundary, the action rolls back and repeats the
recovery phase, up to three action attempts per HTTP request. After a third
failed attempt, a final separate recovery commits before a safe 409
OPERATION_IN_PROGRESS response asks for a new request. No fourth action or
provider send occurs. Reservation, application RUNNING state and operation insertion
commit together; the bounded model call runs outside SQL transactions.
Completion or DB-time expiry takes the same
application → budget → operation lock order and conditionally transitions only
the still-current RUNNING operation. Saved creation/edit responses and
historical snapshots remain IDLE. See [AI extraction](api/ai-extraction.md).

## TASK-011 initial business-facts extraction

`BusinessFactsExtractor` is an internal proposal boundary with immutable input
references and SDK-free results. `OpenAiBusinessFactsExtractor` is explicitly
constructed only and is not connected to Spring or public REAL operations.
A shared narrow `OpenAiExtractionCall` owns the unchanged SDK transport, retries,
response envelope and cleanup for monthly and expanded extraction. Separate
versioned instruction/schema resources and `BusinessFactsResponseValidator`
protect source provenance, exact money, states and claim consistency. No new
routes, tables, dialogue or confirmation are implemented. See
[TASK-011](tasks/TASK-011.md) and [integration](ai/integration.md) for the lossless
wire mapping, resource bounds, semantic limitations and future budget gating.

## TASK-012 persisted fact attempts

V5 adds fact_attempts and immutable fact_attempt_creation_results. Each attempt
references (application_id, data_version) in the existing immutable versions;
there is no copied description. UUID identity, version reference, creation time
and round counters are protected against mutation/deletion. Database constraints
require 0 <= processedRounds <= completedRounds <= 5. This slice permits only
COLLECTING to SUPERSEDED; a later migration must enable the remaining accepted
states with their working workflows. There is no uniqueness constraint on
application/version: multiple independent attempts are intentional.

Creation first recognizes a committed scoped key, then locks the application
with the existing bounded 3s lock and rechecks the key. New work checks current
version and DRAFT/IDLE, inserts the attempt and immutable status/Location/raw JSON
creation result, and commits atomically before the controller emits success.
The result's composite FK ties application, attempt and version together; it is
deferred until commit. Separate creation-result storage makes replay independent
of current state. There is no TTL, AI recovery, provider work or budget lock.
The application lock precedes dependent attempt/result writes and is shared with
PUT. If creation commits first, PUT supersedes it; if PUT commits first, creation
with the previous version rolls back without a key. Content-changing PUT updates
all COLLECTING (and, for future compatibility, AWAITING_ANSWER/SUMMARY_READY)
attempts in the same transaction as snapshot/current/edit-result writes. Its
condition excludes CONFIRMED; no-op, replay and rollback preserve attempts.

Both GETs use read-only REPEATABLE READ: existence and the ordered complete
collection or scoped single attempt come from one consistent PostgreSQL snapshot.
No GET performs recovery or writes. In this slice history arrays are empty and
facts null, rather than fabricated AI results. Existing monthly recovery and
separate PUT preflight transactions remain unchanged. Tests use real HTTP and
PostgreSQL, observed lock waits/latches, deferred commit failure, populated V4
upgrade and new Spring contexts over the retained database. Future advance,
answers and confirmations are still planned.


TASK-013 adds an explicitly constructed internal dialogue model adapter with full
saved question/answer context and validated facts/question/sufficiency proposals.
It is not connected to public advance, answers or confirmations; those remain
planned. See [integration](ai/integration.md) for trust and resource boundaries.
