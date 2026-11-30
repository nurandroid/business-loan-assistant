<#
  TASK-041 rehearsal: backup, restore to a distinct empty volume, schema upgrade and return to the previous version.
  DEMO mode only: no provider key is passed, no paid call is possible. Fictional data only.

  Isolation is fixed, not configurable: Compose projects bla-task041-src / bla-task041-rst / bla-task041-rbk, loopback ports
  8101 / 8102 / 8103, containers named bla-task041-*. The run aborts before creating anything if any of those names, volumes,
  networks or ports already exist or cannot be inspected. It never touches DEMO (8092, bla-task023), the pilot (8093) or any other
  project, and it stops only containers it created itself (by ID). Evidence goes to -OutDir (must not exist).

  .\tools\rehearse-database-recovery.ps1 -OldRevision <rev> -NewRevision <rev> -OutDir <new directory>
  .\tools\rehearse-database-recovery.ps1 -Cleanup        # removes only the resources of this rehearsal (literal names, ownership checked)

  Procedure and expected checks: docs/database-recovery.md
#>
[CmdletBinding(DefaultParameterSetName = 'Run')]
param(
    [Parameter(ParameterSetName = 'Run', Mandatory)][string]$OldRevision,
    [Parameter(ParameterSetName = 'Run', Mandatory)][string]$NewRevision,
    [Parameter(ParameterSetName = 'Run', Mandatory)][string]$OutDir,
    [Parameter(ParameterSetName = 'Cleanup', Mandatory)][switch]$Cleanup
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
$Repo = Split-Path $PSScriptRoot -Parent
$ComposeFile = Join-Path $Repo 'compose.yaml'
$DbUser = 'loan_assistant'; $DbName = 'business_loan_assistant'; $DbPassword = 'local_demo_password'

# Fixed isolation set (TASK-041). Nothing below is taken from user input.
$pSrc = 'bla-task041-src'; $pRst = 'bla-task041-rst'; $pRbk = 'bla-task041-rbk'
$PortSource = 8101; $PortRestore = 8102; $PortRollback = 8103
$cSrc = 'bla-task041-src-app'; $cRstOld = 'bla-task041-rst-oldapp'; $cRst = 'bla-task041-rst-app'; $cRstOld2 = 'bla-task041-rst-oldapp-on-upgraded'; $cRbk = 'bla-task041-rbk-app'
$AppContainers = @($cSrc, $cRstOld, $cRst, $cRstOld2, $cRbk)
$Projects = @($pSrc, $pRst, $pRbk)
$OwnerLabel = 'bla.rehearsal=task041'

function Native([string]$what, [scriptblock]$cmd) {
    $out = & $cmd 2>&1
    if ($LASTEXITCODE -ne 0) { throw "$what failed (exit $LASTEXITCODE): $($out | Select-Object -Last 5 | Out-String)" }
    return $out
}

function Protected-Inventory() {
    $rows = @(Native 'protected containers' { docker ps -a --no-trunc --format '{{.ID}} {{.Names}} {{.State}}' --filter 'name=bla-task023' --filter 'name=bla-task026' --filter 'name=business-loan-assistant' })
    $rows += @(Native 'protected publishers' { docker ps -a --no-trunc --format '{{.ID}} {{.Names}} {{.State}}' --filter 'publish=8092' --filter 'publish=8093' })
    $vols = @(Native 'protected volumes' { docker volume ls -q --filter 'name=bla-task023' --filter 'name=bla-task026' --filter 'name=business-loan-assistant' })
    $vols = @($vols | ForEach-Object { "$_ " + (Native 'volume inspect' { docker volume inspect -f '{{.CreatedAt}}' $_ }).Trim() })
    return (@($rows + $vols | Where-Object { $_ } | Sort-Object -Unique) -join "`n")
}

# ---- scoped cleanup: the ONLY removal path (also after an interrupted run) --------------------------------------------------
# Every container, volume and network that carries a reserved rehearsal name or a reserved Compose project label must ALSO carry the
# rehearsal ownership label. If one does not, or one cannot be inspected, nothing at all is removed. No `compose down` is used.
if ($Cleanup) {
    $before = Protected-Inventory
    Write-Host "Protected inventory before cleanup:`n$before"
    $candC = @(); $candV = @(); $candN = @()
    $candC += @(Native 'list containers by name' { docker ps -a -q --filter 'name=bla-task041' })
    $candV += @(Native 'list volumes by name' { docker volume ls -q --filter 'name=bla-task041' })
    $candN += @(Native 'list networks by name' { docker network ls -q --filter 'name=bla-task041' })
    foreach ($p in $Projects) {
        $lab = "label=com.docker.compose.project=$p"
        $candC += @(Native "list containers of $p" { docker ps -a -q --filter $lab })
        $candV += @(Native "list volumes of $p" { docker volume ls -q --filter $lab })
        $candN += @(Native "list networks of $p" { docker network ls -q --filter $lab })
    }
    $ownC = @(Native 'owned containers' { docker ps -a -q --filter "label=$OwnerLabel" })
    $ownV = @(Native 'owned volumes' { docker volume ls -q --filter "label=$OwnerLabel" })
    $ownN = @(Native 'owned networks' { docker network ls -q --filter "label=$OwnerLabel" })
    $candC = @($candC | Where-Object { $_ } | Sort-Object -Unique); $candV = @($candV | Where-Object { $_ } | Sort-Object -Unique); $candN = @($candN | Where-Object { $_ } | Sort-Object -Unique)
    $foreign = @()
    foreach ($cid in @($candC | Where-Object { $_ -notin $ownC })) { $foreign += "container $cid ($((Native 'inspect' { docker inspect -f '{{.Name}}' $cid }).Trim()))" }
    $foreign += @($candV | Where-Object { $_ -notin $ownV } | ForEach-Object { "volume $_" })
    $foreign += @($candN | Where-Object { $_ -notin $ownN } | ForEach-Object { "network $_" })
    if ($foreign.Count) {
        $afterRefusal = Protected-Inventory
        Write-Host "Protected inventory after the refused cleanup:`n$afterRefusal"
        Write-Host $(if ($before -ceq $afterRefusal) { 'Protected inventory unchanged.' } else { 'PROTECTED INVENTORY CHANGED' })
    }
    if ($foreign.Count) { throw "Cleanup refused, nothing was removed: resources under reserved rehearsal names or projects lack the rehearsal ownership label: $($foreign -join '; ')" }
    if (($candC.Count + $candV.Count + $candN.Count) -eq 0) { Write-Host 'Nothing to clean: no rehearsal resources exist.' }
    foreach ($id in $candC) { Native "rm container $id" { docker rm -f $id } | Out-Null; Write-Host "removed container $id" }
    foreach ($id in $candN) { Native "rm network $id" { docker network rm $id } | Out-Null; Write-Host "removed network $id" }
    foreach ($v in $candV) { Native "rm volume $v" { docker volume rm $v } | Out-Null; Write-Host "removed volume $v" }
    $after = Protected-Inventory
    Write-Host "Protected inventory after cleanup:`n$after"
    if ($before -cne $after) { Write-Host 'PROTECTED INVENTORY CHANGED'; exit 1 }
    Write-Host 'Protected inventory unchanged.'
    return
}

if (Test-Path -LiteralPath $OutDir) { throw "OutDir $OutDir already exists; a rehearsal never overwrites evidence." }
$old = (Native "git rev-parse old" { git -C $Repo rev-parse --verify "$OldRevision^{commit}" }).Trim()
$new = (Native "git rev-parse new" { git -C $Repo rev-parse --verify "$NewRevision^{commit}" }).Trim()
if ($old -notmatch '^[0-9a-f]{40}$' -or $new -notmatch '^[0-9a-f]{40}$') { throw 'Revision did not resolve to a 40-hex commit.' }

# ---- fail-closed preflight: nothing is created until every collision check has passed --------------------------------------
foreach ($p in $PortSource, $PortRestore, $PortRollback) {
    $l = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, $p)
    try { $l.Start() } catch { throw "Port $p is not free." } finally { try { $l.Stop() } catch { } }
}
Native 'docker info' { docker info --format '{{.ServerVersion}}' } | Out-Null
$collisions = @()
$collisions += @(Native 'list containers' { docker ps -a --format '{{.Names}}' --filter 'name=bla-task041' } | Where-Object { $_ })
$collisions += @(Native 'list volumes' { docker volume ls -q --filter 'name=bla-task041' } | Where-Object { $_ })
$collisions += @(Native 'list networks' { docker network ls --format '{{.Name}}' --filter 'name=bla-task041' } | Where-Object { $_ })
foreach ($p in $Projects) {   # resources carrying a reserved Compose project label under any other name
    $lab = "label=com.docker.compose.project=$p"
    $collisions += @(Native "list containers of $p" { docker ps -a --format '{{.Names}}' --filter $lab } | Where-Object { $_ })
    $collisions += @(Native "list volumes of $p" { docker volume ls -q --filter $lab } | Where-Object { $_ })
    $collisions += @(Native "list networks of $p" { docker network ls --format '{{.Name}}' --filter $lab } | Where-Object { $_ })
}
if ($collisions.Count) { throw "Existing resources collide with the rehearsal names: $($collisions -join ', '). Use -Cleanup only if they belong to an earlier rehearsal." }

