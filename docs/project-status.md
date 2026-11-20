# Project Status

## Current status — 2026-11-20

This section is current. Earlier milestone sections are historical records.

- Owner accepted [TASK-026](tasks/TASK-026.md) as a completed controlled pilot with
  open dialogue defect TASK-026-KNOWN1. This accepts evaluation evidence, not an
  S12 semantic PASS or universal AI quality. Publication and CI are verified:
  owner-provided GitHub Actions screenshot shows Verify #56 green on `main` for
  merge `5abc853ee9d5645a84f171f54ad75b277a35fe4f` (2026-11-19).
- Checkout: `D:\IdeaProject\business-loan-assistant`, on local task branch
  `codex/task-027-backend-controlled-clarification-topics` for TASK-027 publication
  preparation. The TASK-026 CI evidence is the owner's GitHub Actions screenshot
  for `5abc853ee9d5645a84f171f54ad75b277a35fe4f`; an unauthenticated check-runs
  API request returned 404.
- Reviewed FIX-1 adds analysis schema v2; FIX-2 adds dialogue instruction v3;
  FIX-3 adds bounded validation diagnostics. Final local gates: clean verify/package
  308 backend tests, 40 browser E2E; OpenAPI 22 self-tests / 165 schemas / 2187 fresh
  responses; secret-filter 99 and package checks 31. Independent FIX-3: No findings.
- S01 received positive owner evaluation; v3 S02 asked revenue and incorporated the
  exact answer. S04 preserved UNKNOWN but asked a possibly redundant question;
  canonical corpus-v1 scoring remains disputed in its addendum.
- TASK-026-KNOWN1: S12 repeats an obligation-payment question after explicit
  unavailable-information answer S12-A2. Last operation technically succeeded and
  retained UNKNOWN facts, but useful progress failed. No fourth answer, confirmation
  or S12 analysis. The earlier INVALID_RESPONSE cause remains unknown.
- For TASK-026, stop paid prompt retries. TASK-027 was separately scoped and owner-
  approved for deterministic question-topic/progress/stopping control.
- Accounting: 18 operations, zero RUNNING, one UNKNOWN; settled estimates USD0.049440
  plus preserved UNKNOWN reserve USD0.894912 = USD0.944352 of original USD2.
  These are application estimates/reservations, not a reconciled provider invoice.
- Isolated runtime now verified PID 25500 on 8093, rebuilt from accepted TASK-026
  HEAD, same `bla_task026_pilot` database, health UP.
  Preserve answers, operation history and UNKNOWN reservation. Protect DEMO8092,
  Compose `bla-task023` and volume `bla-task023_postgres-data`.
- TASK-026 is closed after publication and green CI for the exact merge commit.
  TASK-027 implements backend-controlled one-question-per-topic dialogue. The
  owner approved this rule and authorized the source transfer to Claude Code;
  local implementation is complete, with focused checks passed. The documented Corretto
  21.0.13 JDK was found. Java tests passed (317, zero failures/errors/skips);
  focused migration/demo tests passed (9); OpenAPI passed on fresh captures (22
  self-tests, 165 schemas, 2,186 HTTP responses); browser E2E after the
  sufficiency normalization passed (40, zero failures/errors/skips). A later
  final browser E2E after the DEMO fixture rename passed (40, zero failures,
  errors or skips). Final screenshots at 1360px and 320px were
  inspected: wrapping is readable with no horizontal overflow.
  Secret-filter 99 and packaging 31 passed. After explicit owner authorization,
  `tools/verify.ps1` completed successfully with JDK 21: clean Maven verify,
  OpenAPI 22 self-tests / 165 schemas / 2,186 actual responses, secret-filter 99
  and packaging 31. Its first run exposed 40 read-only generated resources under
  `target/classes`; every copy matched its tracked source by SHA-256, so only those
  generated attributes were cleared before the successful clean run. The pilot was
  restarted on 127.0.0.1:8093 from a bootable build of accepted HEAD
  `5abc853ee9d5645a84f171f54ad75b277a35fe4f`, using the same isolated
  `bla_task026_pilot` database; `/actuator/health` reports UP. No provider request
  was made. The prior file at the JAR path was a thin, non-executable archive, so
  the restarted artifact was rebuilt from that accepted HEAD. The
  owner-provided Claude Code usage screen showed 12% session and 37% weekly usage;
  earlier `--max-turns` values were our own run limits, not Claude subscription
  limits. DeepSeek review API spend is separate. The read-only OpenCode reviewer
  profile defaults to `low` with a 24-step cap. The earlier patch review at
  `5F3E0C6A…E8F5B` returned findings; later review at `19D147A9…59A4D71` confirmed
  the double-advance guard but found a `sufficient`/CONFLICT mismatch and missing
  operation-history assertions. Both were corrected in the current source.
  DeepSeek's read-only review through commit `210c2a9` found no code defect and
  identified stale branch status and wording that conflated pre-V12 schema fallback
  with V12 legacy rows; these were clarified in commit `1aea165`. A follow-up review
  of the full branch diff through `1aea165`, SHA256
  `6B66C06F03D3A61732542DBC0200B091782BB8B3F50DB0E64EE38D829DAA3F34`, found no
  functional defect and identified two more documentation inaccuracies, corrected
  in `82988fb`. On Java 21 the exact `mvnw -B -Pui-e2e verify` run executed 40 UI
  tests with zero failures/errors/skips, then failed only in Spring Boot repackage:
  live pilot PID 25500 holds the target JAR. The pilot health endpoint is UP.
  `tools/verify.ps1` had independently completed successfully, including packaging
  checks. The reviewer did not run tests; final review of the corrected diff is
  pending.
  Codex independently searched the full source tree for obsolete fixture constants
  and the validator for hard-coded response counts; none were found. The architect
  accepts the local TASK-027 implementation against the approved criteria. The
  owner authorized publication on 2026-11-20. Core implementation and acceptance
  commits `db3e9ab`, `008c4c6`, `e73f8bd` and `210c2a9`, plus documentation
  follow-ups `1aea165` and `82988fb`, are on local task branch
  `codex/task-027-backend-controlled-clarification-topics`; branch/main publication
  and TASK-027 CI remain pending. The Codex sandbox
  caused the prior user-log failure, while a native-permission diagnostic succeeds.
  The first high run ended at output length without a report. Earlier completed
  OpenCode charges were about $0.0596; two failed attempts and later review calls
  have not been reconciled. Preserve that additional spend as UNKNOWN. A later
  review of commit `db3e9ab` found no code defect and one low status-document
  contradiction; this follow-up corrects that record. Mandatory clean verification
  and architect acceptance are complete. Owner authorized publication; branch/main
  publication and TASK-027 CI remain pending.
  Preserve the existing pilot UNKNOWN reservation and protected DEMO resources.
  Accepted process guidance does not waive mandatory verification gates.

