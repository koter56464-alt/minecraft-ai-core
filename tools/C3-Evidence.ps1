#Requires -Version 7.5
# Windows. This script never starts Minecraft.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('Check','Start','Locate','BeforeExit','Finish','Consolidate')][string]$Action,
    [Parameter(Mandatory)][string]$RunDirectory,
    [string]$ProfilePath,
    [string]$ExpectedJarSha256,
    [string]$BuildHead,
    [switch]$ReleaseCandidate,
    [string]$LoaderJar,
    [string]$JcmdPath,
    [int]$GamePid,
    [string]$ReviewedLogPath,
    [Nullable[int]]$PreviousFinishExitCode,
    [int[]]$CaseNumber = (1..15),
    [string[]]$Sessions
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
$runPath = [IO.Path]::GetFullPath($RunDirectory)
if ($runPath.Equals($repo,[StringComparison]::OrdinalIgnoreCase) -or
    $runPath.StartsWith("$repo\",[StringComparison]::OrdinalIgnoreCase)) {
    throw 'Keep the run directory outside the repository.'
}

function Hash([string]$Path) { (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant() }
function Invoke-Git([string[]]$Arguments) {
    $result = & git.exe --no-optional-locks -C $repo @Arguments
    if ($LASTEXITCODE -ne 0) { throw "git failed: $($Arguments -join ' ')" }
    $result
}

function Write-Json([string]$Path, $Value) {
    [IO.File]::WriteAllText($Path,($Value | ConvertTo-Json -Depth 12),[Text.UTF8Encoding]::new($false))
}

function Read-ArchiveJson([string]$Path, [string]$EntryName) {
    $zip = [IO.Compression.ZipFile]::OpenRead($Path)
    try {
        $entry = $zip.GetEntry($EntryName)
        if ($null -eq $entry) { throw "Missing $EntryName in $Path" }
        $reader = [IO.StreamReader]::new($entry.Open())
        try { $reader.ReadToEnd() | ConvertFrom-Json -DateKind String }
        finally { $reader.Dispose() }
    } finally { $zip.Dispose() }
}

function Get-CaseIds([int[]]$Numbers) {
    $allowed = @(1..15) + @(18..27)
    if (!$Numbers.Count -or @($Numbers | Where-Object { $_ -notin $allowed }).Count -or
        @($Numbers | Sort-Object -Unique).Count -ne $Numbers.Count) {
        throw 'Supply distinct CASE numbers from 01–15 or 18–27.'
    }
    $Numbers | Sort-Object | ForEach-Object { 'CASE_{0:d2}' -f $_ }
}

function Get-EvidenceMarkers([string[]]$Lines) {
    for ($i=0; $i -lt $Lines.Count; $i++) {
        if ($Lines[$i] -match 'MCAICORE dev start outcome=(REJECTED_BLOCKED_AWAITING_RESET|REJECTED_PAUSED|REJECTED_PREVIOUS_TASK_SETTLING|REJECTED_BARITONE_BUSY_EXTERNAL)\b') {
            [ordered]@{Line=$i+1;Event=$Matches[1];Text=$Lines[$i]}
        } elseif ($Lines[$i] -match '(?:/|\[)(WARN|ERROR)\]: .*?MCAICORE emergency_stopped\b') {
            [ordered]@{Line=$i+1;Event='emergency_stopped';Level=$Matches[1];Text=$Lines[$i]}
        }
    }
}

if ($Action -eq 'Consolidate') {
    if (!$Sessions -or $Sessions.Count -gt 3) { throw 'Provide one to three finished session directories.' }
    if (Test-Path -LiteralPath $runPath) { throw 'Use a new campaign directory.' }
    $manifests = foreach ($session in $Sessions) {
        $path = (Resolve-Path -LiteralPath (Join-Path $session 'sidecar.json')).Path
        $data = Get-Content -Raw -LiteralPath $path | ConvertFrom-Json -DateKind String
        if ($data.JAR_MATCH -ne 'yes' -or $data.GIT_STATUS_PORCELAIN_EMPTY -ne 'yes' -or
            $data.JAR_SHA256 -ne $data.BUILD_LIBS_JAR_SHA256 -or
            (Hash $data.ARCHIVE_PATH) -ne $data.ARCHIVE_SHA256 -or
            (Hash $data.LOG_COPY_PATH) -ne $data.LOG_COPY_SHA256 -or $data.LOG_SHA256 -ne $data.LOG_COPY_SHA256) {
            throw "Evidence identity mismatch: $path"
        }
        $finishStatus = if ($data.PSObject.Properties['FINISH_STATUS']) { $data.FINISH_STATUS } else { 'COMPLETE' }
        if (@($data.CASE_COVERAGE | Where-Object {
            $_.Case -eq 'CASE_15' -and $_.Result -eq 'PASS'
        }).Count) {
            if ($finishStatus -ne 'COMPLETE') { throw "CASE_15 PASS requires an observed exit: $path" }
            $observed = Read-ArchiveJson $data.ARCHIVE_PATH 'process-exit.json'
            if ($observed.PID -le 0 -or $null -eq $observed.ExitCode -or !$data.UTC_END -or
                [DateTimeOffset]::Parse($observed.UTC_END) -ne [DateTimeOffset]::Parse($data.UTC_END)) {
                throw "CASE_15 exit record does not match the session: $path"
            }
        }
        [ordered]@{Path=$path;Sha256=(Hash $path);FinishStatus=$finishStatus;Data=$data}
    }
    $first = @($manifests)[0].Data
    foreach ($field in 'GIT_HEAD','JAR_SHA256','BARITONE_JAR_SHA256','FABRIC_API_JAR_SHA256','PROFILE_NAME') {
        if (!$first.$field -or @($manifests | Where-Object { $_.Data.$field -cne $first.$field }).Count) {
            throw "Session manifests disagree on $field."
        }
    }
    if (@($manifests | ForEach-Object { $_.Data.RUN_ID } | Sort-Object -Unique).Count -ne $Sessions.Count -or
        @($manifests | ForEach-Object { $_.Data.SESSION_ID } | Sort-Object -Unique).Count -ne $Sessions.Count) {
        throw 'Campaign session and run IDs must be distinct.'
    }
    $coverage = foreach ($case in (Get-CaseIds (@(1..15) + @(18..27)))) {
        $observations = @(foreach ($manifest in $manifests) {
            foreach ($entry in $manifest.Data.CASE_COVERAGE | Where-Object Case -CEQ $case) {
                [ordered]@{RunId=$manifest.Data.RUN_ID;SessionId=$manifest.Data.SESSION_ID;Result=$entry.Result;Evidence=$entry.Evidence}
            }
        })
        $results = @($observations | ForEach-Object Result)
        $result = if ('FAIL' -in $results) { 'FAIL' }
                  elseif ('PASS' -in $results) { 'PASS' } else { 'NOT_VERIFIED' }
        [ordered]@{Case=$case;Result=$result;Sessions=$observations}
    }
    [IO.Directory]::CreateDirectory($runPath) | Out-Null
    Write-Json (Join-Path $runPath 'campaign.json') ([ordered]@{
        GIT_HEAD=$first.GIT_HEAD;JAR_SHA256=$first.JAR_SHA256;BARITONE_JAR_SHA256=$first.BARITONE_JAR_SHA256
        FABRIC_API_JAR_SHA256=$first.FABRIC_API_JAR_SHA256;PROFILE_NAME=$first.PROFILE_NAME
        SESSIONS=@($manifests | ForEach-Object {
            [ordered]@{Path=$_.Path;Sha256=$_.Sha256;RunId=$_.Data.RUN_ID;FinishStatus=$_.FinishStatus}
        })
        CASE_COVERAGE=@($coverage)
    })
    return
}

function Find-GameProcess([string]$Profile) {
    $profileMatch = [regex]::Escape($Profile.Replace('\','/'))
    $matches = @(Get-CimInstance Win32_Process -Filter "Name='java.exe' OR Name='javaw.exe'" |
        Where-Object {
            $_.CommandLine -and
            $_.CommandLine -match '(?:^|\s)net\.fabricmc\.loader\.impl\.launch\.knot\.KnotClient(?:\s|$)' -and
            $_.CommandLine.Replace('\','/') -match ('(?:^|\s)--gameDir\s+(?:"' + $profileMatch + '/?"|' + $profileMatch + '/?)(?:\s|$)')
        })
    $matches
}

function Game-LogInventory([string[]]$Lines) {
    $heading = @($Lines | Select-String 'Loading (\d+) mods:\s*$')
    if ($heading.Count -ne 1) { throw 'Expected exactly one Fabric Loader inventory in latest.log.' }
    $declared = [int]$heading[0].Matches[0].Groups[1].Value
    $entries = [Collections.Generic.List[object]]::new()
    for ($i=$heading[0].LineNumber; $i -lt $Lines.Count; $i++) {
        $line = $Lines[$i]
        if ($line -notmatch '^\s*(?:\|\s+)*([-]|[\\|]--)\s+([a-z][a-z0-9_-]*)\s+(\S+)\s*$') { break }
        $nested = $Matches[1] -ne '-'
        $id = $Matches[2]
        $version = $Matches[3]
        if (!$nested -and $id -notin @('mcaicore','baritone','fabric-api','fabricloader','java','minecraft')) {
            throw "Unexpected top-level Loader entry: $id"
        }
        if ($id -eq 'mcpfabric') { throw 'mcpfabric detected in Loader inventory.' }
        $entries.Add([ordered]@{Id=$id;Version=$version;Nested=$nested})
    }
    foreach ($expected in @('mcaicore','baritone','fabric-api','fabricloader','minecraft')) {
        if (@($entries | Where-Object Id -eq $expected).Count -ne 1) { throw "Missing or repeated Loader entry: $expected" }
    }
    $unique = @($entries | Group-Object { $_.Id } | ForEach-Object {
        $versions = @($_.Group | ForEach-Object { $_.Version } | Sort-Object -Unique)
        if ($versions.Count -ne 1) { throw "Conflicting versions of Loader entry $($_.Name)." }
        $_.Group | Sort-Object { $_.Nested } | Select-Object -First 1
    })
    if ($unique.Count -ne $declared) { throw "Loader declared $declared mods, parsed $($unique.Count) unique IDs." }
    $unique
}

$statePath = Join-Path $runPath 'start.json'
$rawPath = Join-Path $runPath 'raw'
$coveragePath = Join-Path $runPath 'case-coverage.json'
$exitPath = Join-Path $rawPath 'process-exit.json'
$threadPath = Join-Path $rawPath 'threads-before-quit.txt'

if ($Action -in 'Check','Start') {
    if (!$ProfilePath -or !$LoaderJar -or !$ExpectedJarSha256 -or !$BuildHead) {
        throw 'Check and Start need -ProfilePath, -LoaderJar, -ExpectedJarSha256 and -BuildHead.'
    }
    if ($ExpectedJarSha256 -notmatch '^[a-f0-9]{64}$' -or $BuildHead -notmatch '^[a-f0-9]{40}$') {
        throw 'Supply the full build JAR SHA-256 and build commit.'
    }
    if (Test-Path -LiteralPath $runPath) { throw 'Use a new run directory.' }
    $profile = (Resolve-Path -LiteralPath $ProfilePath).Path.TrimEnd('\','/')
    $profileItem = Get-Item -LiteralPath $profile
    if (!$profileItem.PSIsContainer) { throw 'ProfilePath must be a launcher game directory.' }
    if (@(Find-GameProcess $profile).Count) { throw 'The selected profile already has a running client.' }
    $head = Invoke-Git @('rev-parse','HEAD')
    if (@(Invoke-Git @('status','--porcelain')).Count) { throw 'The run requires a clean checkout.' }
    if (!$ReleaseCandidate -and (Invoke-Git @('branch','--show-current')) -ne 'stage-c') {
        throw 'Historical J7 runs require stage-c. Use -ReleaseCandidate for a candidate preflight.'
    }
    $codeDiff = @(Invoke-Git @('diff','--name-only',$BuildHead,$head,'--','.',' :(exclude)docs'.Trim()))
    if ($codeDiff.Count) { throw 'HEAD and the supplied build commit differ outside docs.' }
    Invoke-Git @('merge-base','--is-ancestor',$BuildHead,$head) | Out-Null
    $coreVersion = '0.3.0-dev'
    $baritoneVersion = '1.20.0'
    $baritoneSha = '49adfc063cfbfd0b6f08e9d814359807baa2d1768c0d39d6c5968268547cbca6'
    if ($ReleaseCandidate) {
        $versions = Get-Content -Raw -LiteralPath (Join-Path $repo 'fabric/gradle.properties') | ConvertFrom-StringData
        $coreVersion = $versions.mod_version
        $baritoneVersion = $versions.baritone_version
        $pin = (Get-Content -Raw -LiteralPath (Join-Path $repo 'fabric/libs/baritone-api.sha256')).Trim() -split '\s+'
        if ($pin.Count -ne 2 -or $pin[0] -notmatch '^[a-f0-9]{64}$' -or
            $pin[1] -cne "baritone-api-fabric-$baritoneVersion.jar") { throw 'Invalid candidate Baritone pin.' }
        $baritoneSha = $pin[0]
    }
    $buildJar = Join-Path $repo "fabric/build/libs/mcaicore-$coreVersion.jar"
    $installedJar = Join-Path $profile "mods/mcaicore-$coreVersion.jar"
    if ((Hash $buildJar) -ne $ExpectedJarSha256 -or (Hash $installedJar) -ne $ExpectedJarSha256) {
        throw 'Build and installed JARs must both match the pinned build SHA-256.'
    }
    $mods = @(Get-ChildItem -LiteralPath (Join-Path $profile 'mods') -Force)
    if ($mods.Count -ne 3 -or @($mods | Where-Object { $_.PSIsContainer -or $_.Extension -ne '.jar' }).Count) {
        throw 'The minimal mods directory must contain exactly three JARs.'
    }
    $allow = @{
        'mcaicore' = @{Version=$coreVersion;Sha=$ExpectedJarSha256}
        'baritone' = @{Version=$baritoneVersion;Sha=$baritoneSha}
        'fabric-api' = @{Version='0.166.2+26.3';Sha='e8acacc7836f39237c83c2a664b039647ee36f93822797acc40cda44666002ea'}
    }
    $verified = [ordered]@{}
    foreach ($mod in $mods) {
        $metadata = Read-ArchiveJson $mod.FullName 'fabric.mod.json'
        $expected = $allow[$metadata.id]
        if ($null -eq $expected -or $verified.Contains($metadata.id) -or
            $metadata.version -ne $expected.Version -or (Hash $mod.FullName) -ne $expected.Sha) {
            throw "Unapproved, duplicate, or mismatched mod: $($mod.Name)"
        }
        $verified.Add($metadata.id,[ordered]@{Version=$metadata.version;Path=$mod.FullName;Sha256=$expected.Sha})
    }
    $loader = (Resolve-Path -LiteralPath $LoaderJar).Path
    $loaderMeta = Read-ArchiveJson $loader 'fabric.mod.json'
    if ($loaderMeta.id -ne 'fabricloader' -or $loaderMeta.version -ne '0.20.1') { throw 'Expected Fabric Loader 0.20.1.' }
    $verified.Add('fabricloader',[ordered]@{Version=$loaderMeta.version;Path=$loader;Sha256=(Hash $loader)})

    $caseIds = @(Get-CaseIds $CaseNumber)
    if ($Action -eq 'Check') {
        Write-Host "Verified $profile, three pinned mods, Fabric Loader $($loaderMeta.version), build and installed JAR $ExpectedJarSha256."
        return
    }

    $logSource = Join-Path $profile 'logs/latest.log'
    $priorHash = if (Test-Path -LiteralPath $logSource) { Hash $logSource } else { $null }
    [IO.Directory]::CreateDirectory($rawPath) | Out-Null
    $beforeExit = Join-Path $rawPath 'screenshots'
    [IO.Directory]::CreateDirectory($beforeExit) | Out-Null
    $cases = @($caseIds | ForEach-Object { [ordered]@{Case=$_;Result='NOT_VERIFIED';Evidence=@()} })
    Write-Json $coveragePath $cases
    Write-Json $statePath ([ordered]@{
        RUN_ID=[guid]::NewGuid().ToString()
        UTC_START=[DateTimeOffset]::UtcNow.ToString('o')
        GIT_HEAD=$head; BUILD_HEAD=$BuildHead; GIT_STATUS_PORCELAIN_EMPTY='yes'
        PROFILE_PATH=$profile; PROFILE_NAME=$profileItem.Name
        JAR_PATH=$installedJar; JAR_SHA256=(Hash $installedJar)
        BUILD_LIBS_JAR_SHA256=(Hash $buildJar); JAR_MATCH='yes'
        LOG_SOURCE_PATH=$logSource; PREVIOUS_LOG_HASH=$priorHash; VERIFIED_JARS=$verified; CASE_IDS=$caseIds
    })
    Write-Host "Preflight recorded in $statePath. Start the prepared profile manually."
    return
}

if (!(Test-Path -LiteralPath $statePath -PathType Leaf)) { throw 'Run Start first.' }
$state = Get-Content -Raw -LiteralPath $statePath | ConvertFrom-Json -DateKind String
if ($Action -eq 'Locate') {
    $matching = @(Find-GameProcess $state.PROFILE_PATH)
    if ($matching.Count -ne 1) { throw 'The profile did not match exactly one Java KnotClient with --gameDir.' }
    [pscustomobject]@{PID=$matching[0].ProcessId;Profile=$state.PROFILE_PATH}
    return
}
if ($Action -eq 'BeforeExit') {
    if ($GamePid -le 0) { throw 'BeforeExit needs -GamePid.' }
    if ((Test-Path -LiteralPath $threadPath) -or (Test-Path -LiteralPath $exitPath)) { throw 'The one observation was already started.' }
    $matching = @(Find-GameProcess $state.PROFILE_PATH)
    if ($matching.Count -ne 1 -or $matching[0].ProcessId -ne $GamePid) {
        throw 'PID did not uniquely match a local Java KnotClient with the exact profile --gameDir.'
    }
    $started = [DateTimeOffset]::Parse($state.UTC_START)
    $process = Get-Process -Id $GamePid
    if ([DateTimeOffset]$process.StartTime -lt $started) { throw 'Selected process predates this run.' }
    $null = $process.Handle
    if ($JcmdPath) {
        $jcmd = Get-Item -LiteralPath $JcmdPath
        if ($jcmd.Name -ne 'jcmd.exe' -or $jcmd.PSIsContainer) { throw 'Choose jcmd.exe from the local OpenJDK.' }
        $threadUtc = [DateTimeOffset]::UtcNow.ToString('o')
        $dump = & $jcmd.FullName $GamePid Thread.print -l 2>&1
        $attachCode = $LASTEXITCODE
        [IO.File]::WriteAllLines($threadPath,[string[]]@($dump),[Text.UTF8Encoding]::new($false))
        $dumpText = Get-Content -Raw -LiteralPath $threadPath
        $headers = [regex]::Matches($dumpText,'(?m)^"(?<name>[^"\r\n]+)"[^\r\n]*')
        $threads = for ($i=0; $i -lt $headers.Count; $i++) {
            $header = $headers[$i]
            if ($header.Value -match '^"[^"]+"\s+#\d+\s+(?:\[\d+\]\s+)?daemon\s+prio=') { continue }
            if ($header.Value -notmatch '^"[^"]+"\s+#\d+') { continue }
            $end = if ($i+1 -lt $headers.Count) { $headers[$i+1].Index } else { $dumpText.Length }
            $block = $dumpText.Substring($header.Index,$end-$header.Index)
            $frames = @($block -split '\r?\n' | Where-Object { $_ -match '^\s+at .*(?:baritone\.|dev\.mcaicore\.|dev\.mcpfabric\.|net\.fabricmc\.|net\.minecraft\.)' })
            [ordered]@{Name=$header.Groups['name'].Value;Header=$header.Value;Owner='NOT_VERIFIED';FrameClues=$frames}
        }
        Write-Json (Join-Path $rawPath 'threads-before-quit-summary.json') ([ordered]@{
            PID=$GamePid;UTC=$threadUtc;Capture='PRE_GUI_QUIT';JcmdExitCode=$attachCode
            ThreadHeaders=$headers.Count;NonDaemon=@($threads)
        })
        if ($attachCode -ne 0 -or $headers.Count -eq 0) { Write-Warning 'No usable Thread.print inventory. Raw output retained.' }
    }
    Write-Host 'Exit observer armed. Quit Game through the GUI. The collector will record the exit.'
    $process.WaitForExit()
    Write-Json $exitPath ([ordered]@{
        PID=$GamePid;ExitCode=$process.ExitCode;UTC_END=([DateTimeOffset]::UtcNow.ToString('o'))
    })
    return
}

$hasExitRecord = Test-Path -LiteralPath $exitPath -PathType Leaf
if (@(Find-GameProcess $state.PROFILE_PATH).Count) { throw 'The client is still active.' }
$gitStatus = @(Invoke-Git @('status','--porcelain','--untracked-files=all','--no-renames'))
$identityChanges = $gitStatus
if (!$hasExitRecord) {
    # Allow evidence and test work after a failed collection; all identity checks still apply.
    $identityChanges = @(Invoke-Git @('status','--porcelain','--untracked-files=all','--no-renames','--','.',
        ':(exclude)tools/C3-Evidence.ps1',':(exclude)tools/Test-C3-Evidence.ps1',
        ':(exclude)src/test',':(exclude)fabric/src/test',':(exclude)docs'))
}
if ((Invoke-Git @('rev-parse','HEAD')) -ne $state.GIT_HEAD -or $identityChanges.Count) {
    throw 'Repository identity changed during the run.'
}
foreach ($jar in $state.VERIFIED_JARS.PSObject.Properties.Value) {
    if ((Hash $jar.Path) -ne $jar.Sha256) { throw "Mod changed during the run: $($jar.Path)" }
}
$buildJar = Join-Path $repo "fabric/build/libs/mcaicore-$($state.VERIFIED_JARS.mcaicore.Version).jar"
if ((Hash $buildJar) -ne $state.BUILD_LIBS_JAR_SHA256) { throw 'Build JAR changed during run.' }

$exitRecord = $null
$utcEnd = $null
$utcStart = [DateTimeOffset]::Parse($state.UTC_START)
if ($hasExitRecord) {
    $exitRecord = Get-Content -Raw -LiteralPath $exitPath | ConvertFrom-Json -DateKind String
    $utcEnd = [DateTimeOffset]::Parse($exitRecord.UTC_END)
    if ($utcEnd -lt $utcStart -or $exitRecord.PID -le 0 -or $null -eq $exitRecord.ExitCode) {
        throw 'Invalid observed process exit.'
    }
}
$sourceHash = Hash $state.LOG_SOURCE_PATH
$sourceItem = Get-Item -LiteralPath $state.LOG_SOURCE_PATH
if ($sourceHash -eq $state.PREVIOUS_LOG_HASH -or [DateTimeOffset]$sourceItem.LastWriteTimeUtc -lt $utcStart -or
    ($hasExitRecord -and [DateTimeOffset]$sourceItem.LastWriteTimeUtc -gt $utcEnd.AddSeconds(5))) {
    throw 'latest.log is stale or outside the observed run interval.'
}
if ($ReviewedLogPath -and (Hash $ReviewedLogPath) -ne $sourceHash) { throw 'Reviewed log hash mismatch.' }
$archives = Join-Path $runPath 'raw-evidence.zip'
$sidecar = Join-Path $runPath 'sidecar.json'
if ((Test-Path -LiteralPath $archives) -or (Test-Path -LiteralPath $sidecar)) { throw 'Archive or sidecar already exists.' }
$copy = Join-Path $rawPath "c3-$($state.RUN_ID).log"

$lines = @(Get-Content -LiteralPath $state.LOG_SOURCE_PATH)
$inventory = @(Game-LogInventory $lines)
foreach ($id in $state.VERIFIED_JARS.PSObject.Properties.Name) {
    $entry = @($inventory | Where-Object Id -ceq $id)
    if ($entry.Count -ne 1 -or $entry[0].Version -ne $state.VERIFIED_JARS.$id.Version) { throw "Loader version mismatch: $id" }
}
if (@($inventory | Where-Object { $_.Id -eq 'minecraft' -and $_.Version -eq '26.3' }).Count -ne 1) { throw 'Expected Minecraft 26.3.' }
$sessionIds = @([regex]::Matches(($lines -join [char]10),'MCAICORE .*?sessionId=([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})') |
    ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique)
if ($sessionIds.Count -ne 1) { throw 'The run must bind to exactly one MCAICORE session.' }

$coverage = @(Get-Content -Raw -LiteralPath $coveragePath | ConvertFrom-Json)
$caseIds = if ($state.PSObject.Properties['CASE_IDS']) { @($state.CASE_IDS) } else { @(Get-CaseIds (1..15)) }
if (($coverage.Case -join ',') -cne ($caseIds -join ',')) { throw 'Coverage must list the cases recorded at Start exactly once and in order.' }
foreach ($case in $coverage) {
    if ($case.Case -eq 'CASE_15' -and $case.Result -eq 'PASS' -and !$hasExitRecord) {
        throw 'CASE_15 PASS requires an observed exit.'
    }
    if ($case.Result -notin @('PASS','FAIL','NOT_VERIFIED')) { throw "Invalid coverage result for $($case.Case)" }
    if ($case.Result -ne 'NOT_VERIFIED' -and !@($case.Evidence | Where-Object { $_ -is [string] -and $_.Trim() }).Count) {
        throw "Provide actual evidence references for $($case.Case)."
    }
}
if (!(Test-Path -LiteralPath $copy)) { [IO.File]::Copy($state.LOG_SOURCE_PATH,$copy,$false) }
$copyHash = Hash $copy
if ($copyHash -ne $sourceHash -or (Hash $state.LOG_SOURCE_PATH) -ne $sourceHash) { throw 'Log copy hash mismatch.' }
if ($ReviewedLogPath) {
    $reviewedCopy = Join-Path $rawPath ([IO.Path]::GetFileName($ReviewedLogPath))
    if (!(Test-Path -LiteralPath $reviewedCopy)) { [IO.File]::Copy($ReviewedLogPath,$reviewedCopy,$false) }
    if ((Hash $reviewedCopy) -ne $copyHash) { throw 'Archived reviewed log hash mismatch.' }
}
$matchingReports = @()
$crashDirectory = Join-Path $state.PROFILE_PATH 'crash-reports'
if ($hasExitRecord -and (Test-Path -LiteralPath $crashDirectory)) {
    $matchingReports = @(Get-ChildItem -LiteralPath $crashDirectory -File -Filter 'crash-*-client.txt' |
        Where-Object { [DateTimeOffset]$_.LastWriteTimeUtc -ge $utcStart -and [DateTimeOffset]$_.LastWriteTimeUtc -le $utcEnd.AddSeconds(5) })
    foreach ($crash in $matchingReports) { [IO.File]::Copy($crash.FullName,(Join-Path $rawPath $crash.Name),$false) }
}
if ($hasExitRecord) {
    Write-Json (Join-Path $rawPath 'shutdown-observations.json') ([ordered]@{
        ExitCode=$exitRecord.ExitCode;CrashReports=@($matchingReports | ForEach-Object Name)
        ThreadDumpScope=$(if (Test-Path -LiteralPath $threadPath -PathType Leaf) { 'PRE_GUI_QUIT' } else { 'NOT_CAPTURED' })
    })
} else {
    Write-Json (Join-Path $rawPath 'finish-failure.json') ([ordered]@{
        Action='Finish';Status='INCOMPLETE';Reason='BEFORE_EXIT_RECORD_MISSING'
        MissingArtifact='raw/process-exit.json'
        PreviousFinishExitCode=$PreviousFinishExitCode
        PreQuitThreadDumpPresent=(Test-Path -LiteralPath $threadPath -PathType Leaf)
        ShutdownVerification='NOT_VERIFIED';ExitCode=$null;ObservedUtcEnd=$null
        LogLastWriteUtc=$sourceItem.LastWriteTimeUtc.ToString('o')
    })
}
Copy-Item -LiteralPath $statePath,$coveragePath -Destination $rawPath
Write-Json (Join-Path $rawPath 'log-markers.json') @(Get-EvidenceMarkers $lines)
$manifest = Join-Path $rawPath 'manifest.json'
$payload = @(Get-ChildItem -LiteralPath $rawPath -Recurse -File -Force |
    Where-Object FullName -ne $manifest | Sort-Object FullName | ForEach-Object {
        [ordered]@{Path=[IO.Path]::GetRelativePath($rawPath,$_.FullName).Replace('\','/');Bytes=$_.Length;Sha256=(Hash $_.FullName)}
    })
Write-Json $manifest ([ordered]@{Algorithm='SHA256';Files=$payload})
[IO.Compression.ZipFile]::CreateFromDirectory($rawPath,$archives)
Write-Json $sidecar ([ordered]@{
    RUN_ID=$state.RUN_ID; SESSION_ID=$sessionIds[0]; UTC_START=$state.UTC_START
    UTC_END=$(if ($hasExitRecord) { $exitRecord.UTC_END })
    LOG_LAST_WRITE_UTC=$sourceItem.LastWriteTimeUtc.ToString('o')
    FINISH_STATUS=$(if ($hasExitRecord) { 'COMPLETE' } else { 'INCOMPLETE' })
    RECONSTRUCTED=$(if ($hasExitRecord) { 'NO' } else { 'YES' })
    BEFORE_EXIT_OBSERVED=$hasExitRecord
    PROCESS_EXIT_JSON=$(if ($hasExitRecord) { 'PRESENT' } else { 'ABSENT' })
    FINISH_GIT_STATUS=$gitStatus
    GIT_HEAD=$state.GIT_HEAD; GIT_STATUS_PORCELAIN_EMPTY=$state.GIT_STATUS_PORCELAIN_EMPTY
    JAR_PATH=$state.JAR_PATH; JAR_SHA256=$state.JAR_SHA256; BUILD_LIBS_JAR_SHA256=$state.BUILD_LIBS_JAR_SHA256
    BARITONE_JAR_SHA256=$state.VERIFIED_JARS.baritone.Sha256
    FABRIC_API_JAR_SHA256=$state.VERIFIED_JARS.'fabric-api'.Sha256
    JAR_MATCH=$state.JAR_MATCH; MOD_COUNT=$inventory.Count; MOD_LIST=$inventory; PROFILE_NAME=$state.PROFILE_NAME
    LOG_SOURCE_PATH=$state.LOG_SOURCE_PATH; LOG_COPY_PATH=$copy; LOG_SHA256=$sourceHash; LOG_COPY_SHA256=$copyHash
    ARCHIVE_PATH=$archives; ARCHIVE_SHA256=(Hash $archives)
    MANIFEST_ENTRY='manifest.json'; MANIFEST_SHA256=(Hash $manifest); CASE_COVERAGE=$coverage
})
if (!$hasExitRecord) { Write-Warning 'Saved incomplete evidence. BeforeExit process observation is missing.' }
Write-Host "Wrote $sidecar. Results are taken from the explicitly reviewed case-coverage.json."
