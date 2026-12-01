# Project Status

## Project outcome

All planned implementation and verification tasks are complete. The
employer DEMO materials are published: the README, a rehearsed route
covering all three verdicts, screenshots, and a video script. Recording the
video is the remaining owner step. See [the script](demo/video-script.md).

### Open items

- **Owner:** record the employer demonstration video.
- **Non-blocking UI debt:** the business name can wrap letter by letter in
  the manager list at 390 and 320 px. The demonstration uses the 1360 px
  list. See [technical debt](technical-debt.md).
- **REAL response quality:** S08 included an inapplicable caveat about
  different periods. In diagnostic S11Y, the purpose quote recurred under
  `UNKNOWN` and the extra disproportionality stop factor conflicted with
  the rationale. S12 inverted a comparison of monthly payment and expenses
  in the summary. These observations remain recorded alongside the
  observed verdicts in [TASK-037](tasks/TASK-037.md) and
  [TASK-039](tasks/TASK-039.md).

## Latest completed task — TASK-043

- [TASK-043](tasks/TASK-043.md) closed through
  [PR #23](https://github.com/nurandroid/business-loan-assistant/pull/23).
  The owner reported green `verify` and `ui-e2e` on merge SHA
  `54077cbb4164f22e307c847ef8df901a073096fa` in
  [main CI](https://github.com/nurandroid/business-loan-assistant/actions/runs/46479119603).

## Previous completed task — TASK-042

- [TASK-042](tasks/TASK-042.md) closed through
  [PR #22](https://github.com/nurandroid/business-loan-assistant/pull/22).
  The owner confirmed `verify` and `ui-e2e` passed on merge SHA
  `eb896fc3ffe25e3f154faffdea9874b84fef79f4` in
  [main CI](https://github.com/nurandroid/business-loan-assistant/actions/runs/46433627871).
  Fact-attempt N+1 reads and the interface palette debt are closed.
  Narrow business-name wrapping is a separate non-blocking observation.

## Previous completed task — TASK-041

- [TASK-041](tasks/TASK-041.md) closed through
  [PR #21](https://github.com/nurandroid/business-loan-assistant/pull/21).
  The owner confirmed green `verify` and `ui-e2e` on merge SHA
  `cbd8f60ab4e3e39f9e7b63cf6b62c65d38f74734` in
  [main CI](https://github.com/nurandroid/business-loan-assistant/actions/runs/46397215670).
  The fifth backup, restore, and schema upgrade rehearsal passed all 37
  checks. The recorded protected inventories were unchanged.

## Previous completed task — TASK-039

- [TASK-039](tasks/TASK-039.md) closed with recorded discrepancies. The
  offline v7 stage was published through
  [PR #19](https://github.com/nurandroid/business-loan-assistant/pull/19)
  and the live stage through
  [PR #20](https://github.com/nurandroid/business-loan-assistant/pull/20).
  The publication report confirms both jobs passed on the
  [main merge SHA](https://github.com/nurandroid/business-loan-assistant/actions/runs/46367745688)
  `324bbc6c95d159bf0690da2e20adff09d9fea4d0`. The combined ledger ended at
  56 operations, USD 0.197821 settled estimate and USD 0 held.

## Previous completed task — TASK-037

- [TASK-037](tasks/TASK-037.md) closed through
  [PR #18](https://github.com/nurandroid/business-loan-assistant/pull/18).
  The owner confirmed `verify` and `ui-e2e` passed on main merge SHA
  `086382f63c0fc1f48a661f2700c152483d53f921`. On
  the v6/v2 continuation S03, S07 and S08–S10 met their expectations. The
  executor then ran `S11Y`; its third dialogue operation was rejected
  (`INVALID_RESPONSE`, `CITATION_MEMBERSHIP`), so S11Y has no verdict and S12
  was not run. The ledger records 26 operations, USD 0.092440 settled estimate
  and USD 0 held. Any further paid execution needs separate owner authorization.
- The PR records the independent-review exemption for the owner-directed
  role edit in `AGENTS.md`. S11Y and S12 were left open at this closeout.
  See TASK-039 for subsequent results.

## Previous completed task — TASK-038

- [TASK-038](tasks/TASK-038.md) closed through
  [PR #17](https://github.com/nurandroid/business-loan-assistant/pull/17).
  Both required jobs passed on the PR and on merge SHA
  `96cf6a8c09dd0c8c454a6e0c436f3c2e21703d9f` in
  [main CI](https://github.com/nurandroid/business-loan-assistant/actions/runs/46245489413).

## Previous completed task — TASK-036

- [TASK-036](tasks/TASK-036.md) closed through
  [PR #16](https://github.com/nurandroid/business-loan-assistant/pull/16).
  Both `verify` and `ui-e2e` passed on the PR and on merge SHA
  `2476fdebd79088d8ace396c7b1062cfbec603881` in
  [main CI](https://github.com/nurandroid/business-loan-assistant/actions/runs/46157454577).

## Previous completed task — TASK-035

- [TASK-035](tasks/TASK-035.md) closed through
  [PR #15](https://github.com/nurandroid/business-loan-assistant/pull/15).
  Both jobs passed on merge SHA `47fa5153cc5ae2fa99722d36b130ffc1488ebf6c`.
  The [requirements evidence table](requirements-evidence.md) is the accepted
  evidence baseline.

## Owner-approved plan to complete the application

Complete these stages in order:

1. **TASK-033 — complete.** Published through
   [PR #13](https://github.com/nurandroid/business-loan-assistant/pull/13).
   Both required jobs passed [on the merge SHA](https://github.com/nurandroid/business-loan-assistant/actions/runs/46027613777).
2. **TASK-034 — complete.** Published through
   [PR #14](https://github.com/nurandroid/business-loan-assistant/pull/14).
   Both required jobs passed [on merge SHA 1e8a5713](https://github.com/nurandroid/business-loan-assistant/actions/runs/46128215044).
3. **TASK-035 — complete.** The table covers every requirement in
   [requirements.md](requirements.md). For each requirement, record the
   supporting task, test, live run, or review, with references and any limits.
   Assign one status: `confirmed` (подтверждено), `partial` (частично), or
   `unconfirmed` (не подтверждено). The resulting table is the basis for final
   acceptance and determines which verification gaps remain.
4. **TASK-036 and TASK-038 — complete.** V12 fact dialogue used instruction
   v6 and schema v2 without provider fields `question` and `sufficient`.
   Pre-V12 compatibility is preserved. Rejected output capture is evaluation-only.
5. **TASK-037 — complete.** S11Y and S12 were left open at closeout and
   were covered in TASK-039.
6. **TASK-039 — complete.** V12 uses v7/v2. The live evaluation is published
   with the S11Y semantic mismatches and other limitations recorded in the task.
7. **TASK-041 — complete.** Documented backup, restore, and schema upgrade,
   and verified them on an isolated database with fictional data.
8. **TASK-042 — complete.** Batched fact-attempt reads and unified the
   interface palette before the final demonstration.
9. **TASK-043 — complete.** Rehearsed the clean-start DEMO and published the
   README, screenshots and recording script. The owner records the video.

## Current status

- [TASK-032](tasks/TASK-032.md) closed through
  [PR #11](https://github.com/nurandroid/business-loan-assistant/pull/11).
  Both jobs passed [on merge SHA 4b44ee2](https://github.com/nurandroid/business-loan-assistant/actions/runs/46004325311).
- TASK-031's offline scope is published through
  [PR #10](https://github.com/nurandroid/business-loan-assistant/pull/10), with both
  gates green [on the merge SHA](https://github.com/nurandroid/business-loan-assistant/actions/runs/45971260176).
- [TASK-030-S12](technical-debt.md#task-030-s12--undetermined-repayment-source-saved-as-none--closed)
  is closed. Both separately approved canonical v4 follow-up runs reached the
  summary with `UNKNOWN` in the saved operation and the public summary.
  The separate `S12-DIALOGUE-RULE` item was closed for V12 after S12
  completed on v7/v2 in TASK-039. The original pre-V12 cause remains unknown.
- The [engineering standard v1.2](AI-Assisted-Engineering-Standard.md) and the
  [TASK-030-S12 defect](technical-debt.md) were published through PR #9.

## TASK-030 closeout

- TASK-030 closed through [PR #8](https://github.com/nurandroid/business-loan-assistant/pull/8).
  Both jobs passed on [merge SHA b84791d](https://github.com/nurandroid/business-loan-assistant/actions/runs/45821990380).

- The owner approved [TASK-030](tasks/TASK-030.md) on 2026-11-26 for one isolated
  live S12 dialogue with a USD 1.00 application budget. The run reached its summary
  with no repeated question (four sends, USD 0.011364 settled estimate). Repayment
  source was NONE after S12-A3 instead of the expected UNKNOWN. The evidence was
  independently reviewed and accepted. The discrepancy was open at TASK-030
  closeout and was later closed after the two canonical v4 follow-up runs.
- TASK-029 closed via [PR #7](https://github.com/nurandroid/business-loan-assistant/pull/7).
  Both jobs passed on [merge SHA 731f0c0](https://github.com/nurandroid/business-loan-assistant/actions/runs/45674182577).

## TASK-029 planning record

- The owner approved [TASK-029](tasks/TASK-029.md) on 2026-11-25. It is ready for
  implementation on `task/029-ci-verification`, based on verified `origin/main`
  at `0bb22f874908300d674e3a024533f50520e04cda`. Complexity S, medium risk.
- Scope: upgrade the GitHub Actions runtime, add one sequential local verification
  command, and document the three approved handoff and approval changes.
- [TASK-028](tasks/TASK-028.md) is closed. Approved HEAD
  `a016f48791e93057b36eed4f089628f0e29c6622` merged via
  [PR #6](https://github.com/nurandroid/business-loan-assistant/pull/6) at
  `0bb22f874908300d674e3a024533f50520e04cda`. Both jobs passed on the PR and
  [on the merge SHA](https://github.com/nurandroid/business-loan-assistant/actions/runs/45460789734).
- The TASK-026 pilot on port 8093 remains UNVERIFIED (last confirmed 2026-11-20).
  Preserve its data and UNKNOWN reservation, and the DEMO environment on 8092.

## TASK-026 and TASK-027 status

This section records closed tasks. Earlier milestone sections are historical records.

- Owner accepted [TASK-026](tasks/TASK-026.md) as a completed controlled pilot with
  open dialogue defect TASK-026-KNOWN1. This accepts evaluation evidence, not an
  S12 semantic PASS or universal AI quality. Publication and CI are verified:
  owner-provided GitHub Actions screenshot shows Verify #56 green on `main` for
  merge `5abc853ee9d5645a84f171f54ad75b277a35fe4f` (2026-11-19).
- TASK-027 source branch `codex/task-027-backend-controlled-clarification-topics`
  was published at `69d6d7215ff4bca09e3637bf23f22dd5854c0856` through PR [#4](https://github.com/nurandroid/business-loan-assistant/pull/4).
  The ordinary merge commit is `e7406baa8dfe3723b11b2bef72c9bf2c5f9f2f22`
  (2026-11-24); `origin/main` was verified at that SHA. Both `verify` and
  `ui-e2e` passed in PR run [45413025127](https://github.com/nurandroid/business-loan-assistant/actions/runs/45413025127)
  and branch push run [45412962751](https://github.com/nurandroid/business-loan-assistant/actions/runs/45412962751).
  The post-merge `main` run [45416523289](https://github.com/nurandroid/business-loan-assistant/actions/runs/45416523289)
  passed both jobs on the merge commit.
- The TASK-026 CI evidence is the owner's GitHub Actions screenshot for
  `5abc853ee9d5645a84f171f54ad75b277a35fe4f`; an unauthenticated check-runs API
  request returned 404.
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
- On 2026-11-20, the TASK-026 pilot was restored from accepted commit `5abc853`.
  The health endpoint on port 8093 returned UP for PID 14616 using the same isolated
  database. The last confirmed pilot check was on 2026-11-20. Its current
  state is unknown. Preserve the pilot data and UNKNOWN reservation, DEMO port
  8092, Compose project `bla-task023`, and volume `bla-task023_postgres-data`.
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
  generated attributes were cleared before the successful clean run. The
  owner-provided Claude Code usage screen showed 12% session and 37% weekly usage;
  earlier `--max-turns` values were our own run limits, not Claude subscription
  limits. DeepSeek review API spend is separate. The read-only OpenCode reviewer
  profile defaults to `low` with a 24-step cap. The earlier patch review at
  `5F3E0C6A…E8F5B` returned findings; later review at `19D147A9…59A4D71` confirmed
  the double-advance guard but found a `sufficient`/CONFLICT mismatch and missing
  operation-history assertions. Both were corrected in the current source.
  DeepSeek's read-only review through commit `210c2a9` found no code defect and
  identified stale branch status and wording that conflated pre-V12 schema fallback
  with V12 legacy rows; these were clarified in commit `1aea165`. Follow-up review
  through `1aea165` (patch SHA256
  `6B66C06F03D3A61732542DBC0200B091782BB8B3F50DB0E64EE38D829DAA3F34`) found no
  functional defect and two documentation inaccuracies, corrected in `82988fb`.
  Review through `84f024e` found no functional defect and flagged an incomplete
  UI Maven run and unclear wording about the five-round cap. Commit `2043b28`
  clarifies the cap and updates the Selenium helper to retry a stale DOM lookup.
  On 2026-11-20 the exact JDK 21 `mvnw -B -Pui-e2e verify` command completed with
  BUILD SUCCESS, including packaging. All 40 browser tests ran without failures,
  errors or skips. The separate `tools/verify.ps1` had already passed. DeepSeek
  did not execute these checks.
- Final independent read-only review covered the corrected TASK-027 tree through
  `69d6d7215ff4bca09e3637bf23f22dd5854c0856` and found no actionable defect;
  architect acceptance and publication were completed. TASK-027 is closed after
  PR #4 merged to `main` and the post-merge CI run passed.
- Earlier completed OpenCode charges were about USD 0.0596. Additional review
  charges remain unreconciled and their amount is UNKNOWN.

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
