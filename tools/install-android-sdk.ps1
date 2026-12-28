# Installs the Android SDK where Android Studio keeps it, so every tool on this computer shares one copy,
# and points ANDROID_HOME and PATH at it. Running it accepts the Android SDK licence.
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$latest = Join-Path $sdk 'cmdline-tools\latest'
$repository = 'https://dl.google.com/android/repository'

if (-not (Test-Path "$latest\bin\sdkmanager.bat")) {
    $name = 'commandlinetools-win-17093898_latest.zip'
    $work = Join-Path $env:TEMP "android-sdk-$([guid]::NewGuid().ToString('N'))"
    New-Item -ItemType Directory -Force "$work\unpacked", "$sdk\cmdline-tools" | Out-Null
    Write-Host "Downloading $name"
    Invoke-WebRequest "$repository/$name" -OutFile "$work\$name" -UseBasicParsing

    [xml]$index = (Invoke-WebRequest "$repository/repository2-3.xml" -UseBasicParsing).Content
    $archive = $index.'sdk-repository'.remotePackage | ForEach-Object { $_.archives.archive } |
        Where-Object { $_.complete.url -eq $name } | Select-Object -First 1
    $want = $archive.complete.checksum
    if ($want -isnot [string]) { $want = $want.'#text' }
    $algorithm = if ($want.Length -eq 64) { 'SHA256' } else { 'SHA1' }
    if ((Get-FileHash "$work\$name" -Algorithm $algorithm).Hash -ne $want) { throw "Checksum of $name does not match" }

    Expand-Archive "$work\$name" "$work\unpacked"
    Move-Item "$work\unpacked\cmdline-tools" $latest
    Remove-Item -Recurse -Force $work
}

Write-Host 'Installing platform-tools, platform 36 and build-tools 36'
# The command line tools now hand over to the "android" CLI; usage metrics stay off.
$cli = "$latest\bin\android.exe"
& $cli --no-metrics "--sdk=$sdk" sdk install platform-tools platforms/android-36 build-tools/36.0.0
& $cli --no-metrics "--sdk=$sdk" sdk list
foreach ($part in 'platform-tools\adb.exe', 'platforms\android-36\android.jar', 'build-tools\36.0.0\aapt2.exe') {
    if (-not (Test-Path "$sdk\$part")) { throw "Missing after install: $part" }
}

[Environment]::SetEnvironmentVariable('ANDROID_HOME', $sdk, 'User')
$path = [Environment]::GetEnvironmentVariable('Path', 'User')
$tools = "$sdk\platform-tools"
if (($path -split ';') -notcontains $tools) {
    [Environment]::SetEnvironmentVariable('Path', ($path.TrimEnd(';') + ';' + $tools), 'User')
}
Write-Host "ANDROID SDK READY: $sdk"
