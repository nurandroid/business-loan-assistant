# Run from the repository root. Uses a fresh project/volume and an available loopback port.
$ErrorActionPreference = 'Stop'
$project = 'bla-task006-' + [guid]::NewGuid().ToString('N').Substring(0, 8)
$listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
$listener.Start()
$port = $listener.LocalEndpoint.Port
$listener.Stop()
$oldPort = $env:APP_PORT
$env:APP_PORT = [string]$port
$base = "http://localhost:$port"
$started = $false

function Assert-Equal($actual, $expected, $label) {
    if ($actual -cne $expected) { throw "$label differs" }
}
function Wait-Healthy {
    $deadline = [DateTime]::UtcNow.AddSeconds(120)
    do {
        try {
            $health = Invoke-RestMethod "$base/actuator/health" -TimeoutSec 3
            if ($health.status -eq 'UP') { return }
        } catch {}
        Start-Sleep -Milliseconds 500
    } while ([DateTime]::UtcNow -lt $deadline)
    throw 'Readiness timed out'
}
function Write-Draft($method, $path, $body, $key) {
    Invoke-WebRequest "$base$path" -Method $method -ContentType application/json -Headers @{ 'Idempotency-Key' = $key } -Body $body -TimeoutSec 20
}
try {
    $started = $true
    docker compose -p $project up --build -d
    if ($LASTEXITCODE -ne 0) { throw 'Compose up failed' }
    Wait-Healthy
    $postKey = [guid]::NewGuid().ToString()
    $putKey = [guid]::NewGuid().ToString()
    $noopKey = [guid]::NewGuid().ToString()
    $original = '{"businessName":"Restart bakery","industry":"Food","businessAgeMonths":0,"requestedAmount":300000.01,"termMonths":6,"loanPurpose":"Equipment","businessDescription":"Exact original text."}'
    $first = Write-Draft Post '/api/applications' $original $postKey
    Assert-Equal $first.StatusCode 201 'POST status'
    $path = [string]$first.Headers.Location
    $noopBody = $original.Replace('{', '{"expectedDataVersion":1,')
    $noop = Write-Draft Put $path $noopBody $noopKey
    Assert-Equal $noop.StatusCode 200 'No-op status'
    Assert-Equal $noop.Content $first.Content 'No-op result'
    $editBody = $noopBody.Replace('Equipment', 'Additional equipment')
    $second = Write-Draft Put $path $editBody $putKey
    Assert-Equal $second.StatusCode 200 'PUT status'
    Assert-Equal ($second.Content | ConvertFrom-Json).dataVersion 2 'Version after edit'
    $thirdBody = $editBody.Replace('"expectedDataVersion":1', '"expectedDataVersion":2').Replace('Additional equipment', 'Third purpose')
    $third = Write-Draft Put $path $thirdBody ([guid]::NewGuid().ToString())
    Assert-Equal $third.StatusCode 200 'Second PUT status'
    Assert-Equal ($third.Content | ConvertFrom-Json).dataVersion 3 'Version after second edit'
    Assert-Equal (Invoke-WebRequest "$base$path").Content $third.Content 'Current version'
    Assert-Equal (Invoke-WebRequest "$base$path/versions/1").Content $first.Content 'Version 1'
    Assert-Equal (Invoke-WebRequest "$base$path/versions/2").Content $second.Content 'Version 2'

    docker compose -p $project restart
    if ($LASTEXITCODE -ne 0) { throw 'Compose restart failed' }
    Wait-Healthy
    $postReplay = Write-Draft Post '/api/applications' $original $postKey
    $putReplay = Write-Draft Put $path $editBody $putKey
    $noopReplay = Write-Draft Put $path $noopBody $noopKey
    Assert-Equal $postReplay.StatusCode 201 'Replay POST status'
    Assert-Equal $postReplay.Content $first.Content 'Original POST replay'
    Assert-Equal ([string]$postReplay.Headers.Location) $path 'POST Location'
    Assert-Equal $putReplay.StatusCode 200 'Replay PUT status'
    Assert-Equal $putReplay.Content $second.Content 'Original PUT replay'
    Assert-Equal $noopReplay.StatusCode 200 'Replay no-op status'
    Assert-Equal $noopReplay.Content $first.Content 'Original no-op replay'
    Assert-Equal (Invoke-WebRequest "$base$path").Content $third.Content 'Current after restart'
    $report = [ordered]@{
        project = $project; port = $port; volume = "${project}_postgres-data"
        applicationPath = $path; postKey = $postKey; putKey = $putKey; noopKey = $noopKey
        postBody = $original; putBody = $editBody; noopBody = $noopBody
        originalResult = $first.Content; editResult = $second.Content; currentResult = $third.Content
        postReplayEqual = $true; putReplayEqual = $true; noopReplayEqual = $true
        volumeRetained = $true
    }
    $report | ConvertTo-Json -Depth 8 | Set-Content target/task006-compose-report.json
    $report | ConvertTo-Json -Depth 8
} finally {
    if ($started) {
        docker compose -p $project down
        if ($LASTEXITCODE -ne 0) { Write-Warning "Cleanup failed for $project; volume must be retained" }
    }
    if ($null -eq $oldPort) { Remove-Item Env:APP_PORT -ErrorAction SilentlyContinue }
    else { $env:APP_PORT = $oldPort }
}
