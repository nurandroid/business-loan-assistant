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
function Assert-Detection([string]$Label, [string]$InputText, [bool]$Expected) {
    $actual = Test-SecretBytes ([Text.Encoding]::UTF8.GetBytes($InputText))
    if ($actual -ne $Expected) { throw "Secret-filter regression failed: $Label (no input content printed)." }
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
foreach ($key in @('api_key','client-secret','access_token','secret_access_key','aws_secret_access_key','passwd')) {
    Assert-Detection 'other existing credential assignment' ($key + '=' + $dq + $dummy + $dq) $true
}
Assert-Detection 'private key rule retained' ('-----BEGIN ' + 'PRIVATE KEY-----') $true
Assert-Detection 'AWS rule retained' ('AK' + 'IA' + ('A' * 16)) $true
Assert-Detection 'GitHub rule retained' ('gh' + 'p_' + ('x' * 24)) $true
Assert-Detection 'API token rule retained' ('s' + 'k-' + ('x' * 28)) $true
Write-Host "Secret-filter checks: $script:checks passed; 0 failures. No credential values printed."
