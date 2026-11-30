<#
  TASK-041 rehearsal: backup, restore to a distinct empty volume, schema upgrade and return to the previous version.
  DEMO mode only: no provider key is passed, no paid call is possible. Fictional data only.
  Uses dedicated Compose projects (<Prefix>-src, -rst, -rbk), dedicated ports and volumes; it never touches DEMO on 8092,
  project bla-task023, the pilot on 8093 or any other existing project. Evidence goes to -OutDir (must not exist, outside the repository).
  Procedure and expected checks: docs/database-recovery.md
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$OldRevision,
    [Parameter(Mandatory)][string]$NewRevision,
    [Parameter(Mandatory)][string]$OutDir,
    [string]$Prefix = 'bla-task041',
    [int]$PortSource = 8101,
    [int]$PortRestore = 8102,
    [int]$PortRollback = 8103
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
$Repo = Split-Path $PSScriptRoot -Parent
$DbUser = 'loan_assistant'; $DbName = 'business_loan_assistant'; $DbPassword = 'local_demo_password'
if (Test-Path -LiteralPath $OutDir) { throw "OutDir $OutDir already exists; a rehearsal never overwrites evidence." }
if ($Prefix -in @('bla-task023', 'business-loan-assistant') -or $Prefix -like 'bla-task02[0-3]*') { throw 'Prefix would collide with a protected project.' }
foreach ($p in $PortSource, $PortRestore, $PortRollback) { if ($p -in @(8080, 8081, 8090, 8091, 8092, 8093, 5433)) { throw "Port $p belongs to an existing environment." } }
New-Item -ItemType Directory -Path $OutDir | Out-Null
$log = Join-Path $OutDir 'steps.log'
$checks = [System.Collections.Generic.List[object]]::new()

function Note([string]$m) { $l = "[$([DateTime]::UtcNow.ToString('HH:mm:ss'))] $m"; Write-Host $l; Add-Content -LiteralPath $log -Value $l -Encoding utf8 }
function Check([string]$name, [bool]$ok, [string]$detail) {
    $checks.Add([pscustomobject]@{ check = $name; result = $(if ($ok) { 'PASS' } else { 'FAIL' }); detail = $detail })
    Note "CHECK $name => $(if ($ok) { 'PASS' } else { 'FAIL' }) $detail"
}
function Native([string]$what, [scriptblock]$cmd) {
    $out = & $cmd 2>&1
    if ($LASTEXITCODE -ne 0) { throw "$what failed (exit $LASTEXITCODE): $($out | Select-Object -Last 5 | Out-String)" }
    return $out
}
function Git-Rev([string]$r) { (Native "git rev-parse $r" { git -C $Repo rev-parse --verify "$r^{commit}" }).Trim() }
function Migrations([string]$sha) {
    @(git -C $Repo ls-tree --name-only $sha src/main/resources/db/migration/ | ForEach-Object { Split-Path $_ -Leaf } |
        Sort-Object { [int](($_ -replace '^V(\d+)__.*', '$1')) })
}
function Project([string]$suffix) { "$Prefix-$suffix" }
function Psql([string]$project, [string]$sql) {
    $o = @(docker compose -f "$Repo\compose.yaml" -p $project exec -T db psql -v ON_ERROR_STOP=1 -U $DbUser -d $DbName -At -F '|' -c $sql 2>&1)
    if ($LASTEXITCODE -ne 0) { throw "psql failed in $project`: $($o | Out-String)" }
    return $o
}
function Psql1([string]$project, [string]$sql) { @(Psql $project $sql)[0] }
function Db-Up([string]$project) {
    $env:APP_PORT = '0'
    Native "compose up db $project" { docker compose -f "$Repo\compose.yaml" -p $project up -d db --wait } | Out-Null
}
function Start-App([string]$project, [string]$image, [int]$port, [string]$name) {
    docker rm -f $name 2>&1 | Out-Null
    Native "docker run $name" { docker run -d --name $name --network "${project}_default" -p "127.0.0.1:${port}:8080" `
            -e "SPRING_DATASOURCE_URL=jdbc:postgresql://db:5432/$DbName" -e "SPRING_DATASOURCE_USERNAME=$DbUser" `
            -e "SPRING_DATASOURCE_PASSWORD=$DbPassword" -e LOAN_AI_MODE=DEMO $image } | Out-Null
}
function Wait-App([int]$port, [string]$name, [bool]$expectFailure = $false) {
    foreach ($i in 1..60) {
        try { $c = Invoke-RestMethod "http://127.0.0.1:$port/api/ui/config" -TimeoutSec 3; return $c } catch { }
        $state = (docker inspect $name --format '{{.State.Status}}' 2>&1)
        if ($state -ne 'running') { if ($expectFailure) { return $null }; throw "Container $name is $state; see logs." }
        Start-Sleep -Seconds 3
    }
    if ($expectFailure) { return $null }
    throw "Application $name did not become ready."
}
function Stop-App([string]$name) { docker stop $name 2>&1 | Out-Null }
function Api([int]$port, [string]$method, [string]$path, [string]$body) {
    $h = @{}
    if ($method -ne 'GET') { $h['Idempotency-Key'] = [guid]::NewGuid().ToString() }
    $a = @{ Uri = "http://127.0.0.1:$port$path"; Method = $method; Headers = $h; SkipHttpErrorCheck = $true; UseBasicParsing = $true; TimeoutSec = 60 }
    if ($body) { $a.Body = [Text.Encoding]::UTF8.GetBytes($body); $a.ContentType = 'application/json; charset=utf-8' }
    Invoke-WebRequest @a
}
function Api-Json([int]$port, [string]$method, [string]$path, [string]$body) {
    $r = Api $port $method $path $body
    if ($r.StatusCode -ne 201 -and $r.StatusCode -ne 200) { throw "$method $path returned HTTP $($r.StatusCode): $($r.Content)" }
    return [pscustomobject]@{ Json = ($r.Content | ConvertFrom-Json -Depth 50); Location = ($r.Headers['Location'] | Select-Object -First 1) }
}

