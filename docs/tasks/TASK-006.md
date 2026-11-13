# TASK-006 — Draft versioning implementation

## Baseline and delivery

- Base main: 3ed6dd9cbcb6a6e78cc69cc175c76ebc65480064.
- Working tree was clean; branch: task/006-draft-versioning.
- Executor verification date: 2026-11-13.
- Final SHA is the commit containing this report, reported separately by the executor.
- No merge, push or remote CI execution. Independent review and architect acceptance remain required.

## Changes and behavior

Implemented PUT /api/applications/{id}, historical GET at
/api/applications/{id}/versions/{dataVersion}, and latest-version current GET.
The seven normalized input fields and original createdAt are preserved.
Content changes append consecutive versions; no-ops keep the current version
but still complete a durable operation. New stale requests conflict even when
their fields equal current data. Only DRAFT/IDLE can be edited.

Current rows and immutable full response snapshots are separate. PostgreSQL
rejects snapshot UPDATE/DELETE. POST keys reference version 1. PUT keys are
scoped by application UUID and store expected version plus result snapshot.
The result snapshot contains the normalized request's seven fields, so comparing
those and expected version recognizes replay without hashes. Replays load this
saved snapshot before current-state/version checks; they never recalculate a
result from current fields. No-op results therefore remain reproducible too.

PUT reserves the scoped key, then locks the application's current row with
SELECT FOR UPDATE. The locked version is checked before mutation. A concurrent
new key sees the committed winner and becomes stale after a content change;
a no-op leaves the expected version available. Snapshot, current row and result
reference commit together in one READ COMMITTED transaction. Deferred FKs
require referenced snapshots at commit. All writes/reservations roll back on
failure; no durable PROCESSING state or JVM coordination exists.

The existing TASK-004 creation reservation mechanism remains: transaction-local
10ms lock timeout on unique-key insertion. PUT uses the same reservation bound,
and a 3s row-lock timeout for serialization. Lock timeout returns
OPERATION_IN_PROGRESS and rolls back. These are lock-wait bounds, not end-to-end
HTTP deadlines. Same-key completed replay does not wait for current row locks.

The strict TASK-004 parser/validator is reused for business fields. PUT parses
expectedDataVersion as BigInteger and validates 1..2147483647 before key lookup;
2147483648 is VALIDATION_FAILED, not INVALID_REQUEST.

## Migration

V3 copies each existing V2 draft into application_versions using SQL without
field conversion, preserving the numeric amount, Unicode/text, original
microsecond createdAt, UUID and fixed draft state. Existing creation-key rows
and their application associations are retained, with fixed result_version=1.
The current version also gains a deferred FK to its snapshot.

V1/V2 were not edited. Raw, unfiltered working-file Git hashes equal base blobs:
- V1: 9499bcc2df9f6f41f5706f4d7ba4356fc2a2758f.
- V2: 40a5c1e78fe12e86390edac187c59441afff3783.

DraftVersionMigrationIntegrationTest first applies only V1/V2, inserts a draft
with exact 300000.01, Unicode/newline fields and
2026-11-01T01:02:03.123456Z plus its creation key, then starts the application
and applies V3. It compares all backfilled columns, checks key preservation,
and verifies HTTP POST replay before/after an edit and historical GET.
A direct snapshot UPDATE is rejected. Empty-database migrations are also
exercised by the foundation and HTTP suites. No user database/volume was deleted.

## Verification commands and results

Java was Amazon Corretto 21.0.13 at the previously supplied temporary JDK path.
JAVA_HOME/PATH were changed only inside the invoking PowerShell process.

~~~powershell
$env:JAVA_HOME = 'C:\Users\Gulfira\AppData\Local\Temp\codex-task001-amazon-corretto-21\jdk21.0.13_0'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
./mvnw.cmd -B clean verify
docker build -t loan-assistant-openapi-validator tools/openapi
docker run --rm -v "${PWD}:/workspace:ro" loan-assistant-openapi-validator --self-test --responses target/http-contract-samples.json
./tools/verify-task006-compose.ps1
git diff --check
~~~

- clean verify: BUILD SUCCESS; 17 tests, 0 failures/errors/skips.
- OpenAPI 3.1: all 30 Schema Objects valid.
- Validator regressions: all 8 pass, including lossless Decimal and independent
  historical-operation response selection.
- Fresh HTTP captures: all 252 valid (200:23, 201:72, 400:134, 404:4,
  409:11, 415:2, 500:6). PUT and historical success/error captures are required.
- Existing TASK-004 behavioral tests and foundation remain green.
- Controlled concurrent same/different-key edits use latches and observed
  pg_stat_activity row-lock waits, without random sleeps. Both changing-winner
  and no-op-winner cases pass. A held external row lock proves timeout rollback
  and successful retry.
- Repository spies fail after current replacement, snapshot insertion and edit
  completion; no partial versions/occupied keys remain and retries succeed.
  Creation rollback after snapshot insertion is also covered.
- git diff --check passes. CI retains clean verify and full validator invocation.

Compose execution used project bla-task006-2eb05c16, loopback port 62458 and
volume bla-task006-2eb05c16_postgres-data. Version 1 was created, a no-op saved,
then versions 2 and 3 created. Current/history reads matched. After restarting
both services without deleting the volume:
- POST replay returned its byte-identical original version-1 body, 201 and Location.
- First PUT replay returned its byte-identical version-2 body and 200.
- No-op replay returned its byte-identical version-1 body and 200.
- Current GET still returned version 3.

Only this scenario's containers/network were removed with compose down;
its named volume remains. Generated evidence is in target/http-contract-samples.json,
target/precision-regression-samples.json, target/task006-compose-report.json,
target/task006-compose.log and the local build logs. These are generated,
ignored artifacts, not committed fixtures.

## Limits

Scope remains draft create/edit/current/history. No AI, dialogue, confirmation,
manager workflow, UI, registration, new process states or generic audit system.
There is no version-list endpoint. Versions are positive int32: a content change
at 2147483647 returns DATA_VERSION_CONFLICT; a no-op remains possible.
Tests and local Compose verification do not constitute independent review or
architect acceptance. No remote CI result is claimed.

TASK-006-END.