Detailed evidence remains outside code at
`C:\Users\Gulfira\.codex\visualizations\2026\11\17\01a1ea18-5944-7da2-a0f5-e367374c294c`:
`TASK-026-FIX-3/final-verification-ru.md`, source manifest and independent review;
`TASK-026-S12-diagnostics-1/result-ru.md`, outcome and budget/history snapshots;
`TASK-026-regression-v3` retains prior failures and partial evaluation reports.
Acceptance and publication preparation: `TASK-026-publication`.
Recheck live state before consequential actions. Never include credentials.

## TASK-021 entrepreneur journey — implementation and local verification

The entrepreneur journey extends the existing static client with combined
assistant gestures, explicit confirmation/analysis, persistent drafts,
version-aware context selection, correction preview/editor and the selected
review's CLOSE comment. See [TASK-021](tasks/TASK-021.md). Independent exact-SHA
review and architecture acceptance remain required; this is not closure or
publication. The external handoff records actual verification and the tested tree.
Manager workspace redesign and the full new teaching story remain TASK-022/023.

USER-FIX-1 addresses the two diagnosed DEMO stops and moves history/technical context behind the current task. The owner approved one exact prepared bakery analysis case; existing cases and matcher/provider rules remain unchanged. Independent technical review of the full TASK-021 diff is still pending.

## TASK-020 accepted base

Immutable fact correction chains, V10 PostgreSQL guards, correction preview/live
context and manager eligibility are implemented. The supplied TASK-021 assignment
confirms TASK-020 closed/published with exact-SHA CI PASS at
`1f03e193651e352634f4e581251e9d555c020288`. See [TASK-020](tasks/TASK-020.md).
TASK-019 and TASK-020 were already closed/published at the supplied base.
Historical implementation notes below do not request repeated acceptance.


## TASK-019 local implementation

The Russian entrepreneur and manager web interface is implemented in Spring static
resources, with exact JSON, explicit confirmation/analysis, saved reports/schedules,
historical materials and concrete-request replay. GET /api/ui/config exposes only
the actual server mode. See [TASK-019](tasks/TASK-019.md) and the [DEMO](demo-web.md).
Backend/HTTP/OpenAPI verification and browser E2E have separate commands/CI jobs.
Independent review and acceptance of the final local commit remain pending; no
push/merge or reviewer launch is part of implementation. Earlier sections below
describe preceding milestones; TASK-018 has been accepted by the owner.

## Current TASK-018 implementation

Manager REST review is implemented for one review per successful analysis, with
V9 append-only actions, exact durable replay, historical materials and independent
reviewStatus. See [manager review](api/manager-review.md) and [TASK-018](tasks/TASK-018.md).
Independent review and acceptance of the exact local SHA are pending. UI,
authentication and real-model semantic evaluation remain outside this milestone.
The TASK-017 statement below describes the preceding milestone.

## Current TASK-017 status (SPEC-REVISION 2)

Credit analysis now has POST/list/get, REAL/DEMO adapters, saved product terms and Java repayment schedules, V8 persistence, shared recovery/budget and exact replay. Manager actions, UI and real-model semantic evaluation remain pending. See [credit analysis](api/credit-analysis.md). Statements under the earlier milestone sections below describe those historical stages.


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

