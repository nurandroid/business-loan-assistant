# Offline semantic-evaluation tool launcher (TASK-025).
# Never contacts a provider: the tool has no network, process, environment or SDK code (see
# SemanticEvaluationOfflineGuardTest). Any OPENAI_API_KEY in this process is removed for the child process anyway.
# Usage examples (PowerShell 7, JDK 21 in JAVA_HOME):
#   .\tools\semantic-eval.ps1 validate --corpus evaluation\corpus-v1
#   .\tools\semantic-eval.ps1 prepare --corpus evaluation\corpus-v1 --out D:\IdeaProject\evaluation-output\task025-plan-1
#   .\tools\semantic-eval.ps1 synthetic-example --corpus evaluation\corpus-v1 --out D:\IdeaProject\evaluation-output\task025-example-1
#   .\tools\semantic-eval.ps1 report --corpus evaluation\corpus-v1 --run <preparedRunDir> --observations <file> [--assessments <file>] --out <newDir>
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
Push-Location $root
$savedKey = $env:OPENAI_API_KEY
try {
    Remove-Item Env:\OPENAI_API_KEY -ErrorAction SilentlyContinue
    # Offline Maven: every dependency/plugin must already be in the local ~/.m2 cache; nothing is downloaded.
    & .\mvnw.cmd -o -B -q -DskipTests test-compile dependency:build-classpath '-Dmdep.includeScope=test' '-Dmdep.outputFile=target/semantic-eval-classpath.txt'
    if ($LASTEXITCODE -ne 0) { throw 'Compilation failed.' }
    $classpath = (Get-Content -LiteralPath target/semantic-eval-classpath.txt -Raw).Trim()
    $java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { 'java' }
    & $java '-cp' "target/test-classes;target/classes;$classpath" 'com.nurlan.loanassistant.evaluation.SemanticEvaluationTool' @args
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} finally {
    if ($null -ne $savedKey) { $env:OPENAI_API_KEY = $savedKey }
    Pop-Location
}
