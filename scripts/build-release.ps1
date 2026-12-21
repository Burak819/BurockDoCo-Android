# Builds the signed release APK and the file that tells installed apps about it.
#
#   powershell -ExecutionPolicy Bypass -File scripts\build-release.ps1 -NotesFile whats-new.txt
#
# The notes are the short "what's new" text in the app. The file is UTF-8: first line Turkish, second line English.
#
# Result in dist\:
#   BurockDoCo-Android.apk           for the GitHub Release
#   BurockDoCo-Android.apk.sha256    for the GitHub Release
#   android-latest.json              for the main branch of BurockDoCo-Download, after the Release is out
#
# Signing: the key is %USERPROFILE%\.burockdoco-android\release.jks and its password is release.password next to it
# (encrypted with Windows DPAPI: only this Windows user can read it). The password is handed to the Gradle process
# alone, as an environment variable, and is never printed. Gradle runs without its daemon, without Kotlin's daemon and
# without the configuration cache, so nothing keeps the password after the build.

param(
    [Parameter(Mandatory = $true)][string]$NotesFile,
    [string]$KeyFolder = "$env:USERPROFILE\.burockdoco-android"
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$dist = "$root\dist"
$name = "BurockDoCo-Android.apk"
$downloads = "https://github.com/Burak819/BurockDoCo-Download/releases/download"
$keyFile = Join-Path $KeyFolder "release.jks"
$passwordFile = Join-Path $KeyFolder "release.password"
$utf8 = New-Object System.Text.UTF8Encoding($false)

foreach ($f in $keyFile, $passwordFile) {
    if (-not (Test-Path -LiteralPath $f)) { throw "$f is missing. See 'Signing key' in RELEASING.md." }
}
$lines = @([IO.File]::ReadAllLines((Resolve-Path -LiteralPath $NotesFile).ProviderPath, $utf8) | Where-Object { $_.Trim() })
if ($lines.Count -lt 2) { throw "The notes file needs two lines: Turkish, then English." }

# The certificate that installed apps accept updates from.
$source = [IO.File]::ReadAllText("$root\app\src\main\java\com\burock\doco\engine\AppUpdater.kt")
if ($source -notmatch 'CERTIFICATE = "([0-9a-f]{64})"') { throw "AppUpdater.kt names no certificate." }
$pinned = $Matches[1]

# Runs the Gradle build with the key's password in the environment of that one process, not of this session.
function Invoke-GradleWithKey([string]$Arguments) {
    $secure = (Get-Content -Raw -LiteralPath $passwordFile).Trim() | ConvertTo-SecureString
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = "$env:SystemRoot\System32\cmd.exe"
    $psi.Arguments = "/d /c .\gradlew.bat $Arguments"
    $psi.WorkingDirectory = $root
    $psi.UseShellExecute = $false
    $psi.EnvironmentVariables["DOCO_KEYSTORE"] = $keyFile
    $psi.EnvironmentVariables["DOCO_KEYSTORE_PASSWORD"] = (New-Object System.Net.NetworkCredential("", $secure)).Password
    $p = [System.Diagnostics.Process]::Start($psi)
    $psi.EnvironmentVariables.Remove("DOCO_KEYSTORE_PASSWORD")
    $p.WaitForExit()
    if ($p.ExitCode -ne 0) { throw "The build failed." }
}

$output = "$root\app\build\outputs\apk\release"
if (Test-Path -LiteralPath $output) { Get-ChildItem -LiteralPath $output | Remove-Item -Recurse -Force }
Invoke-GradleWithKey ":app:assembleRelease --no-daemon --no-configuration-cache -Pkotlin.compiler.execution.strategy=in-process"
$apk = "$output\app-release.apk"
if (-not (Test-Path -LiteralPath $apk)) { throw "No signed APK was built." }

# The build's own word is not enough: look at the finished file.
$sdk = ([IO.File]::ReadAllLines("$root\local.properties") | Where-Object { $_ -match '^sdk\.dir=' }) -replace '^sdk\.dir=', '' -replace '\\(.)', '$1'
$tools = (Get-ChildItem "$sdk\build-tools" -Directory | Sort-Object { [version]$_.Name } | Select-Object -Last 1).FullName
$signed = & "$tools\apksigner.bat" verify --print-certs --min-sdk-version 29 $apk
if ($LASTEXITCODE -ne 0) { throw "The APK's signature is not valid." }
$certificates = @($signed | Select-String 'certificate SHA-256 digest: ([0-9a-f]{64})' | ForEach-Object { $_.Matches[0].Groups[1].Value } | Sort-Object -Unique)
if ($certificates.Count -ne 1 -or $certificates[0] -ne $pinned) {
    throw "The APK is signed with $certificates, but AppUpdater.kt expects $pinned. Installed apps would refuse this update."
}
$badging = & "$tools\aapt2.exe" dump badging $apk
$package = $badging | Select-String "^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'"
$id, $code, $version = $package.Matches[0].Groups[1..3].Value
if ($id -ne "com.burock.doco") { throw "Wrong package name: $id" }
if (-not ($badging -contains "native-code: 'arm64-v8a'")) { throw "The APK must hold arm64-v8a programs only." }
if ($badging -match "application-debuggable") { throw "The APK is debuggable." }

# Tags look like android-v1.0 for 1.0.0 and android-v1.0.1 for 1.0.1 (RELEASING.md).
$tag = "android-v" + ($version -replace '^(\d+\.\d+)\.0$', '$1')
New-Item -ItemType Directory -Force $dist | Out-Null
Copy-Item -LiteralPath $apk "$dist\$name" -Force
$sha256 = (Get-FileHash -Algorithm SHA256 -LiteralPath "$dist\$name").Hash.ToLowerInvariant()
[IO.File]::WriteAllText("$dist\$name.sha256", "$sha256  $name`n", $utf8)
$latest = [ordered]@{
    version     = $version
    versionCode = [int]$code
    url         = "$downloads/$tag/$name"
    size        = (Get-Item -LiteralPath "$dist\$name").Length
    sha256      = $sha256
    notes       = [ordered]@{ tr = $lines[0].Trim(); en = $lines[1].Trim() }
}
# No byte order mark: the app cannot read JSON that starts with one.
[IO.File]::WriteAllText("$dist\android-latest.json", ($latest | ConvertTo-Json -Depth 5) + "`n", $utf8)

Write-Host ""
Write-Host "Burock DoCo Android $version ($code), Release tag: $tag"
Write-Host ("  {0} ({1:N1} MB)" -f $name, ($latest.size / 1MB))
Write-Host "  SHA-256 $sha256"
Write-Host "  signed with $pinned"
