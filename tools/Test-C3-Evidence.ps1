#Requires -Version 7.5

$ErrorActionPreference = 'Stop'
$script = Join-Path $PSScriptRoot 'C3-Evidence.ps1'
$tokens = $null
$errors = $null
$ast = [Management.Automation.Language.Parser]::ParseFile($script, [ref]$tokens, [ref]$errors)
if ($errors.Count) { throw ($errors -join '`n') }
foreach ($name in 'Get-CaseIds','Get-EvidenceMarkers') {
    $function = $ast.Find({
        param($node)
        $node -is [Management.Automation.Language.FunctionDefinitionAst] -and $node.Name -eq $name
    }, $true)
    . ([scriptblock]::Create($function.Extent.Text))
}

if ((Get-CaseIds @(27,1,18)) -join ',' -cne 'CASE_01,CASE_18,CASE_27') { throw 'Wrong case set.' }
try { $null = Get-CaseIds @(17); throw 'Invalid case accepted.' }
catch { if ($_.Exception.Message -ne 'Supply distinct CASE numbers from 01–15 or 18–27.') { throw } }

$codes = @('REJECTED_BLOCKED_AWAITING_RESET','REJECTED_PAUSED',
    'REJECTED_PREVIOUS_TASK_SETTLING','REJECTED_BARITONE_BUSY_EXTERNAL')
$lines = @($codes | ForEach-Object { "[13:00:00] [Render thread/INFO]: MCAICORE dev start outcome=$_" })
$lines += '[13:00:00] [Render thread/WARN]: MCAICORE emergency_stopped expected_event=true'
$lines += '[13:00:00] [Render thread/ERROR]: MCAICORE emergency_stopped'
$markers = @(Get-EvidenceMarkers $lines)
if (($markers.Event -join ',') -cne (($codes + @('emergency_stopped','emergency_stopped')) -join ',') -or
    $markers[4].Level -cne 'WARN' -or $markers[5].Level -cne 'ERROR' -or $markers[5].Line -ne 6) {
    throw 'Unexpected evidence markers.'
}

$scratch = Join-Path ([IO.Path]::GetTempPath()) ('mcaicore-evidence-test-' + [guid]::NewGuid())
$null = New-Item -ItemType Directory -Path $scratch
$sessionPaths = foreach ($n in 1..3) {
    $path = Join-Path $scratch "session-$n"
    $null = New-Item -ItemType Directory -Path $path
    $log = Join-Path $path 'named.log'
    $archive = Join-Path $path 'raw.zip'
    Set-Content -LiteralPath $log -Value "fixture-$n"
    $end = [DateTimeOffset]::UtcNow.ToString('o')
    if ($n -eq 1) {
        @{PID=42;ExitCode=0;UTC_END=$end} | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $path 'process-exit.json')
    }
    [IO.Compression.ZipFile]::CreateFromDirectory($path, (Join-Path $scratch "fixture-$n.zip"))
    Move-Item -LiteralPath (Join-Path $scratch "fixture-$n.zip") -Destination $archive
    $logHash = (Get-FileHash -LiteralPath $log).Hash.ToLowerInvariant()
    $finishStatus = if ($n -eq 2) { 'INCOMPLETE' } else { 'COMPLETE' }
    [ordered]@{
        RUN_ID="run-$n";SESSION_ID="session-$n";GIT_HEAD=('1'*40);JAR_MATCH='yes';GIT_STATUS_PORCELAIN_EMPTY='yes'
        JAR_SHA256=('a'*64);BUILD_LIBS_JAR_SHA256=('a'*64);BARITONE_JAR_SHA256=('b'*64);FABRIC_API_JAR_SHA256=('c'*64)
        PROFILE_NAME='Minecraft-AI-Core-C3-Minimal';LOG_COPY_PATH=$log;LOG_SHA256=$logHash;LOG_COPY_SHA256=$logHash
        FINISH_STATUS=$finishStatus;UTC_END=$end
        ARCHIVE_PATH=$archive;ARCHIVE_SHA256=(Get-FileHash -LiteralPath $archive).Hash.ToLowerInvariant()
        CASE_COVERAGE=@(@{Case='CASE_01';Result=(@('PASS','FAIL','NOT_VERIFIED')[$n-1]);Evidence=@('named.log:1')}
            if ($n -eq 1) { @{Case='CASE_15';Result='PASS';Evidence=@('process-exit.json')} })
    } | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $path 'sidecar.json')
    $path
}
$campaign = Join-Path $scratch 'campaign'
& $script -Action Consolidate -RunDirectory $campaign -Sessions $sessionPaths
$result = Get-Content -Raw -LiteralPath (Join-Path $campaign 'campaign.json') | ConvertFrom-Json
if ($result.SESSIONS.Count -ne 3 -or $result.SESSIONS[1].FinishStatus -ne 'INCOMPLETE' -or
    $result.CASE_COVERAGE.Count -ne 25 -or
    $result.CASE_COVERAGE[0].Result -ne 'FAIL' -or $result.CASE_COVERAGE[14].Result -ne 'PASS' -or
    $result.CASE_COVERAGE[-1].Result -ne 'NOT_VERIFIED') {
    throw 'Incorrect aggregation of three evidence sessions.'
}
$incompletePath = Join-Path $sessionPaths[1] 'sidecar.json'
$incomplete = Get-Content -Raw -LiteralPath $incompletePath | ConvertFrom-Json
$incomplete.CASE_COVERAGE += @{Case='CASE_15';Result='PASS';Evidence=@('named.log:1')}
$incomplete | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $incompletePath
try {
    & $script -Action Consolidate -RunDirectory (Join-Path $scratch 'missing-exit') -Sessions $sessionPaths
    throw 'Unobserved shutdown accepted.'
} catch { if ($_.Exception.Message -notlike 'CASE_15 PASS requires an observed exit:*') { throw } }
$incomplete.FINISH_STATUS = 'COMPLETE'
$incomplete | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $incompletePath
try {
    & $script -Action Consolidate -RunDirectory (Join-Path $scratch 'missing-observation') -Sessions $sessionPaths
    throw 'Missing archived exit accepted.'
} catch { if ($_.Exception.Message -notlike 'Missing process-exit.json in *') { throw } }
$incomplete.FINISH_STATUS = 'INCOMPLETE'
$incomplete.CASE_COVERAGE[-1].Result = 'NOT_VERIFIED'
$incomplete | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $incompletePath
Add-Content -LiteralPath (Join-Path $sessionPaths[0] 'named.log') -Value 'tampered'
try {
    & $script -Action Consolidate -RunDirectory (Join-Path $scratch 'tampered') -Sessions $sessionPaths
    throw 'Modified session accepted.'
} catch { if ($_.Exception.Message -notlike 'Evidence identity mismatch:*') { throw } }

Write-Host 'PASS: case IDs, J7 markers, aggregation, rejection of unobserved shutdown and hash mismatch.'