TASK-007 adds an isolated monthly-RUB-revenue extraction interface and official
OpenAI SDK 4.101.0 adapter with versioned instruction/schema, exact result
validation, bounded retries/timeouts, safe errors/metadata and a gated manual
smoke entry point. The replacement of unavailable 4.104.0 was approved by the
architect through the user. The model is pinned to gpt-5.4-mini-2026-03-17.
Normal startup and CI never make AI calls and require no key. There is still no
clarification, confirmation, analysis, manager workflow, authorization, role
switch or UI. A positive real smoke was reported
by the user on 2026-11-13; the executor did not independently verify it.

TASK-009 implements TASK-008's application-linked monthly revenue extraction
operation: POST/GET, DEMO/REAL, V4 persistence, PostgreSQL budget reservation,
terminal settlement and 60-second DB-time recovery. The operation reads an
immutable version and does not change draft data or verdict. Independent review
and architect acceptance remain pending.

## Verification and acceptance

On 2026-11-13, TASK-007 Java 21 clean verify passed 33 tests with no failures/errors/skips (17 existing and 16 new AI/gating tests).
The OpenAPI check passed all 30 Schema Objects, 252 freshly captured responses,
and 8 validator regressions, including lossless Decimal and historical-path selection.
A populated V2 database was migrated and served over HTTP; snapshots, exact
money/text/time, keys and original POST replay after editing were preserved.

TASK-006's isolated Compose restart scenario is retained and rerun for TASK-007.
Current results and exact commands are recorded in [TASK-007](tasks/TASK-007.md).
Historical evidence is in [TASK-006](tasks/TASK-006.md); generated reports remain under target/.
No user volumes were removed. CI uses the same commands; it has not been
published or run remotely for TASK-007.

The executor's commit awaits independent review and architect acceptance.
No merge or publication is included in executor work.

## Constraints and next work

Later work includes confirmed immutable versions, bounded clarification,
analysis, manager workflow, UI, reliability/cost controls and real-model
validation of the pinned OpenAI model/SDK. Positive int32 dataVersion cannot
advance past its maximum.

The target API budget is $5–10; adequacy is not guaranteed. Define call, input
and spending limits and manual AI scenarios. Add backup/upgrade instructions
before project completion. Exactly-once API billing cannot be guaranteed after
ambiguous outcomes. This is a fictional educational aid, not final lending.

See requirements.md, architecture.md and decisions.md.

TASK-007 has a user-reported positive real smoke: monthlyRevenueRub=900000,
one send, 245 input tokens and 35 output tokens, duration PT6.4688021S.
Estimated usage cost is $0.00034125, not a confirmed billing charge. No paid
call was repeated by the executor for this documentation update. The original
two-send reserve was $0.011 against the $0.05 target; general application-wide
budget accounting remains future work. See [AI integration](ai/integration.md)
and [TASK-007](tasks/TASK-007.md) for provenance and Windows secret handling.

## TASK-011 — initial internal business-facts adapter

Implemented four-fact source extraction, immutable internal types, versioned
instruction/schema, strict server validation and reuse of the bounded official
SDK transport. No expanded public REAL launch, dialogue, persistence or
confirmation is connected. Monthly extraction behavior and budget remain intact.
Java 21 clean verify and OpenAPI self-test with fresh HTTP captures pass locally;
exact results and limits are in [TASK-011](tasks/TASK-011.md). No paid call was
made. TASK-011 was subsequently accepted after FIX-1 per the TASK-012 handoff.

## TASK-012 — persisted fact collection attempts

Implemented attempt POST/list GET/single GET with V5 persistence, immutable
creation replay, scoped keys, bounded PostgreSQL application locks and atomic
supersession on content-changing PUT. Multiple attempts per current version are
supported. Reads are consistent and do not call AI or recover expired operations.
Advance, questions/answers, sufficiency, confirmation, analysis and UI remain
planned. TASK-011 is accepted through FIX-1 per the TASK-012 handoff; its earlier
pending labels above and in historical reports describe those earlier checkpoints.
TASK-012 is locally implemented; independent review and architect acceptance
remain pending. See [TASK-012](tasks/TASK-012.md) for exact verification evidence.


TASK-013 adds an explicitly constructed internal dialogue model adapter with full
saved question/answer context and validated facts/question/sufficiency proposals.
It is not connected to public advance, answers or confirmations; those remain
planned. See [integration](ai/integration.md) for trust and resource boundaries.

TASK-022: manager flow locally implemented; verification recorded in the external handoff; acceptance and closure pending.

TASK-023: guided workshop DEMO scenario accepted by the architect including FIX-1 and FIX-2 (`sufficient` redefined, REAL instruction v2, DEMO v1, two analysis records, UI examples and substitutions, workshop recovery). Accepted code HEAD `70e02ae637be6305bcd5e2b463a7590a1388dc61`. Open deferred debts: provider usage accounting, N+1 reads in fact-attempt listing, unified color palette (see [technical debt](technical-debt.md)).
