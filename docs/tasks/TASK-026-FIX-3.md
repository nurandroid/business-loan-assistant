# TASK-026 FIX-3 — Safe dialogue validation diagnostics

Status: implemented; architect targeted tests passed (79), full backend passed
(308), OpenAPI passed (22 self-tests, 165 schemas, 2187 fresh responses).
Independent review completed: No findings. FIX-3 browser E2E passed (40, zero
failures/errors/skips); later clean verify/package308 and fresh OpenAPI passed.
Deployed only to isolated pilot8093/PID7152 under separate owner authorization.
The single authorized S12 retry technically succeeded but repeated a declined topic;
old S12 rejection reason remains unknown. No CI, overall TASK-026 acceptance or
further paid operation authorized.

Implementation: `DialogueValidationReason` (12 values), `ExtractionException.reason()`,
instrumented `FactDialogueResponseValidator` (private reason-only carrier, no message/
stack), TRUSTED_LINK in `FactDialogueResult.validated`, one fixed event in
`FactAdvanceService`. Tests: `OpenAiFactDialogueAdapterTest` (loopback SDK path, all
categories, boundaries, trusted link, fallback) and `FactDialogueRaceIntegrationTest`
(REAL, PostgreSQL: public JSON, SETTLED/UNKNOWN, replay, log capture).
Complexity M; high validation/financial-contract risk despite a small observable change.
Base: b624dfe8377f33d7c8d5e7a5512c6315f314a32a plus reviewed uncommitted FIX-1/FIX-2.

## Evidence and objective

Authorized v3 regression stopped at S12 operation
`a1f6368b-a264-4148-80d6-07b527423971`: terminal FAILED/INVALID_RESPONSE,
SETTLED USD0.002886, one send, 2270 input/263 output tokens. Third bank answer
was accepted; completedRounds3/processedRounds2. Public result=null. The rejected
model text and exact failing check were not saved. The old cause cannot be
reconstructed or inferred from a synthetic reproduction. No repeat is authorized.

Current dialogue validator collapses JSON parsing, shape, evidence, value/state,
text bounds and dialogue consistency errors into one safe exception. The service
also revalidates trusted links in FactDialogueResult. A quote-membership failure
must be distinguishable from a state mismatch for FUTURE operations without
retaining raw input/output or introducing general provider error logging.

## Narrow design

- Add a small closed enum of dialogue-validation reasons carried internally by
  ExtractionException (or an equivalently typed safe object). Suggested families:
  JSON_SYNTAX, SHAPE, DIALOGUE_RULE, FACT_STATE, VALUE_OR_PERIOD, PROVENANCE,
  CITATION_MEMBERSHIP, DUPLICATE_CANDIDATE, TEXT_BOUNDS, CAPACITY, TRUSTED_LINK,
  UNCLASSIFIED. Use literal allowlisted codes, never caller/provider strings or
  arbitrary exception messages. Do not add one code per source line unnecessarily.
- Preserve existing constructors/messages, kind, metadata, absent cause and all
  callers/defaults. New diagnostics belong to INVALID_RESPONSE on the dialogue
  path. Uninstrumented upstream/SDK/other-adapter errors remain unclassified;
  explicitly document this coverage limit. Do not modify shared transport solely
  to give the impression that every failure can now be explained.
- Instrument FactDialogueResponseValidator and trusted-link revalidation in
  FactDialogueResult. Preserve EVERY acceptance/rejection rule, bounds, numeric
  semantics, citation membership, five-round behavior and UNKNOWN sufficiency.
  No silent repairs, retries, prompt/schema/model changes or financial thresholds.
  Categorize controlled failures deterministically; unexpected failures use a
  bounded fallback, never expose their original cause/message.
- In FactAdvanceService, emit an internal diagnostic only for a new dialogue
  INVALID_RESPONSE: a constant event name, server-generated operation UUID and
  allowlisted reason. Replay must not re-run validation or emit another event.
  Use the normal server logger; no raw exception/stack trace, input, quote, answer,
  provider body, key, SDK message, path or arbitrary metadata in the event. Do not
  log source text or raw model output, even in local pilot mode. Do not create a
  new log framework, debug endpoint, persistence table, file sink or configuration
  subsystem. A future runtime can collect its ordinary console output as before.
- Public HTTP operation/error JSON, persisted error_code/message, success payloads,
  accounting, reservation USD0.894912, ledger, idempotency, recovery and historical
  records remain unchanged. No DB migration. Internal reason is not a new public
  API field or persisted diagnosis of old failures.

## Offline verification and handoff

- Reuse current adapter/validator fixtures. Add meaningful examples covering each
  claimed category, including a citation not in the referenced accepted answer,
  invalid UNKNOWN/NONE/KNOWN state/value combination, invalid enum/shape/JSON,
  duplicate candidate, bad trusted attempt/version link and bounds. Valid known,
  unknown-summary, conflict/fifth-round, exact money and capacity cases retain
  previous outcomes. Do not claim that a synthetic invalid case is the old S12.
