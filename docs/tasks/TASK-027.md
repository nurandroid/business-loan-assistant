# TASK-027 — Backend-controlled clarification topics

Status: implementation and mandatory local verification complete. Architect
acceptance is recorded. The owner authorized publication on 2026-11-20. Core
implementation and acceptance commits db3e9ab, 008c4c6, e73f8bd and 210c2a9 are
on local task branch `codex/task-027-backend-controlled-clarification-topics`;
branch/main publication and CI remain pending. Review of the branch diff through
`1aea165` (patch SHA256
`6B66C06F03D3A61732542DBC0200B091782BB8B3F50DB0E64EE38D829DAA3F34`) found no
functional defects, but identified two documentation inaccuracies, corrected in
`82988fb`. The exact Java 21 command `mvnw -B -Pui-e2e verify` ran 40 browser tests
with zero failures, errors or skips; Maven then failed in Spring Boot repackage
because live pilot PID 25500 holds the target JAR. The pilot health endpoint is UP.
The separate required `tools/verify.ps1` had already passed its clean verification,
OpenAPI and package gates. The reviewer did not execute checks; final review of the
corrected branch diff and publication remain pending. Owner approved one question
per business-fact topic per attempt and authorized sending the required TASK-027
source to Claude Code on 2026-11-19. Codex repaired migration compatibility and
stale UI expectations. After explicit owner authorization, the isolated REAL-mode
pilot was briefly stopped and restarted on port 8093 from a bootable build of the
accepted TASK-026 HEAD, with the same `bla_task026_pilot` database. Health is UP;
no provider request was made. Answers, operation history and budget data were not
changed by verification or restart.
TASK-026 remains closed; its S12 semantic defect is separate.
No paid OpenAI calls are authorized.

## Goal

Prevent repeated clarification topics by making the backend choose and persist
the next topic. Preserve the distinction among UNKNOWN, NONE, KNOWN and CONFLICT.
The AI may update proposed facts, but backend dialogue control never edits fact
states or promotes an unknown answer to NONE.

## Agreed behavior

- The fixed topic set maps to `MONTHLY_REVENUE`, `OPERATING_EXPENSES`,
  `EXISTING_OBLIGATION_PAYMENTS`, and `REPAYMENT_SOURCE`, in that priority order.
- Java chooses the first unresolved (`UNKNOWN` or `CONFLICT`) topic not previously
  asked in this attempt. A topic can be asked at most once per attempt. Each
  deterministic Russian prompt asks for the information needed to resolve that
  fact, including amount and period where applicable, and distinguishes explicit
  absence from unavailable information for obligations.
- After an accepted answer, the normal saved-source-and-answer processing updates
  proposed facts. If the topic remains UNKNOWN or CONFLICT, it is not asked again;
  the planner moves to the next eligible topic. KNOWN and NONE are resolved.
- If no eligible topic remains, publish SUMMARY_READY with the current facts,
  including any UNKNOWN or CONFLICT. Existing five-round limit remains a hard cap;
  the four-topic rule normally stops earlier.
- Legacy question rows receive a `LEGACY_UNCLASSIFIED` topic in the additive
  migration. When such an attempt next advances successfully after its saved
  answer, publish the refreshed summary without asking another topic; do not guess
  a historical topic from free text. Preserve all prior answers and operation rows.
- A failed, expired, or budget-rejected operation does not consume a topic or
  round. Exact replays and recovery retain current idempotency behavior.

## Scope and boundaries

Implement a small backend planner, an additive PostgreSQL migration for immutable
question topic records, deterministic question templates, and planner integration
with `FactAdvanceService`. Keep the existing HTTP response shape; topic storage is
internal and the published text remains visible in dialogue history. Update the
dialogue API contract, OpenAPI where required, DEMO fixtures, and focused tests.
Persist the normalized planned result in operation history so it matches the
published question and summary readiness.

When a database is still on a pre-V12 schema during an upgrade, retain the prior
dialogue path until the additive V12 topic column is present. Once migrated, use
the deterministic planner and persisted topic records.

Do not change credit analysis, confirmation/edit rules, application draft data,
provider/model, real prompts or schemas, budgets/reservations, or historical rows.
Do not run live model calls. The planner itself never changes a fact state; tests
must establish UNKNOWN/NONE preservation across planning and stopping.

