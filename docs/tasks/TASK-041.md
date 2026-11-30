# TASK-041 — Database backup, restore, and schema upgrade

**Owner-approved and ready on 2026-11-30.** Size M, medium risk.
Branch `task/041-database-recovery`, based on `origin/main` at
`324bbc6c95d159bf0690da2e20adff09d9fea4d0`. Carry the TASK-039 and
S12-DIALOGUE-RULE closeout records in this branch.

## Goal and executor assignment

Show that a saved copy can restore application data and that a real schema
upgrade preserves the history of a loan application. Deliver one documented
procedure and one reproducible rehearsal.

1. Select a previously published application version with at least one
   real Flyway migration pending relative to the current version. Record both
   exact revisions, PostgreSQL and Flyway schema versions, and the isolated
   environment identifiers. Seed one fictional control application with
   saved history, an analysis and a manager action using the DEMO path.
2. Take a backup and restore it to a distinct, empty PostgreSQL volume.
   Check the recovered control application against the source before
   updating. Start the current application against the restored database and
   confirm that Flyway actually applies the pending migration or migrations.
   Compare the control application, history, saved analysis and manager
   action against the pre-upgrade baseline after migration. Record the
   comparison and any deviations.
3. Document backup, restore and schema upgrade with exact commands and
   expected checks. Include returning to the previous application version
   on a database restored from the pre-upgrade backup.
4. Run the repository's applicable mandatory offline checks. Record exact
   SHA, commands, actual results, versions and evidence locations in the
   Executor report. Hand off the exact SHA, results or log references and
   report path together. The primary review covers the procedure and saved
   rehearsal evidence. No external scope review or package is planned because
   the scope is one procedure and one rehearsal with no application changes.

## Constraints and exclusions

- Use a dedicated Compose project, port and isolated volumes. Preserve DEMO
  on port 8092, project `bla-task023` and its volume, and preserve the pilot
  on 8093, including its data and UNKNOWN reserve. Use fictional data only.
  No paid AI calls. Store the backup and detailed logs outside Git.
- Excluded: PostgreSQL major-version upgrades, scheduling or remote backup
  storage, application code changes, technical debt (including N+1 reads and
  the interface palette), and final demonstration preparation.

## Executor report

Executor: Claude (2026-11-30). Branch `task/041-database-recovery`, start HEAD `1368066` (docs only over `324bbc6`). No application code,
`pom.xml`, `Dockerfile` or `compose.yaml` change. No paid AI calls (DEMO, no provider key passed).

**Deliverables.** [`docs/database-recovery.md`](../database-recovery.md) (backup, restore into an empty volume, schema upgrade, return to the previous
version, exact commands and expected checks), [`tools/rehearse-database-recovery.ps1`](../../tools/rehearse-database-recovery.ps1) (the reproducible
rehearsal) and a link in `README.md`.

**Versions and environment.** Old: `5abc853ee9d5645a84f171f54ad75b277a35fe4f` (published TASK-026 pilot revision, 11 migrations, Flyway V11). New:
`324bbc6c95d159bf0690da2e20adff09d9fea4d0` (published `main`, 12 migrations). Pending: `V12__fact_question_topics.sql`. PostgreSQL 17.12 (Debian
17.12-1.pgdg13+1). Images `bla-task041-app:old-5abc853e` and `bla-task041-app:new-324bbc6c` built with `git archive | docker build` (no checkout or
worktree). Compose projects `bla-task041-src` (port 8101), `bla-task041-rst` (8102), `bla-task041-rbk` (8103) with volumes `bla-task041-src_postgres-data`,
`-rst_`, `-rbk_`; containers stopped, volumes kept for review. DEMO 8092, `bla-task023`, the pilot on 8093 and their volumes were not touched.
The applications run through `docker run` on the Compose network (two revisions from Git objects without a checkout); the database side uses `compose.yaml`.

**Rehearsal result (third run, from empty state): 20 checks, 0 failed.** Control application `67266e08-faaa-4eeb-b76b-6797b5420825` (bakery DEMO route),
analysis `f821b185-3e2d-467b-800f-c85276addda3` (`RECOMMEND_FOR_REVIEW`), manager TAKE `8c573ef5-…` and CLOSE `c948b561-…`.
- Backup: `pg_dump -Fc` with the application stopped, 104748 bytes, SHA-256 `C60406B9DBEA1DC0E0BB04502B045B66365B51C7B677F259798B68748EDDB5C1`.
- Restore into the empty volume of `-rst` (target verified empty first): Flyway history (11 entries, versions, checksums) equal; row counts and md5 row hashes of all
  20 tables (24 rows) equal to the source.
- Upgrade: the new application applied exactly V12 (`Migrating schema "public" to version "12 - fact question topics"`, `Successfully applied 1 migration`). After it:
  control application, history, analysis and manager actions equal the pre-upgrade baseline (12 API endpoints byte-identical); every pre-existing column of every
  table equal. Deviation, expected: new column `fact_questions.topic`, `LEGACY_UNCLASSIFIED` for the one existing row.
- Return to the previous version: the pre-upgrade backup restored into the empty volume of `-rbk`, equal to the source before any start; the old application started,
  history unchanged, 12 API endpoints equal to the baseline, database unchanged after it ran.
- Observation: the V11 application also started against the upgraded V12 database (Flyway did not refuse it). Its writes against the new schema were not exercised, so
  this is documented as unsupported; the supported return is the restore of the pre-upgrade backup.

**Runs.** Two earlier runs of the script stopped on defects in the script itself (`Psql` returned the first character of a one-line answer; then a boolean
rendering `true` versus `t`, a column list that included a view and `flyway_schema_history`, and an operator precedence in a file write). They were fixed and the
environment was removed; only the third run, from empty state with the final script, counts. Their evidence is kept unchanged in `task041-rehearsal-1` and `-2`.

**Checks (repository root, no paid traffic).** `git diff --check` clean. `.\tools\verify-all.ps1` PASSED on `1368066` plus the uncommitted changes of this task: verify 351 tests,
ui-e2e 41 tests, 0 failures, errors or skips. Logs: `C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261130-120547-f1c6fc05`. The final SHA is in the handoff line.

**Evidence (outside Git).** `D:\IdeaProject\evaluation-output\task041-rehearsal-3\` (`rehearsal-result.json`, `steps.log`, `pre-upgrade.dump`, `backup-toc.txt`,
`fingerprint-source.json`, `flyway-after-upgrade.txt`, `upgrade-flyway-log.txt`, `columns-added.txt`, `old-app-on-upgraded-db.txt`, `api-baseline-source`,
`api-after-upgrade`, `api-rollback`) and the console log `task041-rehearsal-3.console.log`.

**Limits.** One fictional control application on one PostgreSQL major version; no scheduling, remote storage or PostgreSQL major upgrade. The old application's
writes on an upgraded database and the log line «no migration to apply» on rollback were not separately asserted (history equality was).

## Review and architect decision

Pending.
