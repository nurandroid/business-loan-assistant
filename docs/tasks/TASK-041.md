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
17.12-1.pgdg13+1). Images `bla-task041-app:old-5abc853e` and `bla-task041-app:new-324bbc6c` built from `git archive` (tar file to `docker build` stdin; no checkout, no
worktree, no shell command string). Compose projects fixed in the script: `bla-task041-src` (port 8101), `bla-task041-rst` (8102), `bla-task041-rbk` (8103) with
volumes `bla-task041-src_postgres-data`, `-rst_`, `-rbk_`. The applications run through `docker run` (label `bla.rehearsal=task041`) on the Compose network; the
database side uses `compose.yaml`.

**Container state after the counted run (fourth run).** At its end no `bla-task041` container was running. The five application containers had been stopped
by the script's own checked stops (state `exited` verified after each). The three database containers (`-src-db-1`, `-rst-db-1`, `-rbk-db-1`) were stopped by
the script's final step by ID, which logged «stopped leftover» for each; the earlier summary of the previous revision of this report («containers stopped») did
not show that they stayed running until then. Protected containers `bla-task023-app-1` and `bla-task023-db-1` stayed running (inventory before and after
identical). After that I ran `.\tools\rehearse-database-recovery.ps1 -Cleanup`: it removed the five labelled application containers and the three projects with their
volumes; afterwards no `bla-task041` container, volume or network existed and `bla-task023`, its volume `bla-task023_postgres-data` and the pilot were untouched.
So no rehearsal volume or container is kept; the evidence is in the directory below.

**Rehearsal result (fourth run, counted: final script, from empty state): 34 checks, 0 failed.** Control application `a9c787b3-e1b2-42e3-928a-752f4fdb951e` (bakery DEMO route),
analysis `fd16b27e-219e-447e-9b51-fdfd469ee220` (`RECOMMEND_FOR_REVIEW`), manager TAKE `77f52606-…` and CLOSE `ca8568a0-…`.
- Backup: `pg_dump -Fc` after the source application was verified `exited` and no other database session existed; 104751 bytes, SHA-256
  `BBEA51134AFB4E6213834BC230B915E7C63D3F0B685341139277081217681106`.
- Restore into the newly created volume of `-rst` (creation time within this run, and zero public tables, both checked): Flyway history (11 entries, versions, success flags,
  checksums) equal; row counts and md5 row hashes of all 20 tables (24 rows) equal to the source. Before upgrading, the old application on the restored database returned
  12 API files identical byte for byte (SHA-256) to the baseline, and the database was unchanged after it ran. These checks abort the run on failure.
- Upgrade: the new application applied exactly version 12 (`Migrating schema "public" to version "12 - fact question topics"`, `Successfully applied 1 migration`); the 11
  old history rows (versions, success, checksums) are unchanged and the added rows equal the pending versions `[12]`. After it: 12 API files byte-identical to the baseline;
  every pre-existing column of every table equal. Deviation, expected: new column `fact_questions.topic`, `LEGACY_UNCLASSIFIED` for the one existing row.
- Return to the previous version: the pre-upgrade backup restored into the newly created volume of `-rbk`, equal to the source before any start; the old application started,
  history unchanged, 12 API files byte-identical to the baseline, database unchanged after it ran.
- Protected environments: inventory of `bla-task023*`, `bla-task026*`, the default project and containers publishing 8092/8093, with volume creation times, identical before and after.
- Observation: the V11 application also started against the upgraded V12 database (Flyway did not refuse it). Its writes against the new schema were not exercised, so
  this is documented as unsupported; the supported return is the restore of the pre-upgrade backup.

**Runs.** Runs 1 and 2 stopped on defects in the first script version; run 3 passed 20 checks with that version. The review of `001551d` (finding 1–5) required a
hardened script (fixed projects and ports, no `cmd /c`, no forced removal by name, fail-closed preflight, stop by ID with verification, fatal restore checks,
exact version and history checks, byte-for-byte API comparison). Only the fourth run with the changed script counts; runs 1–3 are superseded and kept unchanged
as evidence in `task041-rehearsal-1`, `-2`, `-3`.

**Review follow-up (items 1–3 of the owner message).** Script: isolation fixed, inputs never reach a shell string (`git archive -o` to a tar file, `Start-Process` with
`-RedirectStandardInput`), `-Cleanup` checks the ownership label. Document: section 5 is literal names only and covers `docker run` containers; section 0 (baseline
capture and byte comparison commands), section 1 (stop verification, no other session), section 2 (nothing exists under the name, new volume creation time, old revision
started with a free `APP_PORT` and compared before upgrading), section 3 (exact versions and preserved history). Focused isolation evidence in
`D:\IdeaProject\evaluation-output\task041-collision-tests\`: (1) with earlier unlabeled `bla-task041-*` resources present the run aborted at preflight, created no
`-OutDir` and `-Cleanup` refused to remove the unlabeled containers; (2) with loopback port 8102 occupied the run aborted at preflight and created nothing;
(3) `-Cleanup` after the counted run removed exactly the eight labelled or project-scoped resources. In all three `bla-task023` stayed running.

**Checks (repository root, no paid traffic).** `git diff --check` clean (only an LF/CRLF warning). `verify-all` was not repeated for this follow-up, as directed: no
application code, migration, `pom.xml`, `Dockerfile` or `compose.yaml` changed. Last full `.\tools\verify-all.ps1`: PASSED on `1368066` plus the earlier uncommitted task
changes: verify 351 tests, ui-e2e 41 tests, 0 failures, errors or skips; logs `C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261130-120547-f1c6fc05`. That run did not exercise
the rehearsal script. The final SHA is in the handoff line.

**Evidence (outside Git).** `D:\IdeaProject\evaluation-output\task041-rehearsal-4\` (`rehearsal-result.json`, `steps.log`, `pre-upgrade.dump`, `backup-toc.txt`,
`fingerprint-source.json`, `flyway-after-upgrade.txt`, `upgrade-flyway-log.txt`, `columns-added.txt`, `old-app-on-upgraded-db.txt`, `protected-inventory-before.txt`,
`protected-inventory-after.txt`, `api-baseline-source`, `api-restored-before-upgrade`, `api-after-upgrade`, `api-rollback`), console log `task041-rehearsal-4.console.log`,
and `task041-collision-tests\`.

**Limits.** One fictional control application on one PostgreSQL major version; no scheduling, remote storage or PostgreSQL major upgrade. The old application's
writes on an upgraded database and the log line «no migration to apply» on rollback were not separately asserted (history equality was). The interrupted-run case was
exercised only as preflight collisions and by the final `finally` stop (which stopped the three database containers), not by killing a run midway.

## Review and architect decision

Pending.
