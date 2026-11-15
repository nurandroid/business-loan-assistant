[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$tokens = $null; $parseErrors = $null
$ast = [System.Management.Automation.Language.Parser]::ParseFile(
    (Join-Path $PSScriptRoot 'package-review.ps1'), [ref]$tokens, [ref]$parseErrors)
if ($parseErrors.Count -gt 0) { throw 'Review exporter does not parse.' }
$filter = $ast.Find({ param($n)
    $n -is [System.Management.Automation.Language.FunctionDefinitionAst] -and $n.Name -eq 'Test-SecretBytes'
}, $true)
if ($null -eq $filter) { throw 'Could not find the production secret filter.' }
# Load the actual function, without executing the exporter or creating a second exporter.
. ([scriptblock]::Create($filter.Extent.Text))

$script:checks = 0
$script:failures = [Collections.Generic.List[string]]::new()
function Assert-Detection([string]$Label, [string]$InputText, [bool]$Expected) {
    $actual = Test-SecretBytes ([Text.Encoding]::UTF8.GetBytes($InputText))
    if ($actual -ne $Expected) { $script:failures.Add($Label); return }
    $script:checks++
}

foreach ($path in @(
    'src/test/java/com/nurlan/loanassistant/AnalysisProductRestartIntegrationTest.java',
    'src/test/java/com/nurlan/loanassistant/FactAttemptUpgradeIntegrationTest.java',
    'src/test/java/com/nurlan/loanassistant/ManagerReviewUpgradeIntegrationTest.java')) {
    $bytes = [IO.File]::ReadAllBytes((Join-Path $root $path))
    if (Test-SecretBytes $bytes) { throw "Java source incorrectly detected as a stored secret: $path" }
    $script:checks++
}

# All credential material below is generated fictional test data, never a real secret.
$dummy = 'fictional-' + ('x' * 30)
$name = 'pass' + 'word'
$dq = [string][char]34
$sq = [string][char]39
$cli = $dq + '--spring.datasource.' + $name + '=' + $dq
# FIX-2: a long escaped quote inside a getter argument must not change where
# traversal resumes or hide the following top-level credential literal.
$escapedArgument = $dq + ('a' * 25) + '\' + $dq + $dq
$javaPrefix = $cli + "`n + getValue(" + $escapedArgument + ')'
$javaReproduction = $javaPrefix + "`n + " + $dq + $dummy + $dq
Assert-Detection 'FIX-2 exact escaped-argument reproduction' $javaReproduction $true
Assert-Detection 'FIX-2 exact getter without credential' $javaPrefix $false
foreach ($prefixLength in @(18,19,20,21)) {
    foreach ($backslashes in @(1,2,3,4)) {
        $argument = $dq + ('a' * $prefixLength) + ('\' * $backslashes) + $dq
        if ($backslashes % 2 -eq 1) { $argument += 'inside' + $dq }
        $expression = $cli + ' + getValue(' + $argument + ')'
        $label = "FIX-2 prefix=$prefixLength backslashes=$backslashes"
        Assert-Detection ($label + ' with credential') ($expression + ' + ' + $dq + $dummy + $dq) $true
        Assert-Detection ($label + ' without credential') $expression $false
    }
}
$multipleArguments = $cli + ' + getValue(' + $escapedArgument + ', ' + $dq + ('b' * 21) + $dq + ', ' + $dq + 'tail\' + $dq + 'inside' + $dq + ')'
Assert-Detection 'FIX-2 multiple string arguments with credential' ($multipleArguments + ' + ' + $dq + $dummy + $dq) $true
Assert-Detection 'FIX-2 multiple arguments without credential' $multipleArguments $false
Assert-Detection 'ordinary single-quoted credential' ($name + ': ' + $sq + $dummy + $sq) $true
Assert-Detection 'YAML single-quoted scalar ending in backslash' ($name + ': ' + $sq + $dummy + '\' + $sq) $true
Assert-Detection 'PowerShell single-quoted assignment ending in backslash' ('$' + $name + ' = ' + $sq + $dummy + '\' + $sq) $true
Assert-Detection 'PowerShell double-quoted assignment ending in backslash' ('$' + $name + ' = ' + $dq + $dummy + '\' + $dq) $true
foreach ($newline in @("`n", "`r`n")) {
    Assert-Detection 'multiline single-quoted scalar ending in backslash' ($name + ': ' + $sq + 'first-line' + $newline + $dummy + '\' + $sq) $true
    Assert-Detection 'backslash-ending credential next to Java concatenation' ($cli + ' + DB.getPassword();' + $newline + $name + ': ' + $sq + $dummy + '\' + $sq) $true
}
foreach ($getter in @('DB.getPassword()', 'settings.readCredential()', 'getValue()')) {
    $expression = $cli + ' + ' + $getter + ');' + "`n" + 'nextStatement();'
    Assert-Detection 'dynamic expression, arbitrary getter' $expression $false
    Assert-Detection 'neighbor assignment after expression' ($expression + "`n" + $name + '=' + $dq + $dummy + $dq) $true
    Assert-Detection 'neighbor assignment before expression' ($name + '=' + $dq + $dummy + $dq + "`n" + $expression) $true
    Assert-Detection 'same-line neighbor assignment' ($cli + ' + ' + $getter + '); ' + $name + '=' + $dq + $dummy + $dq) $true
    Assert-Detection 'direct literal concatenation' ($cli + ' + ' + $dq + $dummy + $dq + ');') $true
    Assert-Detection 'literal concatenated after getter' ($cli + ' + ' + $getter + ' + ' + $dq + $dummy + $dq + ');') $true
    Assert-Detection 'multiline source concatenation' ($cli + "`r`n + " + $getter + ');') $false
}
Assert-Detection 'getter text inside a real credential literal' ($name + '=' + $dq + 'DB.getPassword()' + $dummy + $dq) $true
foreach ($quote in @($dq, $sq)) {
    Assert-Detection 'plain quoted password' ($name + '=' + $quote + $dummy + $quote) $true
    Assert-Detection 'quoted key and value' ($quote + $name + $quote + ': ' + $quote + $dummy + $quote) $true
    Assert-Detection 'below existing 20-character threshold' ($name + '=' + $quote + ('x' * 19) + $quote) $false
    Assert-Detection 'at existing 20-character threshold' ($name + '=' + $quote + ('x' * 20) + $quote) $true
    foreach ($newline in @("`n", "`r`n")) {
        Assert-Detection 'multiline quoted password' ($name + '=' + $quote + 'first-line-' + $newline + $dummy + $quote) $true
        Assert-Detection 'multiline neighboring secret' ($cli + ' + getValue();' + $newline + $name + '=' + $quote + $dummy + $newline + 'last-line' + $quote) $true
    }
}
Assert-Detection 'Java text block credential' ($name + ' = ' + ($dq * 3) + "`n" + $dummy + "`n" + ($dq * 3)) $true
Assert-Detection 'other quote inside literal' ($name + '=' + $dq + 'first' + $sq + $dummy + $dq) $true
Assert-Detection 'escaped matching quote inside literal' ($name + '=' + $dq + 'first\' + $dq + $dummy + $dq) $true
Assert-Detection 'alternate escaped single-quote boundary retained' ($name + '=' + $sq + 'first\' + $sq + $dummy + $sq) $true
foreach ($key in @('api_key','client-secret','access_token','secret_access_key','aws_secret_access_key','passwd')) {
    Assert-Detection 'other existing credential assignment' ($key + '=' + $dq + $dummy + $dq) $true
}
Assert-Detection 'private key rule retained' ('-----BEGIN ' + 'PRIVATE KEY-----') $true
Assert-Detection 'AWS rule retained' ('AK' + 'IA' + ('A' * 16)) $true
Assert-Detection 'GitHub rule retained' ('gh' + 'p_' + ('x' * 24)) $true
Assert-Detection 'API token rule retained' ('s' + 'k-' + ('x' * 28)) $true
Write-Host "Secret-filter checks: $script:checks passed; $($script:failures.Count) failures. No credential values printed."

# Exercise the real exporter on both Git sides, using only generated dummy data
# in an isolated repository. No production credentials or global Git config.
$scratch = Join-Path ([IO.Path]::GetTempPath()) ('codex-review-secret-tests-' + [Guid]::NewGuid().ToString('N'))
$fixtureRoot = Join-Path $scratch 'repo'
$outputRoot = Join-Path $scratch 'output'
$script:packageChecks = 0
$script:packageFailures = [Collections.Generic.List[string]]::new()
function Assert-Package([string]$Label, [bool]$Condition) {
    if (-not $Condition) { $script:packageFailures.Add($Label); return }
    $script:packageChecks++
}
function Invoke-CheckProcess([string]$Exe, [string[]]$Arguments) {
    $info = [Diagnostics.ProcessStartInfo]::new()
    $info.FileName = $Exe; $info.WorkingDirectory = $fixtureRoot
    $info.UseShellExecute = $false; $info.RedirectStandardOutput = $true; $info.RedirectStandardError = $true
    $info.Environment['PATH'] = (Join-Path $scratch 'bin') + [IO.Path]::PathSeparator + $info.Environment['PATH']
    foreach ($argument in $Arguments) { [void]$info.ArgumentList.Add($argument) }
    $process = [Diagnostics.Process]::new(); $process.StartInfo = $info
    try {
        [void]$process.Start()
        $stdout = $process.StandardOutput.ReadToEndAsync(); $stderr = $process.StandardError.ReadToEndAsync()
        $process.WaitForExit()
        return @{ Code = $process.ExitCode; Text = $stdout.GetAwaiter().GetResult() + $stderr.GetAwaiter().GetResult() }
    } finally { $process.Dispose() }
}
function Invoke-FixtureGit([string[]]$Arguments) {
    $result = Invoke-CheckProcess $gitExe (@('-c','user.name=Review Fixture','-c','user.email=fixture@example.invalid',
        '-c','commit.gpgsign=false','-c',('core.hooksPath=' + (Join-Path $scratch 'hooks'))) + $Arguments)
    if ($result.Code -ne 0) { throw 'Fixture Git command failed; output withheld.' }
    return $result.Text.Trim()
}
function Save-Fixture([string]$Content) {
    [IO.File]::WriteAllText((Join-Path $fixtureRoot 'fixture.txt'), $Content, [Text.UTF8Encoding]::new($false))
    $null = Invoke-FixtureGit @('add','--','.')
    $null = Invoke-FixtureGit @('commit','-q','-m','Synthetic fixture')
    return Invoke-FixtureGit @('rev-parse','HEAD')
}
function Export-Fixture([string]$Base, [string]$Head, [string]$Label, [bool]$RequireContext) {
    $destination = Join-Path $outputRoot ($Label + '.txt')
    $arguments = @('-NoLogo','-NoProfile','-NonInteractive','-File',(Join-Path $fixtureRoot 'tools/package-review.ps1'),
        '-Format','Text','-BaseSha',$Base,'-HeadSha',$Head,'-OutputPath',$destination,
        '-VerificationReportPath',(Join-Path $scratch 'verification.md'))
    if ($RequireContext) { $arguments += @('-ContextPath','fixture.txt') }
    $result = Invoke-CheckProcess $pwshExe $arguments
    return @{ Code = $result.Code; Path = $destination }
}
try {
    [void][IO.Directory]::CreateDirectory((Join-Path $fixtureRoot 'tools'))
    [void][IO.Directory]::CreateDirectory($outputRoot)
    [void][IO.Directory]::CreateDirectory((Join-Path $scratch 'hooks'))
    $gitExe = (Get-Command git -CommandType Application | Select-Object -First 1).Source
    $pwshExe = (Get-Command pwsh -CommandType Application | Select-Object -First 1).Source
    # The existing exporter resolves git.exe. On Linux CI, expose the same native
    # Git under that name only inside fixture child processes; no host PATH change.
    [void][IO.Directory]::CreateDirectory((Join-Path $scratch 'bin'))
    if (-not $IsWindows) { [void][IO.File]::CreateSymbolicLink((Join-Path $scratch 'bin/git.exe'), $gitExe) }
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'package-review.ps1') -Destination (Join-Path $fixtureRoot 'tools/package-review.ps1')
    [IO.File]::WriteAllText((Join-Path $scratch 'verification.md'), 'Synthetic local packaging regression.')
    $null = Invoke-FixtureGit @('init','-q')
    $null = Save-Fixture 'Clean initial fixture.'
    $secretOld = Save-Fixture ($name + ': ' + $sq + $dummy + '\' + $sq)
    $clean = Save-Fixture 'Credential removed from this head.'
    $secretNew = Save-Fixture ('$' + $name + ' = ' + $sq + $dummy + '\' + $sq)
    $neighbor = Save-Fixture ($cli + ' + DB.getPassword();' + "`n" + $name + ': ' + $sq + $dummy + '\' + $sq)
    $javaOnly = Save-Fixture ($cli + ' + DB.getPassword();' + "`n" + 'nextStatement();')
    $javaEscaped = Save-Fixture $javaReproduction

    foreach ($case in @(
        @{ Base = $secretOld; Head = $clean; Label = 'old-only' },
        @{ Base = $clean; Head = $secretNew; Label = 'new-only' },
        @{ Base = $clean; Head = $neighbor; Label = 'neighbor' },
        @{ Base = $javaEscaped; Head = $clean; Label = 'java-escaped-old-only' },
        @{ Base = $clean; Head = $javaEscaped; Label = 'java-escaped-new-only' })) {
        $result = Export-Fixture $case.Base $case.Head $case.Label $true
        Assert-Package ($case.Label + ' context export refused') ($result.Code -ne 0)
        Assert-Package ($case.Label + ' no package published') (-not (Test-Path -LiteralPath $result.Path))
        Assert-Package ($case.Label + ' no residual output or staging') (@(Get-ChildItem -LiteralPath $outputRoot -Force).Count -eq 0)
    }
    # Without required context, standard policy publishes an explicitly incomplete
    # bundle. Both Git sides must omit the value from diff and head-source payloads.
    foreach ($case in @(
        @{ Base = $secretOld; Head = $clean; Label = 'old-policy' },
        @{ Base = $javaEscaped; Head = $clean; Label = 'java-old-policy' },
        @{ Base = $clean; Head = $javaEscaped; Label = 'java-new-policy' })) {
        $excluded = Export-Fixture $case.Base $case.Head $case.Label $false
        Assert-Package ($case.Label + ' command succeeds') ($excluded.Code -eq 0)
        $text = [IO.File]::ReadAllText($excluded.Path)
        $lineEnd = $text.IndexOf("`n"); $header = $text.Substring(0,$lineEnd)
        $metadataHeader = $header.Substring($header.IndexOf('{')) | ConvertFrom-Json
        $metadata = [Text.Encoding]::UTF8.GetString([IO.File]::ReadAllBytes($excluded.Path), $lineEnd+1, [int]$metadataHeader.bytes) | ConvertFrom-Json
        Assert-Package ($case.Label + ' prevents complete handoff') (-not $metadata.completeForChangedFiles -and $metadata.changes[0].excluded)
        Assert-Package ($case.Label + ' value absent from all exported bytes') (-not $text.Contains($dummy))
        Assert-Package ($case.Label + ' excluded file has no head-source section') (-not $text.Contains('"kind":"head-source","path":"fixture.txt"'))
    }

    $allowed = Export-Fixture $clean $javaOnly 'java-allowed' $true
    Assert-Package 'Java source export succeeds' ($allowed.Code -eq 0)
    $text = [IO.File]::ReadAllText($allowed.Path)
    Assert-Package 'Java source permits complete handoff' ($text.Contains('"completeForChangedFiles": true'))
    Assert-Package 'Java source is actually included' ($text.Contains('"kind":"head-source","path":"fixture.txt"'))
    Assert-Package 'no partial staging files left' (@(Get-ChildItem -LiteralPath $outputRoot -Force | Where-Object { $_.Name -like '.review-stage-*' -or $_.Name -like '*.partial' }).Count -eq 0)
    Write-Host "Packaging checks: $script:packageChecks passed; $($script:packageFailures.Count) failures (old/new/neighbor refusal, exclusion, Java export)."
    if ($script:failures.Count -gt 0 -or $script:packageFailures.Count -gt 0) {
        throw ('Secret-filter regressions failed: ' + (($script:failures + $script:packageFailures) -join '; '))
    }
} finally {
    if (Test-Path -LiteralPath $scratch) {
        $resolved = (Resolve-Path -LiteralPath $scratch).ProviderPath
        $tempPrefix = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd([IO.Path]::DirectorySeparatorChar) + [IO.Path]::DirectorySeparatorChar
        if (-not $resolved.StartsWith($tempPrefix, [StringComparison]::OrdinalIgnoreCase) -or
            [IO.Path]::GetFileName($resolved) -notlike 'codex-review-secret-tests-*') { throw 'Unsafe fixture cleanup path.' }
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