New-Item -ItemType Directory -Path $OutDir | Out-Null
$log = Join-Path $OutDir 'steps.log'
$checks = [System.Collections.Generic.List[object]]::new()
$created = [System.Collections.Generic.List[object]]::new()   # containers created by THIS run: @{ id; name }
$runStart = [DateTime]::UtcNow
function Note([string]$m) { $l = "[$([DateTime]::UtcNow.ToString('HH:mm:ss'))] $m"; Write-Host $l; Add-Content -LiteralPath $log -Value $l -Encoding utf8 }
function Check([string]$name, [bool]$ok, [string]$detail, [bool]$fatal = $false) {
    $checks.Add([pscustomobject]@{ check = $name; result = $(if ($ok) { 'PASS' } else { 'FAIL' }); detail = $detail })
    Note "CHECK $name => $(if ($ok) { 'PASS' } else { 'FAIL' }) $detail"
    if ($fatal -and -not $ok) { throw "Fatal check failed: $name" }
}
$inventoryBefore = Protected-Inventory
# Ownership labels on every Compose-created resource (container, volume, network) through an override file kept with the evidence.
$Override = Join-Path $OutDir 'compose-owner-labels.yaml'
Set-Content -LiteralPath $Override -Encoding utf8 -Value @'
services:
  db:
    labels:
      bla.rehearsal: task041
