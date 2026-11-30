# Database backup, restore and schema upgrade (TASK-041)

Scope: the local PostgreSQL 17 database of the Compose deployment (`compose.yaml`, service `db`, database
`business_loan_assistant`, user `loan_assistant`, named volume `postgres-data`). Out of scope: PostgreSQL major-version
upgrades, scheduled or remote backups, application changes. Examples are PowerShell.

Sections 1–4 use placeholders (`<project>`, `<restore-project>`, `<old-revision>`, …) for the operator's own deployment.
**Restore always goes into a new volume that did not exist before; a database is never restored over live data.**
Section 5 (cleanup) is different: it contains only literal names of the TASK-041 rehearsal and no placeholders. Never adapt it to
another project. The protected environments (DEMO on 8092 with project `bla-task023`, the pilot on 8093) are never an argument of
any command here.

A rehearsal that executes every step below against fictional data in dedicated projects, ports and volumes is
[`tools/rehearse-database-recovery.ps1`](../tools/rehearse-database-recovery.ps1); see "Rehearsal" at the end.

## 0. Baseline of the running application

Before stopping anything, capture the saved control application as byte-exact files. `<port>` is the published application port of the
running deployment and `<application-id>`, `<attempt-id>`, `<confirmation-id>`, `<analysis-id>`, `<take-action-id>`, `<close-action-id>`
are the ids of the control record (the rehearsal writes them to `control-ids.json`).

```powershell
$paths = [ordered]@{
  'application'          = '/api/applications/<application-id>'
  'version-1'            = '/api/applications/<application-id>/versions/1'
  'attempts'             = '/api/applications/<application-id>/fact-attempts'
  'attempt'              = '/api/applications/<application-id>/fact-attempts/<attempt-id>'
  'confirmations'        = '/api/applications/<application-id>/fact-attempts/<attempt-id>/confirmations'
  'confirmation'         = '/api/applications/<application-id>/fact-attempts/<attempt-id>/confirmations/<confirmation-id>'
  'analyses'             = '/api/applications/<application-id>/analyses'
  'analysis'             = '/api/applications/<application-id>/analyses/<analysis-id>'
  'manager-reviews'      = '/api/manager/reviews?scope=all'
  'manager-review'       = '/api/manager/applications/<application-id>/reviews/<analysis-id>'
  'manager-action-take'  = '/api/manager/applications/<application-id>/reviews/<analysis-id>/actions/<take-action-id>'
  'manager-action-close' = '/api/manager/applications/<application-id>/reviews/<analysis-id>/actions/<close-action-id>'
}
function Capture-Baseline([int]$port, [string]$dir) {
  New-Item -ItemType Directory -Path $dir | Out-Null
  foreach ($k in $paths.Keys) {
    $r = Invoke-WebRequest "http://127.0.0.1:$port$($paths[$k])" -UseBasicParsing
    if ($r.StatusCode -ne 200) { throw "$k returned $($r.StatusCode)" }
    [IO.File]::WriteAllText("$dir\$k.json", $r.Content, [Text.UTF8Encoding]::new($false))
  }
}
function Compare-Baseline([string]$a, [string]$b) {
  foreach ($k in $paths.Keys) {
    $x = (Get-FileHash "$a\$k.json" -Algorithm SHA256).Hash; $y = (Get-FileHash "$b\$k.json" -Algorithm SHA256).Hash
    if (-not [string]::Equals($x, $y, [StringComparison]::Ordinal)) { "DIFFERENT: $k" }
  }
}
Capture-Baseline <port> D:\backups\baseline-source
```

Expected: 12 files. Record the application revision (`git rev-parse HEAD`) and the schema state:

```powershell
docker compose -p <project> exec -T db psql -U loan_assistant -d business_loan_assistant -At -c "select version||':'||success||':'||checksum from flyway_schema_history order by installed_rank"
```

## 1. Backup

Stop the application so that the copy is consistent (the database keeps running), **verify that it is stopped**, take a custom-format
dump inside the `db` container and copy it out. Do not redirect `pg_dump` output through the PowerShell pipeline; that corrupts binary data.

```powershell
docker compose -p <project> stop app
```

```powershell
docker inspect -f '{{.State.Status}}' (docker compose -p <project> ps -a -q app)
```

Expected: `exited`. Stop here if it is anything else.

