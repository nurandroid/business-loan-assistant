# Isolated DEMO restart check. Run from the repository root.
$ErrorActionPreference = 'Stop'
$project = 'bla-task009-' + [guid]::NewGuid().ToString('N').Substring(0, 8)
$listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
$listener.Start(); $port = $listener.LocalEndpoint.Port; $listener.Stop()
$oldPort = $env:APP_PORT; $oldMode = $env:LOAN_AI_MODE
$env:APP_PORT = [string]$port; $env:LOAN_AI_MODE = 'DEMO'
$base = "http://localhost:$port"
$started = $false
function Wait-Healthy {
    $deadline = [DateTime]::UtcNow.AddSeconds(120)
    do {
        try { if ((Invoke-RestMethod "$base/actuator/health" -TimeoutSec 3).status -eq 'UP') { return } } catch {}
        Start-Sleep -Milliseconds 500
    } while ([DateTime]::UtcNow -lt $deadline)
    throw 'Readiness timed out'
}
function Assert-Equal($actual, $expected, $label) {
    if ($actual -cne $expected) { throw "$label differs" }
}
try {
    $started = $true
    docker compose -p $project up --build -d
    if ($LASTEXITCODE -ne 0) { throw 'Compose up failed' }
    Wait-Healthy
    $createKey = [guid]::NewGuid().ToString()
    $key = [guid]::NewGuid().ToString()
    $draft = '{"businessName":"Restart bakery","industry":"Food","businessAgeMonths":3,"requestedAmount":300000,"termMonths":6,"loanPurpose":"Equipment","businessDescription":"Выручка пока не указана."}'
    $created = Invoke-WebRequest "$base/api/applications" -Method Post -ContentType application/json -Headers @{'Idempotency-Key'=$createKey} -Body $draft
    Assert-Equal $created.StatusCode 201 'Create status'
    $applicationPath = [string]$created.Headers.Location
    $operation = Invoke-WebRequest "$base$applicationPath/ai-extractions" -Method Post -ContentType application/json -Headers @{'Idempotency-Key'=$key} -Body '{"dataVersion":1}'
    Assert-Equal $operation.StatusCode 201 'Extraction status'
    Assert-Equal ($operation.Content | ConvertFrom-Json).status 'SUCCEEDED' 'Extraction outcome'
    $operationPath = [string]$operation.Headers.Location
    Assert-Equal (Invoke-WebRequest "$base$operationPath").Content $operation.Content 'Operation GET'
    $budget = docker compose -p $project exec -T db psql -U loan_assistant -d business_loan_assistant -Atc 'SELECT limit_usd FROM ai_budget WHERE id=1'
    if ($LASTEXITCODE -ne 0) { throw 'Budget query failed' }
    Assert-Equal $budget.Trim() '5.000000' 'Initial budget'
    docker compose -p $project restart
    if ($LASTEXITCODE -ne 0) { throw 'Compose restart failed' }
    Wait-Healthy
    Assert-Equal (Invoke-WebRequest "$base$operationPath").Content $operation.Content 'Persisted operation'
    $replay = Invoke-WebRequest "$base$applicationPath/ai-extractions" -Method Post -ContentType application/json -Headers @{'Idempotency-Key'=$key} -Body '{"dataVersion":1}'
    Assert-Equal $replay.StatusCode 201 'Replay status'
    Assert-Equal $replay.Content $operation.Content 'Replay result'
    $after = docker compose -p $project exec -T db psql -U loan_assistant -d business_loan_assistant -Atc 'SELECT limit_usd FROM ai_budget WHERE id=1'
    if ($LASTEXITCODE -ne 0) { throw 'Budget query failed after restart' }
    Assert-Equal $after.Trim() $budget.Trim() 'Persisted budget'
    $report = [ordered]@{ project=$project; volume="${project}_postgres-data"; port=$port;
        applicationPath=$applicationPath; operationPath=$operationPath; operation=$operation.Content;
        persisted=$true; replayed=$true; budgetBefore=$budget.Trim(); budgetAfter=$after.Trim() }
    $report | ConvertTo-Json -Depth 5 | Set-Content target/task009-compose-report.json
    $report | ConvertTo-Json -Depth 5
} finally {
    if ($started) { docker compose -p $project down }
    if ($null -eq $oldPort) { Remove-Item Env:APP_PORT -ErrorAction SilentlyContinue } else { $env:APP_PORT=$oldPort }
    if ($null -eq $oldMode) { Remove-Item Env:LOAN_AI_MODE -ErrorAction SilentlyContinue } else { $env:LOAN_AI_MODE=$oldMode }
}
