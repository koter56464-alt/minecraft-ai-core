# Generate Gradle's OFFICIAL wrapper on Windows using local Gradle 9.x.
$ErrorActionPreference = 'Stop'
$Project = Split-Path -Parent $MyInvocation.MyCommand.Path
$Gradle = Get-Command gradle -ErrorAction Stop
$Version = & $Gradle.Source --version
if ($LASTEXITCODE -ne 0 -or ($Version -join "`n") -notmatch '(?m)^Gradle 9\.') {
    throw 'Gradle 9.x must be installed to generate an official wrapper.'
}
$Temp = Join-Path ([System.IO.Path]::GetTempPath()) ("mcaicore-wrapper-" + [guid]::NewGuid())
New-Item -ItemType Directory -Path $Temp | Out-Null
try {
    Set-Content -Path (Join-Path $Temp 'settings.gradle') -Value 'rootProject.name = "bootstrap-wrapper"'
    Set-Content -Path (Join-Path $Temp 'build.gradle') -Value ''
    Push-Location $Temp
    try {
        & $Gradle.Source --no-daemon wrapper --gradle-version 9.8.1 --distribution-type bin --gradle-distribution-sha256-sum dce76f55f8e251a3a1f130eb120f30b3d271de2b76c9b0729d316b5a1b6dc01f --no-validate-url
        if ($LASTEXITCODE -ne 0) { throw 'Official Gradle wrapper generation failed.' }
    } finally { Pop-Location }
    Copy-Item (Join-Path $Temp 'gradlew') $Project -Force
    Copy-Item (Join-Path $Temp 'gradlew.bat') $Project -Force
    $Destination = Join-Path $Project 'gradle\wrapper'
    New-Item -ItemType Directory -Force -Path $Destination | Out-Null
    Copy-Item (Join-Path $Temp 'gradle\wrapper\gradle-wrapper.jar') $Destination -Force
    Copy-Item (Join-Path $Temp 'gradle\wrapper\gradle-wrapper.properties') $Destination -Force
    Get-FileHash -Algorithm SHA256 (Join-Path $Destination 'gradle-wrapper.jar')
    Write-Host 'Official Gradle wrapper 9.8.1 generated.'
} finally {
    Remove-Item $Temp -Recurse -Force -ErrorAction SilentlyContinue
}