## Acceptance criteria

1. A question topic appears at most once per attempt, enforced in PostgreSQL as
   well as in Java; old topic data and append-only guarantees survive migration.
2. Only unresolved, unasked topics produce a question, in the agreed fixed order;
   question wording is backend-controlled and stable.
3. UNKNOWN remains UNKNOWN when its topic has been asked and exhausted; NONE is
   never inferred from a missing/unknown payment amount. Existing fact validators
   remain authoritative for proposed fact state and provenance.
4. After all eligible topics are used or resolved, the successful operation
   publishes SUMMARY_READY without a question and retains unresolved facts. The
   normalized operation result records the planned question/readiness; it must not
   claim `sufficient=true` while publishing a question or retaining CONFLICT.
5. Failures, expiration, exact retries, answer replays, concurrent advances and
   recovery do not duplicate questions, consume topics early, lose answers, or
   advance processedRounds incorrectly.
6. Legacy attempts with unclassified historical question rows preserve history and
   safely produce a refreshed summary after processing their next accepted answer.
7. Existing DEMO flows and public response compatibility pass the full mandatory
   local verification. No provider behavior is claimed or marked PASS.

## Engineering assessment and verification

Proposed complexity: M. Proposed risk: high because persistent dialogue state and
financial-fact meaning are involved. Validate with focused planner/validator tests,
populated-DB migration and rollback/replay/concurrency coverage, then the full
mandatory `tools/verify.ps1` suite (clean Java verify, OpenAPI and browser E2E),
package secret filter and package checks. Independent read-only DeepSeek review
through OpenCode reported no actionable code defect for the exact patch SHA
recorded below; exhaustive inspection was limited by the reviewer step cap.
Publication and task closure remain separate.

## Current evidence — 2026-11-20

Earlier Claude runs stopped at architect-imposed `--max-turns` caps (20 and 12);
these were our run limits, not exhausted Claude usage. The owner-provided Claude
Code usage screen showed 12% session and 37% weekly usage. DeepSeek review API
spend is separate. A later continuation at 60 turns made no further edits because
its sandbox refused a `JAVA_HOME` command.
Codex then completed local inspection and repaired the issues recorded below.

- `git diff --check`: PASS.
- `tools/test-package-review-secrets.ps1`: PASS, 99 secret-filter checks and 31
  packaging checks.
- JBR 25 `mvnw -B -DskipTests compile`: PASS for 83 source files using `--release 21`.
  This is supplemental and not the required Java 21 gate.
- `tools/verify.ps1` with `JAVA_HOME` set to
  `C:\Users\Gulfira\AppData\Local\Temp\codex-task001-amazon-corretto-21\jdk21.0.13_0`:
  PASS. Java 21, Maven and Docker preflight passed; secret-filter 99 and packaging
  31 passed; full `mvn clean verify` passed; OpenAPI passed 22 self-tests, 165
  schemas and 2,186 actual HTTP responses. The first run stopped because the live
  pilot held the JAR. With owner authorization, its JAR was preserved and the
  process stopped. Maven then exposed 40 read-only generated resource copies in
  `target/classes`; each matched its tracked source by SHA-256. Only those generated
  attributes were cleared. The clean run then passed. The pilot now runs as PID
  25500 on 127.0.0.1:8093 from a bootable JAR built at accepted HEAD
  `5abc853ee9d5645a84f171f54ad75b277a35fe4f`, connected to the same
  `bla_task026_pilot` database; health is UP. Verification used isolated disposable
  Testcontainers databases and made no provider request.
- Java 21 `mvnw -B -Dmaven.resources.skip=true test`: PASS, 317 tests, zero failures,
  errors or skips, using isolated Testcontainers PostgreSQL. Resource copying was
  skipped because the generated target resource was ReadOnly and source/target
  hashes had already matched.
- Focused migration/demo regression run: PASS, 9 tests, zero failures, errors or
  skips. Four earlier HTTP 500s came from upgrade fixtures booting current code on
  pre-V12 schemas; the service now keeps the old dialogue path until V12 topic
  storage exists. Updated assertions cover deterministic V12 question text.
- OpenAPI validator on fresh captures from the final Java suite: PASS, 22 self-tests,
  165 schema objects and 2,186 captured HTTP responses validated.
