# Database backup, restore and schema upgrade (TASK-041)

Scope: the local PostgreSQL 17 database of the Compose deployment (`compose.yaml`, service `db`, database
`business_loan_assistant`, user `loan_assistant`, named volume `postgres-data`). Out of scope: PostgreSQL major-version
upgrades, scheduled or remote backups, application changes. Examples are PowerShell. Replace `<project>` with the Compose project
name of the deployment you operate (`docker compose ls`) and never run these commands against an environment you do not own:
**restore always goes into a new, empty volume; a database is never restored over live data.**

A rehearsal that executes every step below against fictional data in dedicated projects, ports and volumes is
[`tools/rehearse-database-recovery.ps1`](../tools/rehearse-database-recovery.ps1); see "Rehearsal" at the end.

## 1. Backup

Stop the application so that the copy is consistent (the database keeps running), take a custom-format dump inside the
`db` container and copy it out. Do not redirect `pg_dump` output through the PowerShell pipeline; that corrupts binary data.

```powershell
docker compose -p <project> stop app
```

```powershell
$db = (docker compose -p <project> ps -q db).Trim()
```

```powershell
docker exec $db pg_dump -U loan_assistant -d business_loan_assistant -Fc -f /tmp/backup.dump
```

```powershell
docker cp "${db}:/tmp/backup.dump" D:\backups\bla-before-upgrade.dump
```

```powershell
(Get-FileHash D:\backups\bla-before-upgrade.dump -Algorithm SHA256).Hash
```

Expected: the file is non-empty (the rehearsal dump with 20 tables and 24 rows is about 105 KB); record the SHA-256, the application
revision (`git rev-parse HEAD`), and the schema version:

```powershell
docker compose -p <project> exec -T db psql -U loan_assistant -d business_loan_assistant -At -c "select max(version::int) from flyway_schema_history where success"
```

Store the backup outside Git and outside the volume you are protecting. The backup contains application data.

## 2. Restore into a distinct empty volume

Use a different Compose project, which gives a different volume (`<restore-project>_postgres-data`).

```powershell
docker compose -p <restore-project> up -d db --wait
```

Check that the target is empty. Expected `0`; if it is not, stop.

```powershell
docker compose -p <restore-project> exec -T db psql -U loan_assistant -d business_loan_assistant -At -c "select count(*) from information_schema.tables where table_schema='public'"
```

```powershell
$rdb = (docker compose -p <restore-project> ps -q db).Trim()
```

```powershell
docker cp D:\backups\bla-before-upgrade.dump "${rdb}:/tmp/backup.dump"
```

```powershell
docker exec $rdb pg_restore -U loan_assistant -d business_loan_assistant --no-owner --exit-on-error /tmp/backup.dump
```

Expected: no output and exit code 0 (`--exit-on-error` makes any failure visible).

### Checks before updating anything

1. Flyway history is identical to the source (same versions and checksums):
   `select version||':'||success||':'||checksum from flyway_schema_history order by installed_rank` on both databases.
2. Row counts per table equal the source. The rehearsal also compares an md5 over the text of every row of every table:
   `select count(*)||':'||coalesce(md5(string_agg(x::text,'|' order by x::text)),'-') from (select <columns> from <table>) x`.
3. The control record exists, for example `select id from application_drafts where id='<application id>'`.
4. Start the application of the **same revision as the backup** against the restored database and compare the saved application,
   its history, analysis and manager actions with the baseline taken before the backup (identical JSON for every endpoint).

## 3. Schema upgrade

Prerequisite: a verified backup (section 1) and a verified restore of it (section 2). Upgrade the restored copy first; promote
only after the checks pass. Check out the application revision to run and start it against the database:

```powershell
git switch --detach <new-revision>
```

```powershell
docker compose -p <restore-project> up -d --build app
```

Flyway runs when the application starts and applies every migration newer than the database. Expected checks:

1. The application log shows `Migrating schema "public" to version "<n> - <description>"` and `Successfully applied <k> migration(s)`
   (`docker compose -p <restore-project> logs app`).
2. `select installed_rank||'|'||version||'|'||description||'|'||success from flyway_schema_history order by installed_rank`
   lists the new versions with `true`, and the older rows are unchanged.
3. Compare the control application, its history, analysis and manager action with the pre-upgrade baseline (API and SQL). Columns present
   before the upgrade must be identical. A new column must be listed and explained (in the rehearsal: `fact_questions.topic`, value
   `LEGACY_UNCLASSIFIED` for the existing row, as written in `V12__fact_question_topics.sql`).

Migrations are forward-only and are not undone in place.

## 4. Return to the previous application version

Do not run the previous version against a database that has already been upgraded: in the rehearsal the V11 application did start on the V12
database (Flyway did not refuse it), but it does not know the new schema (for example a new non-null column) and its writes against that schema were not
exercised, so it is not a supported state. Return by restoring the **pre-upgrade backup** into a new empty volume and starting the previous revision:

```powershell
docker compose -p <rollback-project> up -d db --wait
```

Repeat the restore commands of section 2 with the pre-upgrade backup into `<rollback-project>`, then:

```powershell
git switch --detach <previous-revision>
```

```powershell
docker compose -p <rollback-project> up -d --build app
```

Expected: Flyway reports no migration to apply (schema at the old version), and the baseline comparison of section 2 (step 4) passes. Data
entered after the backup is not in that copy; capture anything needed from the upgraded database before discarding it.

## 5. Cleanup of rehearsal or discarded environments

Only for projects you created for the purpose; `down --volumes` deletes the database permanently.

```powershell
docker compose -p <project> down --volumes
```

## Rehearsal

```powershell
.\tools\rehearse-database-recovery.ps1 -OldRevision <old> -NewRevision <new> -OutDir <new directory outside the repository>
```

It builds both revisions from Git objects (`git archive | docker build`, no checkout), starts DEMO only (no provider key is passed),
uses the projects `bla-task041-src`, `-rst`, `-rbk` on ports 8101–8103 and refuses existing volumes, ports and prefixes of the protected
environments (DEMO 8092, `bla-task023`, the pilot on 8093). It seeds one fictional control application (the bakery DEMO route, analysis,
manager TAKE and CLOSE), takes the backup, restores into empty volumes, upgrades, checks and rolls back, and writes `rehearsal-result.json`
and logs to `-OutDir`. The script exits with 1 if any check fails. The rehearsal runs the applications with `docker run` on the Compose
network instead of the Compose `app` service so that two revisions can be built from Git objects without a checkout; the database
commands are the ones above.