```powershell
docker compose -p <project> exec -T db psql -U loan_assistant -d business_loan_assistant -At -c "select count(*) from pg_stat_activity where datname='business_loan_assistant' and usename='loan_assistant' and pid<>pg_backend_pid()"
```

Expected: `0` (no other session). Then:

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

Expected: the file is non-empty (the rehearsal dump of 20 tables and 24 rows is about 105 KB); record the SHA-256. Store the backup outside
Git and outside the volume you are protecting; it contains application data.

## 2. Restore into a new volume

Choose a project name that is not in use. Prove that nothing exists under it **before** starting it. Every command must print nothing:

```powershell
docker volume ls -q --filter "name=<restore-project>"
```

```powershell
docker ps -a -q --filter "name=<restore-project>"
```

```powershell
docker network ls -q --filter "name=<restore-project>"
```

Then create only the database and check that its volume was created just now:

```powershell
docker compose -p <restore-project> up -d db --wait
```

```powershell
docker volume inspect -f '{{.CreatedAt}}' <restore-project>_postgres-data
```

Expected: a timestamp from the last minute. A table count of zero alone does not prove a new volume; the creation time and the empty
listings above do. Then check that the database is empty (expected `0`) and restore:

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

Expected: no output and exit code 0.

### Checks before updating anything (all must pass; otherwise stop)

1. Flyway history identical to the source (versions, success flags and checksums, in order).
2. Row counts per table equal the source. The rehearsal also compares an md5 over the text of every row of every table:
   `select count(*)||':'||coalesce(md5(string_agg(x::text,'|' order by x::text)),'-') from (select <columns> from <table>) x`.
3. The control record exists, for example `select id from application_drafts where id='<application-id>'`.
4. Start the application of the **backup's own revision** against the restored database on a free port and compare it with the baseline
   from section 0 (identical files):

```powershell
git switch --detach <old-revision>
```

```powershell
Get-NetTCPConnection -LocalPort <free-port> -ErrorAction SilentlyContinue
```

Expected: no output (port free).

```powershell
$env:APP_PORT = '<free-port>'
docker compose -p <restore-project> up -d --build app
```

```powershell
Capture-Baseline <free-port> D:\backups\restored-before-upgrade
Compare-Baseline D:\backups\baseline-source D:\backups\restored-before-upgrade
```

Expected: no output. Then `docker compose -p <restore-project> stop app` and check that the SQL fingerprint of step 2 is unchanged.

## 3. Schema upgrade

Prerequisites: a verified backup (section 1) and a verified restore of it (section 2). Upgrade the restored copy first; promote only after
every check passes. List the migrations that must be applied: `git diff --name-only --diff-filter=A <old-revision> <new-revision> -- src/main/resources/db/migration`.

```powershell
git switch --detach <new-revision>
```

```powershell
$env:APP_PORT = '<free-port>'
docker compose -p <restore-project> up -d --build app
```

Flyway runs when the application starts and applies every migration newer than the database. Expected checks:

1. The application log shows `Migrating schema "public" to version "<n> - <description>"` and `Successfully applied <k> migration(s)`
   (`docker compose -p <restore-project> logs app`).
2. The history, listed with `select version||':'||success||':'||checksum from flyway_schema_history order by installed_rank`, keeps every
   old row (version, success, checksum) unchanged in the same order; the rows after them are **exactly** the versions listed by the `git diff`
   above, each with `true`.
3. `Capture-Baseline <free-port> D:\backups\after-upgrade` and `Compare-Baseline D:\backups\baseline-source D:\backups\after-upgrade`
   print nothing (control application, its history, analysis and manager actions identical, byte for byte).
4. Columns that existed before the upgrade are identical in every table (the row-hash comparison of section 2, step 2, computed with the
   old column list). Any new column must be listed and explained (rehearsal: `fact_questions.topic`, value `LEGACY_UNCLASSIFIED` for the existing row,
   as written in `V12__fact_question_topics.sql`).

Migrations are forward-only and are not undone in place.

## 4. Return to the previous application version

Do not run the previous version against a database that has already been upgraded: in the rehearsal the V11 application did start on the V12
database (Flyway did not refuse it), but it does not know the new schema and its writes against that schema were not exercised, so it is not a
supported state. Return by restoring the **pre-upgrade backup** into a new project. In this order:

1. Run the three "nothing exists" listings of section 2 for `<rollback-project>` first; every one must print nothing. Only then
   run `docker compose -p <rollback-project> up -d db --wait` and the creation-time, empty-database and restore commands of section 2 for
   `<rollback-project>` (all section 2 checks before starting any application, including the history and row-hash comparison).
2. Start the previous revision explicitly:

```powershell
git switch --detach <old-revision>
```

```powershell
$env:APP_PORT = '<free-port>'
docker compose -p <rollback-project> up -d --build app
```

3. When the application answers on `<free-port>`, capture and compare:

```powershell
Capture-Baseline <free-port> D:\backups\rollback
Compare-Baseline D:\backups\baseline-source D:\backups\rollback
```

Expected: the history equals the source history (no migration applied) and `Compare-Baseline` prints nothing.
Data entered after the backup is not in that copy; capture anything needed from the upgraded database before discarding it. Remove
`$env:APP_PORT` from the session afterwards (`Remove-Item Env:APP_PORT`).

## 5. Cleanup of the TASK-041 rehearsal only

The rehearsal leaves its containers **stopped, not removed**, and keeps three volumes and three networks. After an interrupted or failed run
the same resources can remain. There is exactly one removal path, and it is the script; this document contains no manual removal command:

```powershell
.\tools\rehearse-database-recovery.ps1 -Cleanup
```

What it does, in this order:

1. Records an inventory of the protected environments (`bla-task023*`, `bla-task026*`, the default project, containers publishing 8092/8093,
   with volume creation times).
2. Collects every container, volume and network that has a reserved name (`bla-task041*`) **or** carries the Compose project label of one of
   the three rehearsal projects (`bla-task041-src`, `-rst`, `-rbk`).
3. Requires that **each one** carries the rehearsal ownership label `bla.rehearsal=task041` (the rehearsal puts it on its application containers
   and, through an override file, on every Compose-created database container, volume and network). If a single resource lacks it, or any
   inspection fails, the script stops with a message that names the resources and **removes nothing**. Investigate such resources by hand; they are not the
   rehearsal's.
4. Removes the verified containers, then networks, then volumes, by ID or name. It never calls `docker compose down`.
5. Records the protected inventory again and exits with 1 if it changed.

Afterwards `docker ps -a -q --filter "name=bla-task041"`, `docker volume ls -q --filter "name=bla-task041"` and
`docker network ls -q --filter "name=bla-task041"` print nothing. The script never takes a project name from its caller, so it cannot be pointed at
`bla-task023`, the pilot or any other project.

## Rehearsal

```powershell
.\tools\rehearse-database-recovery.ps1 -OldRevision <old> -NewRevision <new> -OutDir <new directory outside the repository>
```

The isolation is fixed in the script, not configurable: Compose projects `bla-task041-src`, `bla-task041-rst`, `bla-task041-rbk`, loopback
ports 8101–8103, containers `bla-task041-*`. The only inputs are two Git revisions (resolved to 40-hex commits) and the evidence directory; none
reaches a shell command string. Before creating anything it fails closed if any container, volume or network named `bla-task041*` exists, if a port
is busy or if Docker cannot be inspected (also if any resource carries a reserved Compose project label under another name), and it records an inventory of the protected environments before and after (they must be identical).
It builds both revisions from Git objects (`git archive` to a tar file piped to `docker build` stdin; no checkout, no worktree), runs DEMO only (no
provider key is passed), seeds one fictional control application (bakery DEMO route, analysis, manager TAKE and CLOSE) and then: takes the baseline
API capture; stops the source application and verifies it stopped and that no session remains; backs up; restores into a volume it verifies was created by this
run; compares restored SQL fingerprints and, with the old application, the API files byte for byte **before** upgrading (these checks abort the run on
failure); upgrades with the new application and checks the preserved old Flyway history and the exact applied versions; compares API files and SQL again;
informationally starts the old application on the upgraded database; restores the backup into a third volume and runs the old application there. It
stops only containers it created, by ID, verifies each stop by the observed container state, reports a failed stop as failed and finally writes the
observed state of all rehearsal containers (none running expected). Every Compose-created database container, volume and network gets the ownership label
`bla.rehearsal=task041` through an override file written to the evidence directory (`compose.yaml` itself is unchanged), and each is checked to carry it. It exits with 1 if any
check fails. The applications run with `docker run` on the Compose network (two revisions from Git objects without a checkout); the database commands are
those above.