- Final browser run after the DEMO fixture rename on Java 21 `mvnw -B -Pui-e2e -Dtest=UiBrowserE2ETest
  -Dmaven.resources.skip=true -Dmaven.jar.skip=true -Dspring-boot.repackage.skip=true
  -Dsurefire.useManifestOnlyJar=false test`: PASS, 40 tests, zero failures, errors
  or skips (12:59 min). Fresh screenshots at 1360px and 320px were visually inspected: the
  topic question wraps readably with no horizontal overflow. A later no-behavior
  DEMO fixture rename is included. Targeted UI execution does not replace
  `tools/verify.ps1` or its clean OpenAPI stage.
- The exact required Java 21 `mvnw -B -Pui-e2e verify` profile then executed 40 tests,
  zero failures/errors/skips, and generated fresh UI evidence. The overall Maven
  lifecycle failed afterward when Spring Boot repackage could not rename the target
  JAR held by live pilot PID 25500. `/actuator/health` on the pilot remains UP;
  `tools/verify.ps1` separately passed clean verify, OpenAPI, secret-filter and
  packaging checks. The profile's browser test gate passed; the profile invocation
  as a whole did not report BUILD SUCCESS.
- Sufficiency review finding: the V12 backend previously set `sufficient=true` for
  every terminal summary, including one retaining `CONFLICT`, contrary to the
  adapter/result contract. V12 now keeps it false when it asks a question or
  retains a conflict, and true for a terminal no-conflict summary (UNKNOWN may
  remain). The operation-history integration test asserts the normalized saved
  question and final null-question/false-sufficiency result. Targeted dialogue and
  planner tests passed (13 total); the full Java suite also includes these changes.
- Review also questioned double advance after an unanswered question. Source state
  transitions confirm this is guarded: successful advance sets AWAITING_ANSWER,
  only accepted answer returns to COLLECTING, and prepare requires COLLECTING.
  No change was needed for that concern.
- OpenCode 1.19.6 has one configured DeepSeek API credential. Log evidence shows
  the first review attempt reached `deepseek/deepseek-flash`; its file read was
  blocked by the external-path permission. The second invocation failed opening
  OpenCode's log only inside the Codex filesystem sandbox; the same profile
  diagnostic succeeds with access to the ordinary user data path. Running the CLI
  with that access resolved the local launch failure.
- Reviewer profile `.opencode/agents/reviewer.md` defaults to `low`, is read-only,
  and allows source/doc reads only when needed. The first high-variant attempt
  ended at the model output-length limit without a report. A low review of the
  current 18-file diff completed at patch SHA256
  `5F3E0C6ABD776CD664CBC3BF0620FCDA20DFBD0991AF7B827F43031B5C1E8F5B`.
  It identified the blocked mandatory gate, a DEMO answer/topic mismatch, and
  conflicting documentation about `sufficient`; it also raised test and schema
  risks. Architect inspection confirmed that the V6 primary key already prevents
  duplicate question rounds, the response validator rejects null fact objects,
  and `FactAdvanceService` is the only production question writer. These are
  independent review observations, not acceptance.
- Known completed OpenCode session charges total about $0.0596 across the high
  attempt and two low reviews; charges for earlier failed attempts are unknown.
  No OpenAI API call or real loan-assessment provider request was made.
- Earlier TASK-027 independent review had findings. The latest review through
  commit `210c2a9`, patch SHA256
  `441CB9CC9197AA69348D59A2213B80A4909F86CC8919804131DE93D58B388013`, reported no
  actionable code defect or missed criterion and found documentation inaccuracies
  that are corrected in the follow-up before final review. Codex also checked all source
  references for obsolete fixture constants and searched validator tooling for
  hard-coded response counts; none were found. Mandatory clean verification is
  complete. Architect acceptance is recorded; the owner authorized publication.
  Core implementation and acceptance commits db3e9ab, 008c4c6, e73f8bd and 210c2a9 are on local task branch
  `codex/task-027-backend-controlled-clarification-topics`; branch/main publication
  and CI remain pending. Review of commit
  `db3e9ab` found no code defect and one low status-record contradiction, corrected
  in the follow-up. Publication remains pending until the corrected final diff is
  independently reviewed.