# ---- identify the revisions -------------------------------------------------------------------------------------------
$old = Git-Rev $OldRevision; $new = Git-Rev $NewRevision
$oldMig = Migrations $old; $newMig = Migrations $new
$pending = @($newMig | Where-Object { $_ -notin $oldMig })
$removed = @($oldMig | Where-Object { $_ -notin $newMig })
Note "Old revision $old ($($oldMig.Count) migrations, last $($oldMig[-1]))"
Note "New revision $new ($($newMig.Count) migrations, last $($newMig[-1]))"
Note "Pending migrations: $($pending -join ', ')"
Check 'at least one real migration is pending' ($pending.Count -ge 1 -and $removed.Count -eq 0) "pending=[$($pending -join ',')] removed=[$($removed -join ',')]"
if ($pending.Count -lt 1 -or $removed.Count) { throw 'Chosen revisions do not provide a pure forward migration.' }
$imgOld = "$Prefix-app:old-$($old.Substring(0, 8))"; $imgNew = "$Prefix-app:new-$($new.Substring(0, 8))"
$pSrc = Project 'src'; $pRst = Project 'rst'; $pRbk = Project 'rbk'
$cSrc = "$Prefix-src-app"; $cRst = "$Prefix-rst-app"; $cRstOld = "$Prefix-rst-oldapp"; $cRbk = "$Prefix-rbk-app"
foreach ($p in $pSrc, $pRst, $pRbk) {
    $existing = @(docker volume ls -q --filter "name=^${p}_postgres-data$")
    if ($existing.Count) { throw "Volume ${p}_postgres-data already exists; choose another -Prefix or remove it first." }
}

# ---- build both versions from Git objects (no checkout, no worktree) --------------------------------------------------
Note 'Building images from git archive (old and new).'
cmd /c "git -C `"$Repo`" archive $old | docker build -t $imgOld - > `"$OutDir\build-old.log`" 2>&1"
if ($LASTEXITCODE -ne 0) { throw 'Build of the old image failed.' }
cmd /c "git -C `"$Repo`" archive $new | docker build -t $imgNew - > `"$OutDir\build-new.log`" 2>&1"
if ($LASTEXITCODE -ne 0) { throw 'Build of the new image failed.' }

