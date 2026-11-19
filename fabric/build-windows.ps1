# Windows PowerShell 5.1+; run from any directory.
# Never marks a preflight or download as a successful Fabric compile.
$ErrorActionPreference = 'Stop'
$Here = Split-Path -Parent $MyInvocation.MyCommand.Path
$Checks = Join-Path (Split-Path $Here -Parent) 'checks'
New-Item -ItemType Directory -Force -Path $Checks | Out-Null
$Log = Join-Path $Checks 'fabric-gradle-windows.log'
Start-Transcript -Path $Log -Force | Out-Null
try {
    Set-Location $Here
    Write-Host 'MCAICORE_BUILD_STATUS=STARTED'
    if (-not $env:JAVA_HOME) { throw 'BLOCKED: set JAVA_HOME to a complete JDK 25 (not only a JRE).' }
    $Java = Join-Path $env:JAVA_HOME 'bin\java.exe'
    $Javac = Join-Path $env:JAVA_HOME 'bin\javac.exe'
    if (-not (Test-Path $Java) -or -not (Test-Path $Javac)) { throw 'BLOCKED: JDK 25 binaries missing.' }
    # Java writes -version to stderr. Capture it without PowerShell 5.1's
    # NativeCommandError behavior when $ErrorActionPreference is Stop.
    function Read-NativeVersion([string]$Exe) {
        $Info = New-Object System.Diagnostics.ProcessStartInfo
        $Info.FileName = $Exe
        $Info.Arguments = '-version'
        $Info.UseShellExecute = $false
        $Info.RedirectStandardError = $true
        $Info.RedirectStandardOutput = $true
        $Process = [System.Diagnostics.Process]::Start($Info)
        $Stderr = $Process.StandardError.ReadToEnd()
        $Stdout = $Process.StandardOutput.ReadToEnd()
        $Process.WaitForExit()
        if ($Process.ExitCode -ne 0) { throw "Version check failed for $Exe" }
        return ($Stdout + $Stderr).Trim()
    }
    $RuntimeVersion = Read-NativeVersion $Java
    $CompilerVersion = Read-NativeVersion $Javac
    Write-Host $RuntimeVersion
    Write-Host $CompilerVersion
    if ($RuntimeVersion -notmatch '"25([.\"+])' -or $CompilerVersion -notmatch '^javac 25([. +]|$)') {
        throw 'BLOCKED: both Java runtime and compiler must be version 25.'
    }
    $Wrapper = Join-Path $Here 'gradlew.bat'
    if (Test-Path $Wrapper) { $Gradle = $Wrapper }
    else {
        $Found = Get-Command gradle -ErrorAction SilentlyContinue
        if (-not $Found) { throw 'BLOCKED: install Gradle 9.x or add a real Gradle wrapper.' }
        $Gradle = $Found.Source
    }
    $GradleVersion = & $Gradle --version
    if ($LASTEXITCODE -ne 0) { throw 'Gradle --version failed.' }
    $GradleVersion | ForEach-Object { Write-Host $_ }
    if (($GradleVersion -join "`n") -notmatch '(?m)^Gradle 9\.') { throw 'BLOCKED: Gradle 9.x required.' }

    $Jar = Join-Path $Here 'libs\baritone-api-fabric-1.20.0.jar'
    if (-not (Test-Path $Jar)) {
        $Url = 'https://github.com/cabaletta/baritone/releases/download/v1.20.0/baritone-api-fabric-1.20.0.jar'
        $Temp = "$Jar.part"
        try {
            Invoke-WebRequest -Uri $Url -OutFile $Temp -UseBasicParsing
            $Actual = (Get-FileHash -Algorithm SHA256 -Path $Temp).Hash.ToLowerInvariant()
            $Expected = '49adfc063cfbfd0b6f08e9d814359807baa2d1768c0d39d6c5968268547cbca6'
            if ($Actual -ne $Expected) { throw 'BLOCKED: Baritone SHA256 mismatch.' }
            Move-Item -Force -Path $Temp -Destination $Jar
        } finally { if (Test-Path $Temp) { Remove-Item $Temp -Force } }
    }
    $Hash = (Get-FileHash -Algorithm SHA256 -Path $Jar).Hash.ToLowerInvariant()
    if ($Hash -ne '49adfc063cfbfd0b6f08e9d814359807baa2d1768c0d39d6c5968268547cbca6') {
        throw 'BLOCKED: existing Baritone JAR SHA256 mismatch.'
    }

    & $Gradle --no-daemon --stacktrace clean compileJava compileClientJava build
    if ($LASTEXITCODE -ne 0) { throw "Gradle failed with exit code $LASTEXITCODE" }
    Write-Host 'MCAICORE_BUILD_STATUS=SUCCESS_REAL_GRADLE'
} catch {
    Write-Host "MCAICORE_BUILD_STATUS=BLOCKED_OR_FAILED: $_"
    exit 1
} finally {
    Stop-Transcript | Out-Null
}