- Verify exception kind/message/metadata/cause compatibility and safe reason on
  a real loopback SDK response, not only a factory unit test. Non-dialogue defaults
  retain behavior. Tests make no real provider call.
- Use isolated PostgreSQL HTTP integration with a controlled adapter/ledger to
  assert public JSON unchanged, rejected result not published, accepted answer and
  processedRounds preserved, correct SETTLED versus UNKNOWN behavior, and same-key
  replay. Capture the service diagnostic logger and assert exactly the trusted UUID
  and enum event; synthetic private markers from input/output/exception text do not
  appear. Demonstrate unclassified fallback where coverage is absent.
- Architect runs JDK21 offline tests; relevant tests first, then full backend and
  applicable existing gates. Executor has file tools only, so must state tests NOT
  RUN rather than fabricate results. Stop before independent read-only review.
- Update existing integration/task docs with scope, coverage limits and a plain
  statement that the already failed S12 cause remains unknown. Reports external;
  owner summary in Russian, technical handoff in English.

## Boundaries

Do not read .env/credentials/private application logs, make paid/external calls,
restart/rebuild running pilot PID6868 on8093, touch its DB/history/budget, or modify
DEMO8092/project bla-task023/volume bla-task023_postgres-data. Ordinary test compile
is permitted, but do not package/clean the running pilot JAR. Preserve FIX-1/FIX-2,
historical instruction files and corpus-v1. No commits, publication, branches,
worktrees, source copies, automatic acceptance or architect transfer. Last accounted
budget USD0.941308 of original USD2 includes old UNKNOWN USD0.894912; preserve it.
Offline diagnostics authorization is not authorization for another paid attempt.

## Independent review and completed browser checks (2026-11-19)

DeepSeek Harness reported No findings after checking the actual diff and all seven
source/test hashes against the verification manifest. It compared the validator
predicates against HEAD: 33 unchanged after removing diagnostic arguments, plus
the two equivalent null/length and array/count splits. It verified safe exception
contracts, event fields, replay behavior and the legitimate test correction.
It inspected logs/XML but did not execute tests independently.

The reviewer read the initial browser status before that run completed. Subsequent
`mvnw.cmd -o -B -Pui-e2e test` passed 40 tests, zero failures/errors/skips, 9:56.
This closes the browser-result/status wording gap; it does not establish a clean
package/CI result or deploy diagnostics. Source/test hashes stayed unchanged.

Non-blocking observability limit: the event records validator rejection before
finish(). Expiry/state recovery can later persist PROCESSING_INTERRUPTED instead
of INVALID_RESPONSE. The event is not a terminal-status verdict; correlate its
trusted operation UUID with the persisted operation and keep both facts. No exact
one-to-one event-to-terminal-error guarantee is claimed or newly required.

## Authorized single diagnostic S12 operation (2026-11-19)

After review and browser checks, the owner explicitly approved isolated FIX-3
runtime update and exactly one new paid processing operation on the existing S12
attempt/accepted third answer, under the original total USD2 cap. No new answer,
confirmation, analysis, provider/model change or automatic further retry. Prior
17 operations, ledger and budget were snapshotted; verified pilot PID6868 stopped
after zero RUNNING operations. Clean verify/package passed; pre-start checks are
in progress. Evidence is external in TASK-026-S12-diagnostics-1. This does not accept
a semantic grade, close TASK-026 or authorize any subsequent paid attempt.

## Deployment and single-operation outcome (2026-11-19)

Clean verify/package passed 308 tests; fresh OpenAPI passed 22 self-tests, 165 schemas
and 2187 responses. Diagnostic classes packaged in the JAR matched compiled reviewed
classes. Pilot restarted only on8093, PID7152, same DB; all17 prior operations/sends
and budget matched pre-start snapshots. FIX-3 is deployed to that isolated runtime.

Exactly one authorized new operation `bfa02c77-1fae-450c-b9b4-7ff11c2172f0` processed
the already accepted S12 third answer: SUCCEEDED, one send, input2270/output298,
SETTLED USD0.003044. Facts remain revenue/obligations/source UNKNOWN, expenses
250000/MONTH; processedRounds3, completedRounds3. However the model published a
fourth question paraphrasing the already answered unavailable-obligation question.
This is a semantic dialogue-progress defect despite technical success. No fourth
answer, confirmation, analysis or further retry was sent.

No invalid-response event is expected/emitted for this successful operation. The
old S12 INVALID_RESPONSE reason is still unknown. Diagnostics did not fix model
behavior or establish why a different reply succeeded under unchanged validators.
Old17 operations/sends and first three accepted answers remain unchanged; total18,
zero RUNNING, one UNKNOWN. Settled estimates USD0.049440 plus unchanged UNKNOWN
reserve USD0.894912 = USD0.944352 accounted of original USD2. Paid scope stopped.
Evidence: external TASK-026-S12-diagnostics-1; cumulative offline report retains
old round3 failure as attempt1 and this operation as attempt2. No overall acceptance,
commit/publication/CI or architect transfer.