# ---- source environment on the OLD version, seed one control application ----------------------------------------------
Note "Starting source environment ($pSrc) on the old version."
Db-Up $pSrc
Start-App $pSrc $imgOld $PortSource $cSrc
$cfg = Wait-App $PortSource $cSrc
Check 'source app runs old version in DEMO' ($cfg.aiMode -eq 'DEMO') "aiMode=$($cfg.aiMode)"
$pgVersion = Psql1 $pSrc 'select version()'
$fwSrc = @(Psql $pSrc 'select version||'':''||success||'':''||checksum from flyway_schema_history order by installed_rank')
Note "PostgreSQL: $pgVersion"
Note "Flyway (source): $($fwSrc -join ' ')"
Check 'source Flyway last version equals the old revision last migration' ((Psql1 $pSrc 'select max(version::int) from flyway_schema_history where success') -eq ([string][int]($oldMig[-1] -replace '^V(\d+)__.*', '$1'))) "last=$($oldMig[-1])"

Note 'Seeding the fictional control application (bakery DEMO route + manager TAKE and CLOSE).'
$appBody = @{ businessName = 'Учебная пекарня'; industry = 'Производство продуктов'; businessAgeMonths = 18; requestedAmount = 600000; termMonths = 12; loanPurpose = 'Пополнение запасов'
    businessDescription = 'Выручка 900000 рублей в месяц. Расходы 600000 рублей в месяц. Платежи 50000 рублей в месяц.' } | ConvertTo-Json -Compress
$app = Api-Json $PortSource POST '/api/applications' $appBody
$appPath = $app.Location; $appId = $app.Json.id
$att = Api-Json $PortSource POST "$appPath/fact-attempts" '{"dataVersion":1}'
$attPath = $att.Location; $attId = $att.Json.attemptId
$adv = Api-Json $PortSource POST "$attPath/advance" '{"expectedDataVersion":1}'
$q = $adv.Json.dialogue[-1].question
$null = Api-Json $PortSource POST "$attPath/answers" (@{ round = $q.round; questionId = $q.questionId; answer = 'Источник: бизнес.' } | ConvertTo-Json -Compress)
$adv2 = Api-Json $PortSource POST "$attPath/advance" '{"expectedDataVersion":1}'
if ($adv2.Json.state -ne 'SUMMARY_READY') { throw "Dialogue state $($adv2.Json.state), expected SUMMARY_READY." }
$conf = Api-Json $PortSource POST "$attPath/confirmations" ('{"expectedDataVersion":1,"facts":' + ($adv2.Json.facts | ConvertTo-Json -Depth 40 -Compress) + '}')
$confId = $conf.Json.confirmationId
$an = Api-Json $PortSource POST "$appPath/analyses" (@{ expectedDataVersion = 1; confirmationId = $confId; expectedProductVersion = 'working-capital-demo-v1' } | ConvertTo-Json -Compress)
$opId = $an.Json.operationId
$take = Api-Json $PortSource POST "/api/manager/applications/$appId/reviews/$opId/take" '{"expectedDataVersion":1,"expectedReviewStatus":"NEW"}'
$close = Api-Json $PortSource POST "/api/manager/applications/$appId/reviews/$opId/close" '{"expectedDataVersion":1,"expectedReviewStatus":"IN_PROGRESS","comment":"Сведения и график рассмотрены. Учебное рассмотрение завершено."}'
Check 'control application is analysed and closed' ($an.Json.report.verdict -eq 'RECOMMEND_FOR_REVIEW' -and $close.Json.action -eq 'CLOSE') "verdict=$($an.Json.report.verdict) application=$appId analysis=$opId actions=$($take.Json.actionId),$($close.Json.actionId)"
$ids = [ordered]@{ applicationId = $appId; attemptId = $attId; confirmationId = $confId; analysisOperationId = $opId; takeActionId = $take.Json.actionId; closeActionId = $close.Json.actionId }
($ids | ConvertTo-Json) | Set-Content -LiteralPath (Join-Path $OutDir 'control-ids.json') -Encoding utf8

