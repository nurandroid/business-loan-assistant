[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^[0-9a-fA-F]{40}$')][string]$BaseSha,
    [Parameter(Mandatory)][ValidatePattern('^[0-9a-fA-F]{40}$')][string]$HeadSha,
    [Parameter(Mandatory)][string]$OutputPath,
    [Parameter(Mandatory)][string]$VerificationReportPath,
    [ValidateSet('Zip', 'Text')][string]$Format = 'Zip',
    [string[]]$ContextPath = @(),
    [string[]]$Exclude = @(),
    [ValidateRange(1, 2147483647)][long]$MaxFileBytes = 104857600,
    [ValidateRange(1, 2147483647)][long]$MaxTotalBytes = 536870912
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

function New-GitProcess([string[]]$Arguments) {
    if ([string]::IsNullOrWhiteSpace($global:Task014GitExe)) { throw 'Internal error: Git executable was not initialized.' }
    $info = [Diagnostics.ProcessStartInfo]::new()
    $info.FileName = $global:Task014GitExe
    $info.UseShellExecute = $false
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $info.StandardOutputEncoding = [Text.UTF8Encoding]::new($false)
    $info.StandardErrorEncoding = [Text.UTF8Encoding]::new($false)
    $info.Environment['GIT_NO_REPLACE_OBJECTS'] = '1'
    $info.Environment['GIT_NO_LAZY_FETCH'] = '1'
    foreach ($argument in $Arguments) { [void]$info.ArgumentList.Add($argument) }
    $process = [Diagnostics.Process]::new()
    $process.StartInfo = $info
    return $process
}

function Invoke-GitText([string[]]$Arguments, [string]$Action) {
    $process = New-GitProcess $Arguments
    try {
        if (-not $process.Start()) { throw "Could not start Git while $Action." }
        $stdoutTask = $process.StandardOutput.ReadToEndAsync()
        $stderrTask = $process.StandardError.ReadToEndAsync()
        $process.WaitForExit()
        $stdout = $stdoutTask.GetAwaiter().GetResult()
        $stderr = $stderrTask.GetAwaiter().GetResult()
        if ($process.ExitCode -ne 0) {
            $detail = if ([string]::IsNullOrWhiteSpace($stderr)) { $stdout.Trim() } else { $stderr.Trim() }
            throw "Git failed while $Action (exit $($process.ExitCode)): $detail"
        }
        return $stdout
    } finally { $process.Dispose() }
}

function Invoke-GitFile([string[]]$Arguments, [string]$Destination, [string]$Action) {
    $process = New-GitProcess $Arguments
    try {
        if (-not $process.Start()) { throw "Could not start Git while $Action." }
        $stderrTask = $process.StandardError.ReadToEndAsync()
        $file = [IO.File]::Open($Destination, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
        try { $process.StandardOutput.BaseStream.CopyTo($file) } finally { $file.Dispose() }
        $process.WaitForExit()
        $stderr = $stderrTask.GetAwaiter().GetResult()
        if ($process.ExitCode -ne 0) {
            throw "Git failed while $Action (exit $($process.ExitCode)); no file content was included in the error. $($stderr.Trim())"
        }
    } finally { $process.Dispose() }
}

function Get-TreeEntries([string]$Commit) {
    $raw = Invoke-GitText @('-C', $global:Task014RepoRoot, 'ls-tree', '-rz', '--full-tree', $Commit) "reading tree $Commit"
    $entries = [Collections.Generic.List[object]]::new()
    foreach ($record in $raw.Split([char]0, [StringSplitOptions]::RemoveEmptyEntries)) {
        $tab = $record.IndexOf("`t")
        if ($tab -lt 0) { throw "Malformed Git tree record while reading $Commit." }
        $metadata = $record.Substring(0, $tab).Split(' ', [StringSplitOptions]::RemoveEmptyEntries)
        $path = $record.Substring($tab + 1)
        if ([string]::IsNullOrEmpty($path)) { throw "Git tree contains an empty path in $Commit." }
        if ($metadata.Count -ne 3) { throw "Malformed Git tree metadata in $Commit." }
        if ($metadata[1] -ne 'blob') { throw "Git tree entry '$path' has type '$($metadata[1])'; submodules and non-blob entries are not silently omitted." }
        $entries.Add([pscustomobject]@{ Path = $path; Mode = $metadata[0]; Oid = $metadata[2]; Commit = $Commit })
    }
    return ,$entries.ToArray()
}

function Get-BlobToBytes([string]$Oid, [long]$Limit) {
    $size = Get-GitBlobSize $Oid
    if ($size -gt $Limit) { throw "Blob $Oid is $size bytes, above -MaxFileBytes ($Limit); nothing was truncated." }
    $process = New-GitProcess @('-C', $global:Task014RepoRoot, 'cat-file', 'blob', $Oid)
    $memory = [IO.MemoryStream]::new()
    try {
        if (-not $process.Start()) { throw "Could not start Git while reading blob $Oid." }
        $stderrTask = $process.StandardError.ReadToEndAsync()
        $process.StandardOutput.BaseStream.CopyTo($memory)
        $process.WaitForExit()
        $stderr = $stderrTask.GetAwaiter().GetResult()
        if ($process.ExitCode -ne 0) { throw "Git could not read blob $Oid (exit $($process.ExitCode)): $($stderr.Trim())" }
        if ($memory.Length -ne $size) { throw "Git returned an incomplete blob $Oid ($($memory.Length) of $size bytes)." }
        return $memory.ToArray()
    } finally { $memory.Dispose(); $process.Dispose() }
}

function Get-GitBlobSize([string]$Oid) {
    $sizeText = Invoke-GitText @('-C', $global:Task014RepoRoot, 'cat-file', '-s', $Oid) "checking blob $Oid"
    $size = 0L
    if (-not [long]::TryParse($sizeText.Trim(), [ref]$size)) { throw "Git returned an invalid size for blob $Oid." }
    return $size
}

function Get-Sha256([string]$Path) {
    $stream = [IO.File]::OpenRead($Path)
    try { return [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($stream)).ToLowerInvariant() }
    finally { $stream.Dispose() }
}

function Assert-ReviewText([byte[]]$Bytes, [string]$Label) {
    if ($Bytes.LongLength -gt $MaxFileBytes) { throw "Text section exceeds -MaxFileBytes: $Label." }
    try { $text = [Text.UTF8Encoding]::new($false, $true).GetString($Bytes) }
    catch { throw "Unsupported text encoding in $Label; only strict UTF-8 is supported." }
    if ($text -match '[\x00-\x08\x0B\x0C\x0E-\x1F\x7F]') { throw "Unsupported binary/control data in $Label." }
}

function Write-TextReview([object[]]$Sections, [string]$Destination) {
    $boundary = 'REVIEW-' + [Guid]::NewGuid().ToString('N')
    $memory = [IO.MemoryStream]::new()
    try {
        foreach ($section in $Sections) {
            Assert-ReviewText $section.Bytes $section.Path
            # JSON paths, a fresh boundary and byte counts make even embedded
            # delimiter-like code unambiguous without altering source bytes.
            $header = "BEGIN $boundary " + (ConvertTo-Json -Compress -InputObject ([ordered]@{
                kind = $section.Kind; path = $section.Path; bytes = $section.Bytes.LongLength; sha256 = (Get-BytesSha256 $section.Bytes)
            })) + "`n"
            $headerBytes = [Text.Encoding]::UTF8.GetBytes($header)
            $footer = [Text.Encoding]::UTF8.GetBytes("`nEND $boundary`n")
            if ($memory.Length + $headerBytes.Length + $section.Bytes.LongLength + $footer.Length -gt $MaxTotalBytes) {
                throw 'Text review exceeds -MaxTotalBytes; nothing was truncated or published.'
            }
            $memory.Write($headerBytes); $memory.Write($section.Bytes); $memory.Write($footer)
        }
        $bytes = $memory.ToArray()
        [IO.File]::WriteAllBytes($Destination, $bytes)
        if ((Get-Sha256 $Destination) -ne (Get-BytesSha256 $bytes)) { throw 'Text review checksum verification failed.' }
    } finally { $memory.Dispose() }
}

function Get-BytesSha256([byte[]]$Bytes) {
    return [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($Bytes)).ToLowerInvariant()
}

function Get-SafeManifestPath([string]$Path) {
    if (Test-SecretBytes ([Text.Encoding]::UTF8.GetBytes($Path))) {
        $digest = Get-BytesSha256 ([Text.Encoding]::UTF8.GetBytes($Path))
        return "<redacted-path:$digest>"
    }
    return $Path
}

function Test-SecretBytes([byte[]]$Bytes) {
    $text = [Text.Encoding]::Latin1.GetString($Bytes)
    $patterns = @(
        '-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----',
        '\bAKIA[0-9A-Z]{16}\b',
        '\bgh[pousr]_[A-Za-z0-9_]{20,}\b',
        '\bsk-(?:proj-)?[A-Za-z0-9_-]{24,}\b'
    )
    foreach ($pattern in $patterns) { if ([regex]::IsMatch($text, $pattern)) { return $true } }

    # Rule 5: inspect each assignment prefix separately. A full regex match can
    # swallow a neighboring assignment when a source-code closing quote is
    # mistaken for the opening quote of a multiline credential value.
    # Java-expression traversal needs an exact syntactic end, independently of
    # whether any part of this literal looks like a credential.
    function Get-JavaLiteral([int]$Start) {
        $quote = $text[$Start]
        $triple = [string]::new($quote, 3)
        if ($Start + 3 -le $text.Length -and $text.Substring($Start, 3) -ceq $triple) {
            $end = $text.IndexOf($triple, $Start + 3, [StringComparison]::Ordinal)
            if ($end -ge 0) { return @{ End = $end + 2; Length = $end - $Start - 3 } }
            return $null
        }
        for ($i = $Start + 1; $i -lt $text.Length; $i++) {
            if ($text[$i] -eq '\') { $i++; continue }
            if ($text[$i] -eq $quote) { return @{ End = $i; Length = $i - $Start - 1 } }
        }
        return $null
    }

    function Test-CredentialLiteral([int]$Start) {
        # A raw boundary covers YAML/PowerShell values with literal backslashes.
        # An escaped interpretation may add detections, but neither candidate
        # determines where Java-expression traversal resumes.
        $rawEnd = $text.IndexOf([string]$text[$Start], $Start + 1, [StringComparison]::Ordinal)
        if ($rawEnd -ge 0 -and $rawEnd - $Start - 1 -ge 20) { return $true }
        $literal = Get-JavaLiteral $Start
        return $null -ne $literal -and $literal.Length -ge 20
    }

    function Test-ConcatenatedLiteral([int]$Start) {
        # Look only at literals in this concatenation, outside method arguments.
        # Delimiters end the expression; no getter or filename is exempted.
        $depth = 0
        for ($i = $Start; $i -lt $text.Length; $i++) {
            $c = $text[$i]
            if ($c -eq '"' -or $c -eq "'") {
                if ($depth -eq 0 -and (Test-CredentialLiteral $i)) { return $true }
                $literal = Get-JavaLiteral $i
                if ($null -eq $literal) { return $false }
                $i = $literal.End
            } elseif ($c -eq '(') { $depth++
            } elseif ($c -eq ')') {
                if ($depth -eq 0) { return $false }
                $depth--
            } elseif ($depth -eq 0 -and ($c -eq ',' -or $c -eq ';')) { return $false }
        }
        return $false
    }

    $assignments = '(?im)(?:["'']?(?:api[_-]?key|client[_-]?secret|access[_-]?token|secret[_-]?access[_-]?key|aws_secret_access_key|password|passwd)["'']?)\s*[:=]\s*(?<quote>["''])'
    foreach ($match in [regex]::Matches($text, $assignments)) {
        $at = $match.Groups['quote'].Index
        $lineStart = $text.LastIndexOf("`n", $at) + 1
        $prefix = $text.Substring($lineStart, $at - $lineStart)
        $argument = [regex]::Match($prefix, '(?<quote>["''])(?:--)?[A-Za-z0-9_.-]+[:=]\s*$')
        $tail = $text.Substring($at + 1)
        if ($argument.Success -and $argument.Groups['quote'].Value -ceq [string]$text[$at] -and
                $tail -match '^\s*\+') {
            # A closed, empty property-name literal followed by concatenation is
            # not a quoted credential value. Still inspect concatenated literals
            # and every later assignment, including on the next source line.
            if (Test-ConcatenatedLiteral ($at + 1)) { return $true }
            continue
        }
        if (Test-CredentialLiteral $at) { return $true }
    }
    return $false
}

function Test-PathRule([string]$Path, [string]$Pattern, [bool]$Glob = $true) {
    if (-not $Glob) { return [string]::Equals($Path, $Pattern, [StringComparison]::Ordinal) }
    if ($Pattern -in @('.env.*', '**/.env.*') -and ($Path -eq '.env.example' -or $Path.EndsWith('/.env.example', [StringComparison]::Ordinal))) { return $false }
    if ($Path -like $Pattern) { return $true }
    if ($Pattern.StartsWith('**/', [StringComparison]::Ordinal) -and $Path -like $Pattern.Substring(3)) { return $true }
    return $false
}

function Assert-SafeGitPath([string]$Path) {
    if ([IO.Path]::IsPathRooted($Path) -or $Path.Contains('\') -or
        @($Path.Split('/')).Where({ $_ -eq '..' -or $_ -eq '.' -or $_ -eq '' }).Count -gt 0) {
        throw "Git path cannot be represented safely on Windows: '$Path'."
    }
    foreach ($segment in $Path.Split('/')) {
        if ($segment.EndsWith('.') -or $segment.EndsWith(' ') -or
            $segment -match '^(?i:CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\..*)?$' -or
            $segment.IndexOfAny([IO.Path]::GetInvalidFileNameChars()) -ge 0) {
            throw "Git path cannot be represented safely on Windows: '$Path'."
        }
    }
}

function Get-NameStatus([string]$Base, [string]$Head) {
    $raw = Invoke-GitText @('-C', $global:Task014RepoRoot, 'diff', '--find-renames', '--name-status', '-z', $Base, $Head) 'listing changed paths'
    $parts = $raw.Split([char]0, [StringSplitOptions]::RemoveEmptyEntries)
    $result = [Collections.Generic.List[object]]::new()
    for ($index = 0; $index -lt $parts.Length;) {
        $status = $parts[$index++]
        if ($status -notmatch '^[A-Z][0-9]*$' -or $index -ge $parts.Length) { throw 'Git returned a malformed NUL-delimited change list.' }
        if ($status.StartsWith('R') -or $status.StartsWith('C')) {
            if ($index + 1 -ge $parts.Length) { throw 'Git returned an incomplete rename/copy record.' }
            $oldPath = $parts[$index++]
            $newPath = $parts[$index++]
            $result.Add([pscustomobject]@{ Status = $status; Path = $newPath; OldPath = $oldPath })
        } else {
            $result.Add([pscustomobject]@{ Status = $status; Path = $parts[$index++]; OldPath = $null })
        }
    }
    return ,$result.ToArray()
}

function Write-GitDiff([object[]]$Changes, [string]$Destination, [string]$Base, [string]$Head) {
    $output = [IO.File]::Open($Destination, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
    try {
        $batch = [Collections.Generic.List[string]]::new()
        $length = 0
        foreach ($change in $Changes) {
            $changeSpecs = [Collections.Generic.List[string]]::new()
            $changeLength = 0
            foreach ($path in @($change.OldPath, $change.Path) | Where-Object { $_ }) {
                $spec = ':(literal)' + $path
                if ($spec.Length -gt 9000) { throw 'A changed path is too long for a safe Git argument.' }
                if (-not $changeSpecs.Contains($spec) -and -not $batch.Contains($spec)) {
                    $changeSpecs.Add($spec)
                    $changeLength += $spec.Length + 1
                }
            }
            if ($changeLength -gt 9000) { throw 'A single change exceeds the safe Git argument batch limit; no complete package was published.' }
            if ($length + $changeLength -gt 9000 -and $batch.Count -gt 0) {
                Write-DiffBatch $output $Base $Head $batch.ToArray()
                $batch.Clear(); $length = 0
            }
            foreach ($spec in $changeSpecs) {
                if (-not $batch.Contains($spec)) { $batch.Add($spec); $length += $spec.Length + 1 }
            }
        }
        if ($batch.Count -gt 0) { Write-DiffBatch $output $Base $Head $batch.ToArray() }
    } finally { $output.Dispose() }
}

function Write-DiffBatch([IO.Stream]$Destination, [string]$Base, [string]$Head, [string[]]$Pathspecs) {
    $args = [Collections.Generic.List[string]]::new()
    foreach ($value in @('-C', $global:Task014RepoRoot, 'diff', '--no-ext-diff', '--no-textconv', '--binary', '--full-index', '--find-renames', '--no-color', '--src-prefix=a/', '--dst-prefix=b/', $Base, $Head, '--')) { $args.Add($value) }
    foreach ($spec in $Pathspecs) { $args.Add($spec) }
    $process = New-GitProcess $args.ToArray()
    try {
        if (-not $process.Start()) { throw 'Could not start Git while creating the diff.' }
        $stderrTask = $process.StandardError.ReadToEndAsync()
        $process.StandardOutput.BaseStream.CopyTo($Destination)
        $process.WaitForExit()
        $stderr = $stderrTask.GetAwaiter().GetResult()
        if ($process.ExitCode -ne 0) { throw "Git failed while creating the diff (exit $($process.ExitCode)): $($stderr.Trim())" }
    } finally { $process.Dispose() }
}

$stage = $null
$temporaryArchive = $null
$outputFull = $null
$published = $false
$hadGitVariable = $null -ne (Get-Variable -Name Task014GitExe -Scope Global -ErrorAction SilentlyContinue)
$hadRootVariable = $null -ne (Get-Variable -Name Task014RepoRoot -Scope Global -ErrorAction SilentlyContinue)
$previousGitVariable = if ($hadGitVariable) { $global:Task014GitExe } else { $null }
$previousRootVariable = if ($hadRootVariable) { $global:Task014RepoRoot } else { $null }
try {
    if ($PSVersionTable.PSVersion -lt [Version]'7.4') { throw 'PowerShell 7.4 or newer is required for safe native argument handling.' }
    $gitCommand = Get-Command git.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $gitCommand) { throw 'Git was not found on PATH.' }
    $global:Task014GitExe = $gitCommand.Source
    $rootText = Invoke-GitText @('-C', $PSScriptRoot, 'rev-parse', '--show-toplevel') 'locating the repository'
    $global:Task014RepoRoot = [IO.Path]::GetFullPath($rootText.Trim())
    $repoPrefix = $global:Task014RepoRoot.TrimEnd([IO.Path]::DirectorySeparatorChar, [IO.Path]::AltDirectorySeparatorChar) + [IO.Path]::DirectorySeparatorChar

    $baseFull = (Invoke-GitText @('-C', $global:Task014RepoRoot, 'rev-parse', '--verify', "$BaseSha^{commit}") 'validating base SHA').Trim()
    $headFull = (Invoke-GitText @('-C', $global:Task014RepoRoot, 'rev-parse', '--verify', "$HeadSha^{commit}") 'validating head SHA').Trim()
    if ($baseFull -ine $BaseSha -or $headFull -ine $HeadSha) { throw 'Git did not resolve the supplied full SHA values exactly.' }

    $outputFull = [IO.Path]::GetFullPath($OutputPath)
    $extension = if ($Format -eq 'Text') { '.txt' } else { '.zip' }
    if ([IO.Path]::GetExtension($outputFull) -ine $extension) { throw "-OutputPath must name a $extension package for -Format $Format." }
    if ($Format -eq 'Zip' -and $ContextPath.Count -gt 0) { throw '-ContextPath is only supported with -Format Text.' }
    if ($outputFull.StartsWith($repoPrefix, [StringComparison]::OrdinalIgnoreCase) -or
        $outputFull.Equals($global:Task014RepoRoot, [StringComparison]::OrdinalIgnoreCase)) {
        throw 'The review package must be written outside the repository.'
    }
    $parent = [IO.Path]::GetDirectoryName($outputFull)
    if (-not (Test-Path -LiteralPath $parent -PathType Container)) { throw "Output parent directory does not exist: '$parent'." }
    if (Test-Path -LiteralPath $outputFull) { throw "Output already exists; refusing to overwrite: '$outputFull'." }
    $reportFull = [IO.Path]::GetFullPath($VerificationReportPath)
    if (-not (Test-Path -LiteralPath $reportFull -PathType Leaf)) { throw "Verification report not found: '$reportFull'." }
    if ((Get-Item -LiteralPath $reportFull).Length -gt $MaxFileBytes) { throw "Verification report exceeds -MaxFileBytes ($MaxFileBytes); no content was truncated." }
    $reportBytes = [IO.File]::ReadAllBytes($reportFull)
    if ($reportBytes.Length -eq 0) { throw 'Verification report is empty.' }
    if (Test-SecretBytes $reportBytes) { throw 'Verification report contains a probable secret; no report content was printed or packaged.' }

    $rules = [Collections.Generic.List[object]]::new()
    foreach ($rule in @(
        @('target/**', 'Generated Maven output'), @('**/target/**', 'Nested generated build output'), @('*.log', 'Local build logs'),
        @('.env', 'Local environment secrets'), @('**/.env', 'Nested local environment secrets'),
        @('.env.*', 'Local environment files; .env.example remains included'), @('**/.env.*', 'Nested local environment files; .env.example remains included'),
        @('.netrc', 'Local credential file'), @('**/.netrc', 'Nested local credential file'),
        @('.npmrc', 'Local package-manager credentials'), @('**/.npmrc', 'Nested local package-manager credentials'),
        @('credentials.json', 'Local credential file'), @('**/credentials.json', 'Nested local credential file'),
        @('*.pem', 'Private-key or certificate material'), @('*.p12', 'Private-key or certificate material'),
        @('*.pfx', 'Private-key or certificate material'), @('*.key', 'Private-key material'),
        @('id_rsa*', 'Private-key material'), @('**/id_rsa*', 'Nested private-key material'),
        @('id_ed25519*', 'Private-key material'), @('**/id_ed25519*', 'Nested private-key material'),
        @('.idea/**', 'IDE-local files'), @('**/.idea/**', 'Nested IDE-local files'),
        @('.vscode/**', 'IDE-local files'), @('**/.vscode/**', 'Nested IDE-local files')
    )) { $rules.Add([pscustomobject]@{ Pattern = $rule[0]; Reason = $rule[1]; User = $false; Glob = $true; RuleKey = 'default:' + $rule[0] }) }
    foreach ($item in $Exclude) {
        if (Test-SecretBytes ([Text.Encoding]::UTF8.GetBytes($item))) { throw 'An exclusion value contains probable secret-like material; it was not displayed.' }
        $separator = $item.IndexOf('=')
        if ($separator -le 0 -or $separator -eq ($item.Length - 1)) { throw "Each -Exclude value must be 'literal:path=reason' or 'glob:pattern=reason'." }
        $ruleText = $item.Substring(0, $separator)
        $reason = $item.Substring($separator + 1)
        $glob = $true
        if ($ruleText.StartsWith('literal:', [StringComparison]::Ordinal)) {
            $glob = $false
            $pattern = $ruleText.Substring(8)
        } elseif ($ruleText.StartsWith('glob:', [StringComparison]::Ordinal)) {
            $pattern = $ruleText.Substring(5)
        } else {
            throw "Each -Exclude rule must start with 'literal:' or 'glob:'."
        }
        if ([string]::IsNullOrEmpty($pattern)) { throw 'An exclusion path or glob cannot be empty.' }
        if ($pattern.StartsWith('/') -or $pattern.Contains('\') -or $pattern.Split('/').Contains('..')) {
            throw "Unsafe exclusion pattern: '$pattern'."
        }
        $ruleKey = $(if ($glob) { 'glob:' } else { 'literal:' }) + $pattern
        $rules.Add([pscustomobject]@{ Pattern = $pattern; Reason = $reason; User = $true; Glob = $glob; RuleKey = $ruleKey })
    }

    $baseEntries = Get-TreeEntries $baseFull
    $headEntries = Get-TreeEntries $headFull
    $changesAll = Get-NameStatus $baseFull $headFull
    $selected = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    if ($Format -eq 'Text') {
        foreach ($change in $changesAll) {
            [void]$selected.Add($change.Path)
            if ($change.OldPath) { [void]$selected.Add($change.OldPath) }
        }
        foreach ($path in $ContextPath) {
            Assert-SafeGitPath $path
            if (-not @($headEntries | Where-Object { $_.Path -ceq $path }).Count) { throw "Context path does not exist in head: '$path'." }
            [void]$selected.Add($path)
        }
    }
    $allByPath = [Collections.Generic.Dictionary[string,object]]::new([StringComparer]::Ordinal)
    foreach ($entry in @($baseEntries) + @($headEntries)) { if (-not $allByPath.ContainsKey($entry.Path)) { $allByPath.Add($entry.Path, $entry) } }
    $userMatches = @{}
    foreach ($rule in $rules) { if ($rule.User) { $userMatches[$rule.RuleKey] = 0 } }
    $excluded = [Collections.Generic.Dictionary[string,string]]::new([StringComparer]::Ordinal)
    $blobBytesByKey = [Collections.Generic.Dictionary[string,byte[]]]::new([StringComparer]::Ordinal)
    $totalBlobBytes = 0L
    # Inspect every distinct commit-side entry. A path can have different blob
    # IDs in base and head; excluding the whole path if either side looks
    # secret also keeps removed diff lines out of the review bundle.
    foreach ($entry in @($baseEntries) + @($headEntries)) {
        if ($Format -eq 'Text' -and -not $selected.Contains($entry.Path)) { continue }
        if (Test-SecretBytes ([Text.Encoding]::UTF8.GetBytes($entry.Path))) {
            if (-not $excluded.ContainsKey($entry.Path)) { $excluded.Add($entry.Path, 'Secret-like material in path; path redacted') }
        }
        foreach ($rule in $rules) {
            if (Test-PathRule $entry.Path $rule.Pattern $rule.Glob) {
                if (-not $excluded.ContainsKey($entry.Path)) { $excluded.Add($entry.Path, $rule.Reason) }
                if ($rule.User) { $userMatches[$rule.RuleKey]++ }
            }
        }
        if (-not $excluded.ContainsKey($entry.Path)) {
            $key = $entry.Oid
            if (-not $blobBytesByKey.ContainsKey($key)) {
                $blobSize = Get-GitBlobSize $entry.Oid
                if ($blobSize -gt $MaxFileBytes) { throw "Blob $($entry.Oid) is $blobSize bytes, above -MaxFileBytes ($MaxFileBytes); nothing was truncated." }
                if ($totalBlobBytes + $blobSize -gt $MaxTotalBytes) { throw "Included Git blobs exceed -MaxTotalBytes ($MaxTotalBytes); no files were omitted or truncated." }
                $blobBytesByKey.Add($key, (Get-BlobToBytes $entry.Oid $MaxFileBytes))
                $totalBlobBytes += $blobSize
            }
            if (Test-SecretBytes $blobBytesByKey[$key]) { $excluded.Add($entry.Path, 'Probable secret detected; source and diff excluded') }
        }
    }
    foreach ($ruleKey in $userMatches.Keys) { if ($userMatches[$ruleKey] -eq 0) { throw "Requested exclusion matched no paths: '$ruleKey'." } }

    $headIncluded = @($headEntries | Where-Object { -not $excluded.ContainsKey($_.Path) } | Sort-Object -Property Path)
    if ($Format -eq 'Zip' -and $headIncluded.Count -eq 0) { throw 'No source files remain after exclusions; package was not created.' }
    $changes = @($changesAll | Where-Object { -not $excluded.ContainsKey($_.Path) -and (-not $_.OldPath -or -not $excluded.ContainsKey($_.OldPath)) })

    $guid = [Guid]::NewGuid().ToString('N')
    $stage = Join-Path $parent ".review-stage-$guid"
    $temporaryArchive = Join-Path $parent ('.' + [IO.Path]::GetFileName($outputFull) + '.' + $guid + '.partial')
    [void][IO.Directory]::CreateDirectory($stage)
    if ($Format -eq 'Text') {
        $sections = [Collections.Generic.List[object]]::new()
        $records = @($changesAll | ForEach-Object {
            $reasons = @()
            foreach ($path in @($_.OldPath, $_.Path) | Where-Object { $_ }) {
                if ($excluded.ContainsKey($path)) { $reasons += $excluded[$path] }
            }
            [ordered]@{ status = $_.Status; path = (Get-SafeManifestPath $_.Path)
                oldPath = $(if ($_.OldPath) { Get-SafeManifestPath $_.OldPath } else { $null })
                excluded = $reasons.Count -gt 0; reasons = $reasons }
        })
        $metadata = [ordered]@{ baseSha = $baseFull; headSha = $headFull
            completeForChangedFiles = @($records | Where-Object { $_.excluded }).Count -eq 0
            changes = $records; contextPaths = $ContextPath
            exclusions = @($excluded.Keys | Sort-Object | ForEach-Object {
                [ordered]@{ path = (Get-SafeManifestPath $_); reason = $excluded[$_] }
            }) }
        foreach ($path in $ContextPath) {
            if ($excluded.ContainsKey($path)) { throw "Selected context was excluded: '$(Get-SafeManifestPath $path)'." }
        }
        $sections.Add([pscustomobject]@{ Kind = 'metadata'; Path = 'review-metadata.json'; Bytes = [Text.Encoding]::UTF8.GetBytes(($metadata | ConvertTo-Json -Depth 20)) })
        $diffPath = Join-Path $stage 'changes.diff'
        Write-GitDiff $changes $diffPath $baseFull $headFull
        $sections.Add([pscustomobject]@{ Kind = 'diff'; Path = 'changes.diff'; Bytes = [IO.File]::ReadAllBytes($diffPath) })
        foreach ($entry in $headIncluded | Where-Object { $selected.Contains($_.Path) }) {
            $sections.Add([pscustomobject]@{ Kind = 'head-source'; Path = $entry.Path; Bytes = $blobBytesByKey[$entry.Oid] })
        }
        # Validate both changed sides, including deleted files: a UTF-8 Git
        # binary patch must not disguise unsupported source data.
        foreach ($entry in @($baseEntries) + @($headEntries)) {
            if ($selected.Contains($entry.Path) -and -not $excluded.ContainsKey($entry.Path)) {
                Assert-ReviewText $blobBytesByKey[$entry.Oid] (Get-SafeManifestPath $entry.Path)
            }
        }
        $sections.Add([pscustomobject]@{ Kind = 'verification'; Path = 'verification-report.md'; Bytes = $reportBytes })
        Write-TextReview $sections.ToArray() $temporaryArchive
        [IO.File]::Move($temporaryArchive, $outputFull)
        $published = $true
        Write-Host "Text review created: $outputFull"
        Write-Host "Complete for changed files: $($metadata.completeForChangedFiles)"
        Write-Host "SHA-256: $(Get-Sha256 $outputFull)"
        return
    }
    $sourceRoot = Join-Path $stage 'source'
    [void][IO.Directory]::CreateDirectory($sourceRoot)
    $sourceManifest = [Collections.Generic.List[object]]::new()
    $casePaths = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    foreach ($entry in $headIncluded) {
        Assert-SafeGitPath $entry.Path
        $pathKey = 'source/' + $entry.Path
        if (-not $casePaths.Add($pathKey)) { throw "Case-insensitive path collision in head tree: '$($entry.Path)'." }
        $destination = Join-Path $sourceRoot ($entry.Path.Replace('/', [IO.Path]::DirectorySeparatorChar))
        $directory = [IO.Path]::GetDirectoryName($destination)
        [void][IO.Directory]::CreateDirectory($directory)
        $blobKey = $entry.Oid
        if (-not $blobBytesByKey.ContainsKey($blobKey)) { $blobBytesByKey.Add($blobKey, (Get-BlobToBytes $entry.Oid $MaxFileBytes)) }
        $bytes = $blobBytesByKey[$blobKey]
        [IO.File]::WriteAllBytes($destination, $bytes)
        if ((Get-Item -LiteralPath $destination).Length -ne $bytes.LongLength) { throw "Exported file size mismatch for '$($entry.Path)'." }
        $sourceManifest.Add([pscustomobject]@{ path = $entry.Path; gitMode = $entry.Mode; size = $bytes.LongLength; sha256 = (Get-BytesSha256 $bytes) })
    }

    $changesJson = Join-Path $stage 'changes.json'
    $changeRecords = @($changes | ForEach-Object {
        $record = [ordered]@{ status = $_.Status; path = (Get-SafeManifestPath $_.Path) }
        if ($_.OldPath) { $record.oldPath = Get-SafeManifestPath $_.OldPath }
        $record
    })
    $changeJsonText = ConvertTo-Json -InputObject $changeRecords -AsArray -Depth 5
    [IO.File]::WriteAllText($changesJson, $changeJsonText, [Text.UTF8Encoding]::new($false))
    $diffPath = Join-Path $stage 'changes.diff'
    Write-GitDiff $changes $diffPath $baseFull $headFull
    [IO.File]::WriteAllBytes((Join-Path $stage 'verification-report.md'), $reportBytes)

    $payload = [Collections.Generic.List[object]]::new()
    foreach ($relative in @('changes.diff', 'changes.json', 'verification-report.md') + @($sourceManifest | ForEach-Object { 'source/' + $_.path })) {
        $file = Join-Path $stage ($relative.Replace('/', [IO.Path]::DirectorySeparatorChar))
        $payload.Add([pscustomobject]@{ path = $relative; size = (Get-Item -LiteralPath $file).Length; sha256 = (Get-Sha256 $file) })
    }
    try { $origin = (Invoke-GitText @('-C', $global:Task014RepoRoot, 'config', '--get', 'remote.origin.url') 'reading the origin URL').Trim() }
    catch { $origin = $null }
    if ($origin) {
        $origin = [regex]::Replace($origin, '(?i)(https?|ssh)://[^/@\s]+@', '$1://[redacted]@')
        $origin = [regex]::Replace($origin, '[?#].*$', '')
    }
    $exclusionManifest = [Collections.Generic.List[object]]::new()
    foreach ($rule in $rules) {
        $matchedPaths = @($allByPath.Keys | Where-Object { Test-PathRule $_ $rule.Pattern $rule.Glob } | Sort-Object -Unique | ForEach-Object { Get-SafeManifestPath $_ })
        if ($matchedPaths.Count -gt 0) { $exclusionManifest.Add([pscustomobject]@{ mode = $(if ($rule.Glob) { 'glob' } else { 'literal' }); pattern = $rule.Pattern; reason = $rule.Reason; paths = $matchedPaths }) }
    }
    foreach ($path in $excluded.Keys | Sort-Object) {
        if ($excluded[$path] -like 'Probable secret*' -or $excluded[$path] -like 'Secret-like material in path*') {
            $safePath = Get-SafeManifestPath $path
            $exclusionManifest.Add([pscustomobject]@{ pattern = $safePath; reason = $excluded[$path]; paths = @($safePath) })
        }
    }
    $manifest = [ordered]@{
        schemaVersion = 1
        repository = $origin
        baseSha = $baseFull
        headSha = $headFull
        generatedUtc = [DateTime]::UtcNow.ToString('o')
        sourceRoot = 'source/'
        sourceFiles = @($sourceManifest)
        changes = @($changes | ForEach-Object {
            $record = [ordered]@{ status = $_.Status; path = (Get-SafeManifestPath $_.Path) }
            if ($_.OldPath) { $record.oldPath = Get-SafeManifestPath $_.OldPath }
            $record
        })
        exclusions = @($exclusionManifest)
        verificationReport = [ordered]@{ path = 'verification-report.md'; suppliedFrom = 'user-supplied file'; sha256 = (Get-Sha256 (Join-Path $stage 'verification-report.md')) }
        payloadFiles = @($payload)
        omittedOrTruncatedFiles = @()
    }
    $manifestPath = Join-Path $stage 'manifest.json'
    $manifestBytes = [Text.UTF8Encoding]::new($false).GetBytes(($manifest | ConvertTo-Json -Depth 20))
    [IO.File]::WriteAllBytes($manifestPath, $manifestBytes)
    $manifestHash = Get-BytesSha256 $manifestBytes
    [IO.File]::WriteAllText((Join-Path $stage 'manifest.sha256'), "$manifestHash  manifest.json`n", [Text.UTF8Encoding]::new($false))

    $expected = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($file in Get-ChildItem -LiteralPath $stage -File -Recurse) {
        $relative = [IO.Path]::GetRelativePath($stage, $file.FullName).Replace('\', '/')
        [void]$expected.Add($relative)
    }
    if (-not $expected.Contains('manifest.json') -or -not $expected.Contains('manifest.sha256')) { throw 'Manifest finalization failed.' }
    foreach ($file in $payload) {
        $path = Join-Path $stage ($file.path.Replace('/', [IO.Path]::DirectorySeparatorChar))
        if ((Get-Item -LiteralPath $path).Length -ne $file.size -or (Get-Sha256 $path) -ne $file.sha256) { throw "Payload verification failed for '$($file.path)'." }
    }
    if ((Get-Sha256 $manifestPath) -ne $manifestHash) { throw 'Manifest checksum verification failed.' }

    [IO.Compression.ZipFile]::CreateFromDirectory($stage, $temporaryArchive, [IO.Compression.CompressionLevel]::Optimal, $false)
    $archive = [IO.Compression.ZipFile]::OpenRead($temporaryArchive)
    try {
        $actualNames = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
        foreach ($entry in $archive.Entries) {
            if (-not $actualNames.Add($entry.FullName)) { throw "Duplicate archive entry: '$($entry.FullName)'." }
            if (-not $expected.Contains($entry.FullName)) { throw "Unexpected archive entry: '$($entry.FullName)'." }
            $source = $entry.Open()
            $memory = [IO.MemoryStream]::new()
            try { $source.CopyTo($memory); $actualHash = Get-BytesSha256 $memory.ToArray() }
            finally { $source.Dispose(); $memory.Dispose() }
            $staged = Join-Path $stage ($entry.FullName.Replace('/', [IO.Path]::DirectorySeparatorChar))
            if ($actualHash -ne (Get-Sha256 $staged)) { throw "Archive content checksum mismatch: '$($entry.FullName)'." }
        }
        if ($actualNames.Count -ne $expected.Count) { throw "Archive is incomplete: expected $($expected.Count) files, found $($actualNames.Count)." }
    } finally { $archive.Dispose() }

    [IO.File]::Move($temporaryArchive, $outputFull)
    $published = $true
    Write-Host "Review package created: $outputFull"
    Write-Host "Base: $baseFull"
    Write-Host "Head: $headFull"
    Write-Host "Source files: $($sourceManifest.Count); changes: $($changes.Count); excluded paths: $($excluded.Count)"
    Write-Host "Archive SHA-256: $(Get-Sha256 $outputFull)"
} catch {
    Write-Error $_
    exit 1
} finally {
    if ($stage -and (Test-Path -LiteralPath $stage)) { Remove-Item -LiteralPath $stage -Recurse -Force -ErrorAction SilentlyContinue }
    if ($temporaryArchive -and (Test-Path -LiteralPath $temporaryArchive)) { Remove-Item -LiteralPath $temporaryArchive -Force -ErrorAction SilentlyContinue }
    if ($hadGitVariable) { $global:Task014GitExe = $previousGitVariable }
    else { Remove-Variable -Name Task014GitExe -Scope Global -ErrorAction SilentlyContinue }
    if ($hadRootVariable) { $global:Task014RepoRoot = $previousRootVariable }
    else { Remove-Variable -Name Task014RepoRoot -Scope Global -ErrorAction SilentlyContinue }
}
