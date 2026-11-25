[CmdletBinding()]
param(
    # Parent of the per-invocation directory. Must not be under target/: `clean verify` deletes it.
    [string]$OutputRoot = (Join-Path ([IO.Path]::GetTempPath()) 'bla-verify-all')
)

# One local command for both mandatory gates, run sequentially:
#   1. tools/verify.ps1            (clean verify, OpenAPI, secret-filter, packaging)
#   2. mvnw.cmd -B -Pui-e2e verify (only when stage 1 exited 0)
# Each executed stage gets its own log and actual exit code; a stage that did not run is recorded as NOT_RUN.
# Exit code: 0 when both stages pass, otherwise the failing stage's nonzero exit code (1 when it has none).

$ErrorActionPreference = 'Stop'
$stages = [System.Collections.Generic.List[object]]::new()
$runDir = $null
$summaryPath = $null

function Write-Summary([string]$Overall) {
    if (-not $runDir) { return }
    $summary = [ordered]@{
        overall = $Overall; head = $head; workingTree = $tree; runDirectory = $runDir
        stages = @($stages)
    }
    $summary | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $summaryPath -Encoding utf8
    Write-Host "Verification summary: $Overall"
    foreach ($s in $stages) {
        Write-Host ("  {0,-8} {1,-8} exit={2,-4} log={3}" -f $s.name, $s.status, $(if ($null -eq $s.exitCode) { '-' } else { $s.exitCode }), $(if ($s.log) { $s.log } else { '-' }))
    }
    Write-Host "  summary: $summaryPath"
}

function Invoke-Stage([string]$Name, [string]$Executable, [string[]]$Arguments) {
    $log = Join-Path $runDir "$Name.log"
    $started = [DateTime]::UtcNow
    Write-Host "== Stage '$Name': $Executable $($Arguments -join ' ')"
    # A failing stage is data, not an exception: ignore the caller's preferences (function-scoped overrides)
    # so the actual exit code is always recorded, even with $PSNativeCommandUseErrorActionPreference = $true.
    $ErrorActionPreference = 'Continue'
    $PSNativeCommandUseErrorActionPreference = $false
    # Tee-Object creates no file for a stage that prints nothing; every executed stage must have its log.
    # Fail before the stage starts (terminating, caught by the main catch) if the log cannot be created.
    New-Item -ItemType File -Path $log -Force -ErrorAction Stop | Out-Null
    & $Executable @Arguments 2>&1 | Tee-Object -FilePath $log | Out-Host
    $code = $LASTEXITCODE
    $stages.Add([ordered]@{
        name = $Name; status = $(if ($code -eq 0) { 'PASSED' } else { 'FAILED' }); exitCode = $code
        log = $log; startedUtc = $started.ToString('o'); finishedUtc = [DateTime]::UtcNow.ToString('o')
    })
    return $code
}

$head = $null; $tree = $null
try {
    if ($PSVersionTable.PSVersion -lt [Version]'7.4') { throw 'PowerShell 7.4 or newer is required.' }
    $git = (Get-Command git.exe -CommandType Application -ErrorAction Stop | Select-Object -First 1).Source
    $repoRoot = [IO.Path]::GetFullPath(((& $git -C $PSScriptRoot rev-parse --show-toplevel) | Out-String).Trim())
    $head = ((& $git -C $repoRoot rev-parse HEAD) | Out-String).Trim()
    $tree = if (((& $git -C $repoRoot status --short) | Out-String).Trim()) { 'DIRTY' } else { 'CLEAN' }

    $outputFull = [IO.Path]::GetFullPath($OutputRoot)
    $targetDir = [IO.Path]::GetFullPath((Join-Path $repoRoot 'target'))
    if ($outputFull.TrimEnd('\', '/') -eq $targetDir.TrimEnd('\', '/') -or $outputFull.StartsWith($targetDir + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
        throw "OutputRoot must not be inside '$targetDir': clean verify deletes it."
    }
    $runDir = Join-Path $outputFull ('{0:yyyyMMdd-HHmmss}-{1}' -f (Get-Date), [guid]::NewGuid().ToString('N').Substring(0, 8))
    New-Item -ItemType Directory -Path $runDir -ErrorAction Stop | Out-Null
    $summaryPath = Join-Path $runDir 'summary.json'
    Write-Host "Verification HEAD: $head (working tree: $tree)"
    Write-Host "Output directory: $runDir"

    $powershell = (Get-Process -Id $PID).Path
    $code = Invoke-Stage 'verify' $powershell @('-NoProfile', '-File', (Join-Path $repoRoot 'tools/verify.ps1'))
    if ($code -ne 0) {
        $stages.Add([ordered]@{ name = 'ui-e2e'; status = 'NOT_RUN'; exitCode = $null; log = $null; reason = 'verify failed' })
        Write-Summary 'FAILED'
        exit $code
    }

    Push-Location $repoRoot
    try { $code = Invoke-Stage 'ui-e2e' (Join-Path $repoRoot 'mvnw.cmd') @('-B', '-Pui-e2e', 'verify') }
    finally { Pop-Location }
    if ($code -ne 0) { Write-Summary 'FAILED'; exit $code }

    Write-Summary 'PASSED'
    exit 0
} catch {
    # Non-terminating diagnostics: Write-Error would terminate under 'Stop' before the summary is written.
    [Console]::Error.WriteLine("verify-all error: $($_.Exception.Message)")
    try {
        if ($runDir) {
            foreach ($name in 'verify', 'ui-e2e') {
                if (-not ($stages | Where-Object name -eq $name)) {
                    $stages.Add([ordered]@{ name = $name; status = 'NOT_RUN'; exitCode = $null; log = $null; reason = 'script error' })
                }
            }
        }
        Write-Summary 'ERROR'
    } catch { [Console]::Error.WriteLine("verify-all could not write the summary: $($_.Exception.Message)") }
    exit 1
}