volumes:
  postgres-data:
    labels:
      bla.rehearsal: task041
networks:
  default:
    labels:
      bla.rehearsal: task041
'@
Set-Content -LiteralPath (Join-Path $OutDir 'protected-inventory-before.txt') -Value $inventoryBefore -Encoding utf8

function Migrations([string]$sha) {
    @(git -C $Repo ls-tree --name-only $sha src/main/resources/db/migration/ | ForEach-Object { Split-Path $_ -Leaf } |
        Sort-Object { [int](($_ -replace '^V(\d+)__.*', '$1')) })
}
function Psql([string]$project, [string]$sql) {
    $o = @(docker compose -f $ComposeFile -f $Override -p $project exec -T db psql -v ON_ERROR_STOP=1 -U $DbUser -d $DbName -At -F '|' -c $sql 2>&1)
    if ($LASTEXITCODE -ne 0) { throw "psql failed in $project`: $($o | Out-String)" }
    return $o
}
function Psql1([string]$project, [string]$sql) { @(Psql $project $sql)[0] }
function Db-Up([string]$project) {
    Native "compose up db $project" { docker compose -f $ComposeFile -f $Override -p $project up -d db --wait } | Out-Null
    $id = (Native "ps db $project" { docker compose -f $ComposeFile -f $Override -p $project ps -q db }).Trim()
    $created.Add([pscustomobject]@{ id = $id; name = "$project-db" })
    $vol0 = "${project}_postgres-data"
    $owned = @(Native 'owned resources' { docker volume ls -q --filter "label=$OwnerLabel" --filter "name=^$vol0$" }) + @(Native 'owned container' { docker ps -a -q --filter "label=$OwnerLabel" --filter "id=$id" }) + @(Native 'owned network' { docker network ls -q --filter "label=$OwnerLabel" --filter "name=^${project}_default$" })
    Check "database container, volume and network of $project carry the rehearsal ownership label" (@($owned | Where-Object { $_ }).Count -eq 3) "owned=$(@($owned | Where-Object { $_ }).Count)/3" $true
    $vol = "${project}_postgres-data"
    $at = [DateTime]::Parse((Native "volume $vol" { docker volume inspect -f '{{.CreatedAt}}' $vol }).Trim()).ToUniversalTime()
    Check "volume $vol was created by this run" ($at -ge $runStart.AddSeconds(-5)) "createdAt=$($at.ToString('o')) runStart=$($runStart.ToString('o'))" $true
    return $id
}
function Start-App([string]$project, [string]$image, [int]$port, [string]$name) {
    $id = (Native "docker run $name" { docker run -d --name $name --label $OwnerLabel --network "${project}_default" -p "127.0.0.1:${port}:8080" `
            -e "SPRING_DATASOURCE_URL=jdbc:postgresql://db:5432/$DbName" -e "SPRING_DATASOURCE_USERNAME=$DbUser" `
            -e "SPRING_DATASOURCE_PASSWORD=$DbPassword" -e LOAN_AI_MODE=DEMO $image }).Trim()
    $created.Add([pscustomobject]@{ id = $id; name = $name })
    return $id
}
function Wait-App([int]$port, [string]$id, [bool]$expectFailure = $false) {
    foreach ($i in 1..60) {
        try { return (Invoke-RestMethod "http://127.0.0.1:$port/api/ui/config" -TimeoutSec 3) } catch { }
        $state = (docker inspect -f '{{.State.Status}}' $id 2>&1)
        if ($state -ne 'running') { if ($expectFailure) { return $null }; throw "Container $id is $state." }
        Start-Sleep -Seconds 3
    }
    if ($expectFailure) { return $null }
    throw "Application $id did not become ready."
}
function Stop-Container([string]$id, [string]$name) {
    Native "docker stop $name" { docker stop $id } | Out-Null
    $state = (Native "inspect $name" { docker inspect -f '{{.State.Status}}' $id }).Trim()
    Check "container $name stopped" ($state -eq 'exited') "state=$state" $true
}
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