$endpoints = [ordered]@{
    'application'        = "/api/applications/$appId"
    'version-1'          = "/api/applications/$appId/versions/1"
    'attempts'           = "/api/applications/$appId/fact-attempts"
    'attempt'            = "/api/applications/$appId/fact-attempts/$attId"
    'confirmations'      = "/api/applications/$appId/fact-attempts/$attId/confirmations"
    'confirmation'       = "/api/applications/$appId/fact-attempts/$attId/confirmations/$confId"
    'analyses'           = "/api/applications/$appId/analyses"
    'analysis'           = "/api/applications/$appId/analyses/$opId"
    'manager-reviews'    = '/api/manager/reviews?scope=all'
    'manager-review'     = "/api/manager/applications/$appId/reviews/$opId"
    'manager-action-take'  = "/api/manager/applications/$appId/reviews/$opId/actions/$($take.Json.actionId)"
    'manager-action-close' = "/api/manager/applications/$appId/reviews/$opId/actions/$($close.Json.actionId)"
}
function Capture-Api([int]$port, [string]$label) {
    $dir = Join-Path $OutDir "api-$label"; New-Item -ItemType Directory -Path $dir | Out-Null
    foreach ($k in $endpoints.Keys) {
        $r = Api $port GET $endpoints[$k]
        if ($r.StatusCode -ne 200) { throw "GET $($endpoints[$k]) on $label returned HTTP $($r.StatusCode)." }
        Set-Content -LiteralPath (Join-Path $dir "$k.json") -Value $r.Content -Encoding utf8
    }
    return $dir
}
function Compare-Api([string]$baseDir, [string]$otherDir, [string]$name) {
    $diff = @()
    foreach ($k in $endpoints.Keys) {
        $a = Get-Content -LiteralPath (Join-Path $baseDir "$k.json") -Raw; $b = Get-Content -LiteralPath (Join-Path $otherDir "$k.json") -Raw
        if ($a -ne $b) { $diff += $k }
    }
    Check $name ($diff.Count -eq 0) "endpoints compared=$($endpoints.Count) differing=[$($diff -join ',')]"
    return $diff
}
$baseline = Capture-Api $PortSource 'baseline-source'

# Fingerprint: per table row count + md5 over the text of every row, using the SOURCE column list so that an additive column is visible separately.
$tables = @(Psql $pSrc "select table_name from information_schema.tables where table_schema='public' and table_type='BASE TABLE' and table_name<>'flyway_schema_history' order by 1")
$columnList = [ordered]@{}
foreach ($t in $tables) { $columnList[$t] = Psql1 $pSrc "select string_agg(quote_ident(column_name), ',' order by ordinal_position) from information_schema.columns where table_schema='public' and table_name='$t'" }
function Fingerprint([string]$project) {
    $fp = [ordered]@{}
    foreach ($t in $columnList.Keys) {
        $c = $columnList[$t]
        $fp[$t] = Psql1 $project "select count(*)||':'||coalesce(md5(string_agg(x::text, '|' order by x::text)), '-') from (select $c from $t) x"
    }
    return $fp
}
function Compare-Fp($a, $b, [string]$name, [string[]]$allowDifferent = @()) {
    $d = @($a.Keys | Where-Object { $a[$_] -ne $b[$_] })
    $unexpected = @($d | Where-Object { $_ -notin $allowDifferent })
    Check $name ($unexpected.Count -eq 0) "tables=$($a.Count) rows(total)=$(($a.Values | ForEach-Object { [int]($_ -split ':')[0] } | Measure-Object -Sum).Sum) differing=[$($d -join ',')] unexpected=[$($unexpected -join ',')]"
    return $d
}
$fpSource = Fingerprint $pSrc
($fpSource | ConvertTo-Json) | Set-Content (Join-Path $OutDir 'fingerprint-source.json') -Encoding utf8
$rowTotal = ($fpSource.Values | ForEach-Object { [int]($_ -split ':')[0] } | Measure-Object -Sum).Sum
Check 'source holds control data' ($rowTotal -gt 0 -and [int]($fpSource['application_drafts'] -split ':')[0] -ge 1 -and [int]($fpSource['manager_actions'] -split ':')[0] -ge 2) "tables=$($fpSource.Count) rows=$rowTotal"

# ---- backup (application stopped = consistent), copy out, checksum ---------------------------------------------------
Note 'Stopping the source application and taking the pre-upgrade backup (pg_dump custom format).'
Stop-App $cSrc
$dbContainer = (docker compose -f "$Repo\compose.yaml" -p $pSrc ps -q db).Trim()
Native 'pg_dump' { docker exec $dbContainer pg_dump -U $DbUser -d $DbName -Fc -f /tmp/pre-upgrade.dump } | Out-Null
$backup = Join-Path $OutDir 'pre-upgrade.dump'
Native 'docker cp dump out' { docker cp "${dbContainer}:/tmp/pre-upgrade.dump" $backup } | Out-Null
$backupHash = (Get-FileHash -LiteralPath $backup -Algorithm SHA256).Hash
Note "Backup $backup size=$((Get-Item $backup).Length) sha256=$backupHash"
Check 'backup file exists and is non-empty' ((Get-Item $backup).Length -gt 1000) "sha256=$backupHash"
$listing = Native 'pg_restore --list' { docker exec $dbContainer pg_restore --list /tmp/pre-upgrade.dump }
Set-Content -LiteralPath (Join-Path $OutDir 'backup-toc.txt') -Value $listing -Encoding utf8

