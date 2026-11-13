param([switch]$EnablePaidCall)
$ErrorActionPreference = 'Stop'
if (-not $EnablePaidCall) { throw 'No call made. Pass -EnablePaidCall explicitly to enable the paid smoke test.' }
if ([string]::IsNullOrWhiteSpace($env:OPENAI_API_KEY)) { throw 'No call made. Set OPENAI_API_KEY privately in this process first.' }
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    & .\mvnw.cmd -B -q -DskipTests compile dependency:build-classpath '-DincludeScope=runtime' '-Dmdep.outputFile=target/task007-smoke-classpath.txt'
    if ($LASTEXITCODE -ne 0) { throw 'Smoke compilation failed.' }
    $classpath = (Get-Content -LiteralPath target/task007-smoke-classpath.txt -Raw).Trim()
    $java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { 'java' }
    & $java '-cp' "target/classes;$classpath" 'com.nurlan.loanassistant.ai.RevenueSmoke' '--enable-paid-call'
    if ($LASTEXITCODE -ne 0) { throw 'Smoke failed; see the safe status above.' }
} finally { Pop-Location }
