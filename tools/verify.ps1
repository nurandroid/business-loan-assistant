[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'

function Stop-Verification([string]$Message) {
    throw $Message
}

function Get-PathAccessState([string]$Path) {
    try {
        $item = Get-Item -LiteralPath $Path -ErrorAction Stop
        if (-not $item.PSIsContainer) { return 'not a directory' }
        return 'available'
    } catch {
        if ($_.Exception -is [System.UnauthorizedAccessException] -or $_.Exception -is [System.Security.SecurityException]) { return 'access denied' }
        if ($_.CategoryInfo.Category -eq [System.Management.Automation.ErrorCategory]::ObjectNotFound) { return 'missing' }
        return "unavailable: $($_.Exception.Message)"
    }
}

try {
    if ($PSVersionTable.PSVersion -lt [Version]'7.4') { Stop-Verification 'PowerShell 7.4 or newer is required.' }
    $gitCommand = Get-Command git.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $gitCommand) { Stop-Verification 'Git was not found on PATH. Install/configure Git, then retry.' }
    $gitVersion = (& $gitCommand.Source --version 2>&1 | Out-String).Trim()
    if ($LASTEXITCODE -ne 0) { Stop-Verification "Git could not run: $gitVersion" }
    Write-Host "Git: $gitVersion"

    $rootText = (& $gitCommand.Source -C $PSScriptRoot rev-parse --show-toplevel 2>&1 | Out-String).Trim()
    if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($rootText)) {
        Stop-Verification "Could not find a Git worktree for '$PSScriptRoot': $rootText"
    }
    $repoRoot = [IO.Path]::GetFullPath($rootText)
    $headText = (& $gitCommand.Source -C $repoRoot rev-parse HEAD | Out-String).Trim()
    if ($LASTEXITCODE -ne 0) { Stop-Verification 'Could not resolve verification HEAD.' }
    $stateText = (& $gitCommand.Source -C $repoRoot status --short | Out-String).Trim()
    if ($LASTEXITCODE -ne 0) { Stop-Verification 'Could not inspect verification working tree.' }
    Write-Host "Verification HEAD: $headText"
    Write-Host $(if ($stateText) { "Working tree changes:`n$stateText" } else { 'Working tree: clean' })
    $wrapper = Join-Path $repoRoot 'mvnw.cmd'
    $wrapperScript = Join-Path $repoRoot 'mvnw'
    $wrapperJar = Join-Path $repoRoot '.mvn/wrapper/maven-wrapper.jar'
    $wrapperProperties = Join-Path $repoRoot '.mvn/wrapper/maven-wrapper.properties'
    if (-not (Test-Path -LiteralPath $wrapper -PathType Leaf) -or
        -not (Test-Path -LiteralPath $wrapperScript -PathType Leaf) -or
        -not (Test-Path -LiteralPath $wrapperJar -PathType Leaf) -or
        -not (Test-Path -LiteralPath $wrapperProperties -PathType Leaf)) {
        Stop-Verification "Maven Wrapper is incomplete at '$repoRoot' (mvnw scripts, wrapper JAR or properties missing)."
    }

    $javaExe = if (-not [string]::IsNullOrWhiteSpace($env:JAVA_HOME)) {
        Join-Path $env:JAVA_HOME 'bin/java.exe'
    } else {
        $javaCommand = Get-Command java.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($javaCommand) { $javaCommand.Source } else { $null }
    }
    if (-not $javaExe -or -not (Test-Path -LiteralPath $javaExe -PathType Leaf)) {
        Stop-Verification 'Java was not found. Set JAVA_HOME to a JDK 21 root in this PowerShell process and retry.'
    }
    $javaVersionText = (& $javaExe -version 2>&1 | Out-String)
    if ($LASTEXITCODE -ne 0) { Stop-Verification "Java could not run: $javaVersionText" }
    $javaMatch = [regex]::Match($javaVersionText, 'version\s+"(?<version>[^\"]+)"')
    if (-not $javaMatch.Success) { $javaMatch = [regex]::Match($javaVersionText, 'openjdk\s+(?<version>\d+(?:\.\d+)*)') }
    if (-not $javaMatch.Success -or $javaMatch.Groups['version'].Value -notmatch '^(?:21)(?:\.|$)') {
        Stop-Verification "JDK 21 is required. Detected: $($javaVersionText.Trim())"
    }
    Write-Host "Java: $($javaMatch.Groups['version'].Value) ($javaExe)"

    $wrapperConfig = Get-Content -LiteralPath $wrapperProperties -Raw
    $distributionMatch = [regex]::Match($wrapperConfig, 'distributionUrl=.*?/apache-maven-(?<version>[^/-]+)-bin\.zip')
    $mavenVersion = if ($distributionMatch.Success) { $distributionMatch.Groups['version'].Value } else { 'unknown' }
    $userProfile = [Environment]::GetFolderPath('UserProfile')
    $mavenRepository = Join-Path $userProfile '.m2/repository'
    $wrapperCacheRoot = Join-Path $userProfile ".m2/wrapper/dists/apache-maven-$mavenVersion-bin"
    $wrapperCacheState = Get-PathAccessState $wrapperCacheRoot
    $cachedMaven = $null
    if ($wrapperCacheState -eq 'available') {
        try {
            $cachedMaven = Get-ChildItem -LiteralPath $wrapperCacheRoot -Filter mvn.cmd -File -Recurse -ErrorAction Stop | Select-Object -First 1
        } catch [System.UnauthorizedAccessException] {
            $wrapperCacheState = 'access denied'
        } catch {
            $wrapperCacheState = "unavailable: $($_.Exception.Message)"
        }
    }
    if ($cachedMaven) {
        $mavenText = (& $cachedMaven.FullName -version 2>&1 | Out-String)
        if ($LASTEXITCODE -ne 0) { Stop-Verification "Cached Maven could not run: $mavenText" }
        Write-Host "Maven: $((($mavenText -split '\r?\n' | Select-Object -First 1).Trim()))"
    } else {
        Write-Warning "Maven $mavenVersion cache '$wrapperCacheRoot' is $wrapperCacheState; Maven Wrapper may need network access to download it."
    }
    $repositoryState = Get-PathAccessState $mavenRepository
    if ($repositoryState -eq 'available') {
        Write-Host "Maven dependency cache: $mavenRepository"
    } else {
        Write-Warning "Maven dependency cache '$mavenRepository' is $repositoryState; dependency resolution may need network access."
    }

    $dockerCommand = Get-Command docker.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $dockerCommand) { Stop-Verification 'Docker CLI was not found. Install/configure Docker Desktop, then retry.' }
    $dockerText = (& $dockerCommand.Source --version 2>&1 | Out-String).Trim()
    if ($LASTEXITCODE -ne 0) { Stop-Verification "Docker CLI could not run: $dockerText" }
    Write-Host "Docker CLI: $dockerText"
    $engineText = (& $dockerCommand.Source info --format '{{.ServerVersion}}' 2>&1 | Out-String).Trim()
    if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($engineText)) {
        Stop-Verification "Docker CLI is installed, but Docker Engine is unavailable. Start Docker Desktop and verify access to the engine. Details: $engineText"
    }
    Write-Host "Docker Engine: $engineText"

    Write-Host 'Checking review-package secret detection...'
    & (Join-Path $repoRoot 'tools/test-package-review-secrets.ps1')

    $requiredCaptures = @(
        'http-ui-demo-samples.json', 'http-ui-real-samples.json',
        'http-contract-samples.json', 'http-ai-samples.json',
        'http-ai-real-samples.json', 'http-ai-race-samples.json',
        'http-fact-attempt-samples.json', 'http-fact-upgrade-samples.json', 'http-fact-dialogue-samples.json', 'http-fact-confirmation-samples.json', 'http-analysis-samples.json', 'http-manager-review-samples.json', 'http-manager-upgrade-samples.json', 'http-fact-correction-samples.json',
        'precision-regression-samples.json', 'business-facts-contract-samples.json',
        'business-facts-rejected-samples.json', 'fact-dialogue-samples.json',
        'fact-dialogue-overflow.json'
    )
    $startedAt = [DateTime]::UtcNow
    Push-Location $repoRoot
    try {
        Write-Host 'Running Maven Wrapper clean verify...'
        & $wrapper -B clean verify
        if ($LASTEXITCODE -ne 0) { Stop-Verification "Maven Wrapper failed with exit code $LASTEXITCODE." }

        $missing = @()
        $stale = @()
        foreach ($name in $requiredCaptures) {
            $path = Join-Path $repoRoot "target/$name"
            if (-not (Test-Path -LiteralPath $path -PathType Leaf)) { $missing += $name; continue }
            $item = Get-Item -LiteralPath $path
            if ($item.Length -le 0) { $missing += "$name (empty)"; continue }
            if ($item.LastWriteTimeUtc -lt $startedAt.AddSeconds(-2)) { $stale += $name }
        }
        if ($missing.Count -gt 0) { Stop-Verification "Clean verify did not produce required non-empty captures/fixtures: $($missing -join ', ')." }
        if ($stale.Count -gt 0) { Stop-Verification "Captures/fixtures were not refreshed by this clean verify: $($stale -join ', ')." }
        Write-Host "Fresh captures and validator fixtures: $($requiredCaptures.Count) files verified."

        Write-Host 'Building the existing OpenAPI validator image...'
        & $dockerCommand.Source build -t loan-assistant-openapi-validator tools/openapi
        if ($LASTEXITCODE -ne 0) { Stop-Verification "OpenAPI validator image build failed with exit code $LASTEXITCODE." }

        $responseFiles = @(
            'http-ui-demo-samples.json', 'http-ui-real-samples.json',
            'http-contract-samples.json', 'http-ai-samples.json',
            'http-ai-real-samples.json', 'http-ai-race-samples.json',
            'http-fact-attempt-samples.json', 'http-fact-upgrade-samples.json', 'http-fact-dialogue-samples.json', 'http-fact-confirmation-samples.json', 'http-analysis-samples.json', 'http-manager-review-samples.json', 'http-manager-upgrade-samples.json', 'http-fact-correction-samples.json'
        )
        $dockerArgs = @('run', '--rm', '-v', "${repoRoot}:/workspace:ro", 'loan-assistant-openapi-validator', '--self-test')
        foreach ($name in $responseFiles) { $dockerArgs += @('--responses', "target/$name") }
        & $dockerCommand.Source @dockerArgs
        if ($LASTEXITCODE -ne 0) { Stop-Verification "OpenAPI specification/capture validation failed with exit code $LASTEXITCODE." }
        Write-Host 'Local verification completed successfully.'
    } finally {
        Pop-Location
    }
} catch {
    Write-Error $_
    exit 1
}