function Restore-Into([string]$project) {
    Db-Up $project
    $rows = [int](Psql1 $project "select count(*) from information_schema.tables where table_schema='public'")
    Check "target volume of $project is empty before restore" ($rows -eq 0) "public tables=$rows"
    if ($rows -ne 0) { throw 'Target database is not empty; refusing to restore.' }
    $c = (docker compose -f "$Repo\compose.yaml" -p $project ps -q db).Trim()
    Native 'docker cp dump in' { docker cp $backup "${c}:/tmp/pre-upgrade.dump" } | Out-Null
    Native 'pg_restore' { docker exec $c pg_restore -U $DbUser -d $DbName --no-owner --exit-on-error /tmp/pre-upgrade.dump } | Out-Null
}

# ---- restore to a distinct empty volume, check against the source BEFORE updating -------------------------------------
Note "Restoring into the distinct empty volume of $pRst."
Restore-Into $pRst
$fwRst = @(Psql $pRst 'select version||'':''||success||'':''||checksum from flyway_schema_history order by installed_rank')
Check 'restored Flyway history equals the source history' (($fwRst -join ' ') -eq ($fwSrc -join ' ')) "entries=$($fwRst.Count)"
$fpRestored = Fingerprint $pRst
$null = Compare-Fp $fpSource $fpRestored 'restored database equals the source (row counts and row hashes, every table)'
$restoredBaselineRows = @(Psql $pRst "select id from application_drafts where id='$appId'")
Check 'control application exists in the restored database' ($restoredBaselineRows.Count -eq 1) "id=$appId"

# ---- upgrade: current application against the restored database -----------------------------------------------------
Note 'Starting the NEW application against the restored (pre-migration) database; Flyway must apply the pending migrations.'
Start-App $pRst $imgNew $PortRestore $cRst
$cfg2 = Wait-App $PortRestore $cRst
$fwUp = @(Psql $pRst 'select version||'':''||success from flyway_schema_history order by installed_rank')
$appliedNow = @($fwUp | Where-Object { $_ -notin @($fwRst | ForEach-Object { ($_ -split ':')[0..1] -join ':' }) })
Check 'Flyway applied exactly the pending migrations' ($appliedNow.Count -eq $pending.Count -and (@($appliedNow | Where-Object { $_ -notlike '*:true' }).Count -eq 0)) "newRows=[$($appliedNow -join ',')] pending=[$($pending -join ',')]"
$fwDetail = Psql $pRst "select installed_rank||'|'||version||'|'||description||'|'||success from flyway_schema_history order by installed_rank"
Set-Content -LiteralPath (Join-Path $OutDir 'flyway-after-upgrade.txt') -Value $fwDetail -Encoding utf8
$upgradeLog = (docker logs $cRst 2>&1 | Select-String -Pattern 'Migrating schema|Successfully applied|Current version|Schema .* is up to date' | ForEach-Object { $_.Line })
Set-Content -LiteralPath (Join-Path $OutDir 'upgrade-flyway-log.txt') -Value $upgradeLog -Encoding utf8
Check 'application log shows a Flyway migration' (@($upgradeLog | Where-Object { $_ -match 'Migrating schema' }).Count -ge 1) "lines=$(@($upgradeLog).Count)"
$afterDir = Capture-Api $PortRestore 'after-upgrade'
$null = Compare-Api $baseline $afterDir 'after upgrade: control application, history, analysis and manager action equal the pre-upgrade baseline (API)'
$fpAfter = Fingerprint $pRst
$null = Compare-Fp $fpSource $fpAfter 'after upgrade: every pre-existing column of every table equals the pre-upgrade baseline (SQL)'
$newCols = @(Psql $pRst "select c.table_name||'.'||c.column_name from information_schema.columns c join information_schema.tables t on t.table_schema=c.table_schema and t.table_name=c.table_name where c.table_schema='public' and t.table_type='BASE TABLE' and c.table_name<>'flyway_schema_history' order by 1" | Where-Object { $_ -notin @($columnList.Keys | ForEach-Object { $t = $_; ($columnList[$t] -split ',') | ForEach-Object { "$t." + ($_ -replace '"', '') } }) })
Note "Columns added by the migration: $($newCols -join ', ')"
Set-Content -LiteralPath (Join-Path $OutDir 'columns-added.txt') -Value $newCols -Encoding utf8
$topics = @(Psql $pRst "select topic||':'||count(*) from fact_questions group by topic order by 1")
Note "fact_questions.topic distribution after upgrade: $($topics -join ', ')"
Stop-App $cRst