try {
    # ---- identify the revisions ---------------------------------------------------------------------------------------
    $oldMig = Migrations $old; $newMig = Migrations $new
    $pending = @($newMig | Where-Object { $_ -notin $oldMig })
    $removed = @($oldMig | Where-Object { $_ -notin $newMig })
    $pendingVersions = @($pending | ForEach-Object { ($_ -replace '^V(\d+)__.*', '$1') })
    $oldLast = [string][int]($oldMig[-1] -replace '^V(\d+)__.*', '$1')
    Note "Old revision $old ($($oldMig.Count) migrations, last $($oldMig[-1]))"
    Note "New revision $new ($($newMig.Count) migrations, last $($newMig[-1]))"
    Note "Pending migrations: $($pending -join ', ')"
    Check 'at least one real migration is pending, none removed' ($pending.Count -ge 1 -and $removed.Count -eq 0) "pending=[$($pending -join ',')] removed=[$($removed -join ',')]" $true
    $imgOld = "bla-task041-app:old-$($old.Substring(0, 8))"; $imgNew = "bla-task041-app:new-$($new.Substring(0, 8))"

    # ---- build both versions from Git objects: tar file -> docker build stdin (no shell, no checkout, no worktree) -----------
    Note 'Building images from git archive (old and new).'
    foreach ($b in @(@{ rev = $old; img = $imgOld; tag = 'old' }, @{ rev = $new; img = $imgNew; tag = 'new' })) {
        $tar = Join-Path $OutDir "source-$($b.tag).tar"
        Native "git archive $($b.tag)" { git -C $Repo archive --format=tar -o $tar $b.rev } | Out-Null
        $p = Start-Process -FilePath docker -ArgumentList @('build', '-t', $b.img, '-') -RedirectStandardInput $tar `
            -RedirectStandardOutput (Join-Path $OutDir "build-$($b.tag).log") -RedirectStandardError (Join-Path $OutDir "build-$($b.tag).err.log") -Wait -PassThru -NoNewWindow
        if ($p.ExitCode -ne 0) { throw "Build of the $($b.tag) image failed (exit $($p.ExitCode))." }
        Remove-Item -LiteralPath $tar
    }

    # ---- source environment on the OLD version, seed one control application ----------------------------------------------
    Note "Starting source environment ($pSrc) on the old version (image $imgOld, port $PortSource)."
    $dbSrc = Db-Up $pSrc
    $idSrc = Start-App $pSrc $imgOld $PortSource $cSrc
    $cfg = Wait-App $PortSource $idSrc
    Check 'source app runs old version in DEMO' ($cfg.aiMode -eq 'DEMO') "aiMode=$($cfg.aiMode)" $true
    $pgVersion = Psql1 $pSrc 'select version()'
    $fwSrc = @(Psql $pSrc 'select version||'':''||success||'':''||checksum from flyway_schema_history order by installed_rank')
    Note "PostgreSQL: $pgVersion"
    Note "Flyway (source): $($fwSrc -join ' ')"
    Check 'source Flyway last version equals the old revision last migration' ((Psql1 $pSrc 'select max(version::int) from flyway_schema_history where success') -eq $oldLast) "last=$($oldMig[-1])" $true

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
    Check 'control application is analysed and closed' ($an.Json.report.verdict -eq 'RECOMMEND_FOR_REVIEW' -and $close.Json.action -eq 'CLOSE') "verdict=$($an.Json.report.verdict) application=$appId analysis=$opId actions=$($take.Json.actionId),$($close.Json.actionId)" $true
    $ids = [ordered]@{ applicationId = $appId; attemptId = $attId; confirmationId = $confId; analysisOperationId = $opId; takeActionId = $take.Json.actionId; closeActionId = $close.Json.actionId }
    ($ids | ConvertTo-Json) | Set-Content -LiteralPath (Join-Path $OutDir 'control-ids.json') -Encoding utf8

    $endpoints = [ordered]@{
        'application'          = "/api/applications/$appId"
        'version-1'            = "/api/applications/$appId/versions/1"
        'attempts'             = "/api/applications/$appId/fact-attempts"
        'attempt'              = "/api/applications/$appId/fact-attempts/$attId"
        'confirmations'        = "/api/applications/$appId/fact-attempts/$attId/confirmations"
        'confirmation'         = "/api/applications/$appId/fact-attempts/$attId/confirmations/$confId"
        'analyses'             = "/api/applications/$appId/analyses"
        'analysis'             = "/api/applications/$appId/analyses/$opId"
        'manager-reviews'      = '/api/manager/reviews?scope=all'
        'manager-review'       = "/api/manager/applications/$appId/reviews/$opId"
        'manager-action-take'  = "/api/manager/applications/$appId/reviews/$opId/actions/$($take.Json.actionId)"
        'manager-action-close' = "/api/manager/applications/$appId/reviews/$opId/actions/$($close.Json.actionId)"
    }
    function Capture-Api([int]$port, [string]$label) {
        $dir = Join-Path $OutDir "api-$label"; New-Item -ItemType Directory -Path $dir | Out-Null
        foreach ($k in $endpoints.Keys) {
            $r = Api $port GET $endpoints[$k]
            if ($r.StatusCode -ne 200) { throw "GET $($endpoints[$k]) on $label returned HTTP $($r.StatusCode)." }
            [IO.File]::WriteAllText((Join-Path $dir "$k.json"), $r.Content, [Text.UTF8Encoding]::new($false))
        }
        return $dir
    }
    # Byte-for-byte: SHA-256 of every captured file, compared as ordinal strings.
    function Compare-Api([string]$baseDir, [string]$otherDir, [string]$name, [bool]$fatal = $false) {
        $diff = @()
        foreach ($k in $endpoints.Keys) {
            $a = (Get-FileHash -LiteralPath (Join-Path $baseDir "$k.json") -Algorithm SHA256).Hash
            $b = (Get-FileHash -LiteralPath (Join-Path $otherDir "$k.json") -Algorithm SHA256).Hash
            if (-not [string]::Equals($a, $b, [StringComparison]::Ordinal)) { $diff += $k }
        }
        Check $name ($diff.Count -eq 0) "files compared byte-for-byte (SHA-256)=$($endpoints.Count) differing=[$($diff -join ',')]" $fatal
    }
    $baseline = Capture-Api $PortSource 'baseline-source'

    # Fingerprint: per table row count + md5 over the text of every row, using the SOURCE column list so an additive column is visible separately.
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
    function Compare-Fp($a, $b, [string]$name, [bool]$fatal = $false) {
        $d = @($a.Keys | Where-Object { -not [string]::Equals($a[$_], $b[$_], [StringComparison]::Ordinal) })
        $rows = ($a.Values | ForEach-Object { [int]($_ -split ':')[0] } | Measure-Object -Sum).Sum
        Check $name ($d.Count -eq 0) "tables=$($a.Count) rows(total)=$rows differing=[$($d -join ',')]" $fatal
    }
    $fpSource = Fingerprint $pSrc
    ($fpSource | ConvertTo-Json) | Set-Content (Join-Path $OutDir 'fingerprint-source.json') -Encoding utf8
    $rowTotal = ($fpSource.Values | ForEach-Object { [int]($_ -split ':')[0] } | Measure-Object -Sum).Sum
    Check 'source holds control data' ($rowTotal -gt 0 -and [int]($fpSource['application_drafts'] -split ':')[0] -ge 1 -and [int]($fpSource['manager_actions'] -split ':')[0] -ge 2) "tables=$($fpSource.Count) rows=$rowTotal" $true

    # ---- backup: the application must be verifiably stopped first --------------------------------------------------------
    Note 'Stopping the source application, verifying it is stopped, then taking the pre-upgrade backup (pg_dump custom format).'
    Stop-Container $idSrc $cSrc
    $conns = [int](Psql1 $pSrc "select count(*) from pg_stat_activity where datname='$DbName' and pid<>pg_backend_pid() and usename='$DbUser'")
    Check 'no other database session is open before the backup' ($conns -eq 0) "sessions=$conns" $true
    Native 'pg_dump' { docker exec $dbSrc pg_dump -U $DbUser -d $DbName -Fc -f /tmp/pre-upgrade.dump } | Out-Null
    $backup = Join-Path $OutDir 'pre-upgrade.dump'
    Native 'docker cp dump out' { docker cp "${dbSrc}:/tmp/pre-upgrade.dump" $backup } | Out-Null
    $backupHash = (Get-FileHash -LiteralPath $backup -Algorithm SHA256).Hash
    Note "Backup $backup size=$((Get-Item $backup).Length) sha256=$backupHash"
    Check 'backup file exists and is non-empty' ((Get-Item $backup).Length -gt 1000) "sha256=$backupHash" $true
    $listing = Native 'pg_restore --list' { docker exec $dbSrc pg_restore --list /tmp/pre-upgrade.dump }
    Set-Content -LiteralPath (Join-Path $OutDir 'backup-toc.txt') -Value $listing -Encoding utf8

    function Restore-Into([string]$project) {
        $id = Db-Up $project
        $rows = [int](Psql1 $project "select count(*) from information_schema.tables where table_schema='public'")
        Check "target database of $project is empty before restore" ($rows -eq 0) "public tables=$rows" $true
        Native 'docker cp dump in' { docker cp $backup "${id}:/tmp/pre-upgrade.dump" } | Out-Null
        Native 'pg_restore' { docker exec $id pg_restore -U $DbUser -d $DbName --no-owner --exit-on-error /tmp/pre-upgrade.dump } | Out-Null
    }

    # ---- restore to a distinct empty volume; every check below is fatal: nothing is upgraded if the restore differs ----------
    Note "Restoring into the distinct, newly created volume of $pRst."
    Restore-Into $pRst
    $fwRst = @(Psql $pRst 'select version||'':''||success||'':''||checksum from flyway_schema_history order by installed_rank')
    Check 'restored Flyway history equals the source history (versions, success, checksums)' (($fwRst -join ' ') -ceq ($fwSrc -join ' ')) "entries=$($fwRst.Count)" $true
    Compare-Fp $fpSource (Fingerprint $pRst) 'restored database equals the source (row counts and row hashes, every table)' $true
    Check 'control application exists in the restored database' (@(Psql $pRst "select id from application_drafts where id='$appId'").Count -eq 1) "id=$appId" $true

    Note "Starting the OLD application (image $imgOld) on the restored database, port $PortRestore, to compare before upgrading."
    $idRstOld = Start-App $pRst $imgOld $PortRestore $cRstOld
    $null = Wait-App $PortRestore $idRstOld
    $restoredDir = Capture-Api $PortRestore 'restored-before-upgrade'
    Compare-Api $baseline $restoredDir 'restored database with the old application: API equals the baseline before any upgrade' $true
    Stop-Container $idRstOld $cRstOld
    Compare-Fp $fpSource (Fingerprint $pRst) 'restored database unchanged after the old application ran' $true

    # ---- upgrade: current application against the restored database ---------------------------------------------------------
    Note "Starting the NEW application (image $imgNew) against the restored database; Flyway must apply the pending migrations."
    $idRst = Start-App $pRst $imgNew $PortRestore $cRst
    $null = Wait-App $PortRestore $idRst
    $fwUp = @(Psql $pRst 'select version||'':''||success||'':''||checksum from flyway_schema_history order by installed_rank')
    $preserved = (($fwUp[0..($fwSrc.Count - 1)]) -join ' ') -ceq ($fwSrc -join ' ')
    $appliedRows = @($fwUp | Select-Object -Skip $fwSrc.Count)
    $appliedVersions = @($appliedRows | ForEach-Object { ($_ -split ':')[0] })
    $appliedOk = @($appliedRows | Where-Object { ($_ -split ':')[1] -ne 'true' }).Count -eq 0
    Check 'old Flyway history preserved (versions, success, checksums)' $preserved "oldEntries=$($fwSrc.Count)"
    Check 'Flyway applied exactly the pending migration versions, all successful' (($appliedVersions -join ',') -ceq ($pendingVersions -join ',') -and $appliedOk) "applied=[$($appliedVersions -join ',')] pending=[$($pendingVersions -join ',')]"
    Set-Content -LiteralPath (Join-Path $OutDir 'flyway-after-upgrade.txt') -Value $fwUp -Encoding utf8
    $upgradeLog = (docker logs $idRst 2>&1 | Select-String -Pattern 'Migrating schema|Successfully applied|Current version' | ForEach-Object { $_.Line })
    Set-Content -LiteralPath (Join-Path $OutDir 'upgrade-flyway-log.txt') -Value $upgradeLog -Encoding utf8
    Check 'application log shows the Flyway migration' (@($upgradeLog | Where-Object { $_ -match 'Migrating schema' }).Count -ge 1) "lines=$(@($upgradeLog).Count)"
    $afterDir = Capture-Api $PortRestore 'after-upgrade'
    Compare-Api $baseline $afterDir 'after upgrade: control application, history, analysis and manager action equal the pre-upgrade baseline (API, byte-for-byte)'
    Compare-Fp $fpSource (Fingerprint $pRst) 'after upgrade: every pre-existing column of every table equals the pre-upgrade baseline (SQL)'
    $newCols = @(Psql $pRst "select c.table_name||'.'||c.column_name from information_schema.columns c join information_schema.tables t on t.table_schema=c.table_schema and t.table_name=c.table_name where c.table_schema='public' and t.table_type='BASE TABLE' and c.table_name<>'flyway_schema_history' order by 1" |
            Where-Object { $_ -notin @($columnList.Keys | ForEach-Object { $t = $_; ($columnList[$t] -split ',') | ForEach-Object { "$t." + ($_ -replace '"', '') } }) })
    Note "Columns added by the migration: $($newCols -join ', ')"
    Set-Content -LiteralPath (Join-Path $OutDir 'columns-added.txt') -Value $newCols -Encoding utf8
    $topics = @(Psql $pRst "select topic||':'||count(*) from fact_questions group by topic order by 1")
    Note "fact_questions.topic distribution after upgrade: $($topics -join ', ')"
    Stop-Container $idRst $cRst

    # ---- previous version against the UPGRADED database (informational) -------------------------------------------------------
    Note 'Informational: the OLD application against the upgraded database.'
    $idRstOld2 = Start-App $pRst $imgOld $PortRestore $cRstOld2
    $oldOnNew = Wait-App $PortRestore $idRstOld2 $true
    $oldOnNewLog = (docker logs $idRstOld2 2>&1 | Select-String -Pattern 'Validate failed|Detected applied migration|not resolved locally|APPLICATION FAILED|Started BusinessLoanAssistantApplication' | Select-Object -First 6 | ForEach-Object { $_.Line })
    Set-Content -LiteralPath (Join-Path $OutDir 'old-app-on-upgraded-db.txt') -Value (@("started=$($null -ne $oldOnNew)") + @($oldOnNewLog)) -Encoding utf8
    Note "Old application on the upgraded database started=$($null -ne $oldOnNew); lines: $($oldOnNewLog -join ' || ')"
    if ($null -ne $oldOnNew) { Stop-Container $idRstOld2 $cRstOld2 }

    # ---- return to the previous version on a database restored from the PRE-UPGRADE backup ------------------------------------
    Note "Rollback rehearsal: restoring the pre-upgrade backup into the distinct, newly created volume of $pRbk and starting the OLD application."
    Restore-Into $pRbk
    Compare-Fp $fpSource (Fingerprint $pRbk) 'rollback database equals the source before any application start' $true
    $idRbk = Start-App $pRbk $imgOld $PortRollback $cRbk
    $cfg3 = Wait-App $PortRollback $idRbk
    Check 'old application starts on the restored pre-upgrade database' ($cfg3.aiMode -eq 'DEMO') "aiMode=$($cfg3.aiMode)"
    Check 'rollback database stays at the old Flyway state' ((@(Psql $pRbk 'select version||'':''||success||'':''||checksum from flyway_schema_history order by installed_rank') -join ' ') -ceq ($fwSrc -join ' ')) 'history equals the source history'
    $rbDir = Capture-Api $PortRollback 'rollback'
    Compare-Api $baseline $rbDir 'rollback: old application returns the pre-upgrade baseline (API, byte-for-byte)'
    Compare-Fp $fpSource (Fingerprint $pRbk) 'rollback: database unchanged after the old application ran'
    Stop-Container $idRbk $cRbk
}
catch {
    Note "RUN ABORTED: $($_.Exception.Message)"
    throw
}
finally {
    # Best effort, limited to the IDs this run registered; never remove anything here. Every outcome is observed and reported as it is.
    foreach ($c in @($created)) {
        $state = (docker inspect -f '{{.State.Status}}' $c.id 2>&1)
        if ($LASTEXITCODE -ne 0) { Note "cannot inspect $($c.name) ($($c.id)): $state"; continue }
        if ($state -ne 'running') { continue }
        $stopOut = docker stop $c.id 2>&1
        $stopExit = $LASTEXITCODE
        $after = (docker inspect -f '{{.State.Status}}' $c.id 2>&1)
        if ($stopExit -eq 0 -and $after -eq 'exited') { Note "stopped leftover $($c.name) ($($c.id)); state now $after" }
        else { Note "FAILED to stop $($c.name) ($($c.id)): exit $stopExit, state $after, $($stopOut | Out-String)" }
    }
    $obs = @(docker ps -a --format '{{.Names}} {{.State}}' --filter 'name=bla-task041' 2>&1)
    Set-Content -LiteralPath (Join-Path $OutDir 'final-state.txt') -Value $obs -Encoding utf8
    Note "Observed rehearsal container states: $($obs -join '; ')"
}

# ---- final state: which containers remain, and the protected environments are unchanged ------------------------------------------
$running = @(Native 'running rehearsal containers' { docker ps --format '{{.Names}}' --filter 'name=bla-task041' } | Where-Object { $_ })
$stoppedNames = @(Native 'stopped rehearsal containers' { docker ps -a --format '{{.Names}} {{.Status}}' --filter 'name=bla-task041' --filter 'status=exited' } | Where-Object { $_ })
Check 'no rehearsal container is left running' ($running.Count -eq 0) "running=[$($running -join ',')]"
Note "Exited rehearsal containers (kept for inspection): $($stoppedNames -join '; ')"
$inventoryAfter = Protected-Inventory
Set-Content -LiteralPath (Join-Path $OutDir 'protected-inventory-after.txt') -Value $inventoryAfter -Encoding utf8
Check 'protected environments (DEMO bla-task023, pilot, default project) unchanged' ($inventoryBefore -ceq $inventoryAfter) "entries=$(@($inventoryAfter -split "`n").Count)"
$summary = [ordered]@{
    oldRevision = $old; newRevision = $new; pendingMigrations = $pending; postgres = $pgVersion
    flywaySource = $fwSrc; flywayAfterUpgrade = $fwUp; backupFile = $backup; backupSha256 = $backupHash
    projects = $Projects; volumes = @($Projects | ForEach-Object { "${_}_postgres-data" })
    images = @($imgOld, $imgNew); ports = @($PortSource, $PortRestore, $PortRollback)
    control = $ids; columnsAdded = $newCols; topicDistribution = $topics
    oldAppOnUpgradedDb = [ordered]@{ started = ($null -ne $oldOnNew); lines = $oldOnNewLog }
    containersRunningAtEnd = $running; containersExitedAtEnd = $stoppedNames
    checks = $checks; failed = @($checks | Where-Object { $_.result -ne 'PASS' }).Count
}
($summary | ConvertTo-Json -Depth 8) | Set-Content -LiteralPath (Join-Path $OutDir 'rehearsal-result.json') -Encoding utf8
Note "Rehearsal finished: $($checks.Count) checks, $($summary.failed) failed. Running rehearsal containers at the end (observed): $(if ($running.Count) { $running -join ', ' } else { 'none' }). Containers are not removed and volumes are kept; the only removal path is -Cleanup (docs/database-recovery.md, section 5)."
if ($summary.failed) { exit 1 }