# ---- previous version against the UPGRADED database (informational) ------------------------------------------------------
Note 'Informational: the OLD application against the upgraded database.'
Start-App $pRst $imgOld $PortRestore $cRstOld
$oldOnNew = Wait-App $PortRestore $cRstOld $true
$oldOnNewLog = (docker logs $cRstOld 2>&1 | Select-String -Pattern 'Validate failed|Detected applied migration|not resolved locally|APPLICATION FAILED|Started BusinessLoanAssistantApplication' | Select-Object -First 6 | ForEach-Object { $_.Line })
Set-Content -LiteralPath (Join-Path $OutDir 'old-app-on-upgraded-db.txt') -Value (@("started=$($null -ne $oldOnNew)") + @($oldOnNewLog)) -Encoding utf8
Note "Old application on the upgraded database started=$($null -ne $oldOnNew); lines: $($oldOnNewLog -join ' || ')"
Stop-App $cRstOld

# ---- return to the previous version on a database restored from the PRE-UPGRADE backup ---------------------------------
Note "Rollback rehearsal: restoring the pre-upgrade backup into the distinct empty volume of $pRbk and starting the OLD application."
Restore-Into $pRbk
$fpRbk = Fingerprint $pRbk
$null = Compare-Fp $fpSource $fpRbk 'rollback database equals the source before any application start'
Start-App $pRbk $imgOld $PortRollback $cRbk
$cfg3 = Wait-App $PortRollback $cRbk
Check 'old application starts on the restored pre-upgrade database' ($cfg3.aiMode -eq 'DEMO') "aiMode=$($cfg3.aiMode)"
Check 'rollback database stays at the old Flyway state' ((@(Psql $pRbk 'select version||'':''||success||'':''||checksum from flyway_schema_history order by installed_rank') -join ' ') -eq ($fwSrc -join ' ')) 'history equals the source history'
$rbDir = Capture-Api $PortRollback 'rollback'
$null = Compare-Api $baseline $rbDir 'rollback: old application returns the pre-upgrade baseline (API)'
$fpRbk2 = Fingerprint $pRbk
$null = Compare-Fp $fpSource $fpRbk2 'rollback: database unchanged after the old application ran'
Stop-App $cRbk

# ---- summary ---------------------------------------------------------------------------------------------------------
$summary = [ordered]@{
    oldRevision = $old; newRevision = $new; pendingMigrations = $pending; postgres = $pgVersion
    flywaySource = $fwSrc; flywayAfterUpgrade = $fwUp; backupFile = $backup; backupSha256 = $backupHash
    projects = @($pSrc, $pRst, $pRbk); volumes = @("${pSrc}_postgres-data", "${pRst}_postgres-data", "${pRbk}_postgres-data")
    images = @($imgOld, $imgNew); ports = @($PortSource, $PortRestore, $PortRollback)
    control = $ids; columnsAdded = $newCols; topicDistribution = $topics
    oldAppOnUpgradedDb = [ordered]@{ started = ($null -ne $oldOnNew); lines = $oldOnNewLog }
    checks = $checks; failed = @($checks | Where-Object { $_.result -ne 'PASS' }).Count
}
($summary | ConvertTo-Json -Depth 8) | Set-Content -LiteralPath (Join-Path $OutDir 'rehearsal-result.json') -Encoding utf8
Note "Rehearsal finished: $($checks.Count) checks, $($summary.failed) failed. Containers are stopped; volumes are kept for inspection (cleanup commands: docs/database-recovery.md)."
if ($summary.failed) { exit 1 }
