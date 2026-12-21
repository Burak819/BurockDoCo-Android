# Creates the key that signs every release of the Android app. Run it once, in a terminal window:
#
#   powershell -ExecutionPolicy Bypass -File scripts\create-signing-key.ps1
#
# It asks for a new password twice (nothing is shown while typing) and writes, outside the repository:
#   %USERPROFILE%\.burockdoco-android\release.jks        the key
#   %USERPROFILE%\.burockdoco-android\release.password   the password, encrypted with Windows DPAPI: only this Windows
#                                                        user on this computer can read it
# The password goes to keytool alone, as an environment variable of that one process. It is never printed.
# An existing key is never overwritten: phones refuse an update that is signed with another key.
#
# On a new computer, copy release.jks from the backup and save its password again with -PasswordOnly.

param(
    [string]$Folder = "$env:USERPROFILE\.burockdoco-android",
    [switch]$PasswordOnly
)

$ErrorActionPreference = "Stop"
$keyFile = Join-Path $Folder "release.jks"
$passwordFile = Join-Path $Folder "release.password"
$alias = "burockdoco"

$keytool = @("$env:JAVA_HOME\bin\keytool.exe", (Get-Command keytool.exe -ErrorAction SilentlyContinue).Source) |
    Where-Object { $_ -and (Test-Path -LiteralPath $_) } | Select-Object -First 1
if (-not $keytool) { throw "keytool.exe was not found. Install a JDK or set JAVA_HOME." }

function ConvertFrom-Secure([securestring]$Secure) { (New-Object System.Net.NetworkCredential("", $Secure)).Password }

# Runs keytool with the password in the environment of that one process, not of this session.
function Invoke-Keytool([string]$Arguments, [securestring]$Password) {
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $keytool
    $psi.Arguments = $Arguments
    $psi.UseShellExecute = $false
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $psi.EnvironmentVariables["DOCO_KEYSTORE_PASSWORD"] = ConvertFrom-Secure $Password
    $p = [System.Diagnostics.Process]::Start($psi)
    $psi.EnvironmentVariables.Remove("DOCO_KEYSTORE_PASSWORD")
    $errors = $p.StandardError.ReadToEndAsync()
    $output = $p.StandardOutput.ReadToEnd()
    $p.WaitForExit()
    if ($p.ExitCode -ne 0) { throw "keytool failed: $output $($errors.Result)" }
    return $output
}

if ($PasswordOnly) {
    if (-not (Test-Path -LiteralPath $keyFile)) { throw "$keyFile is missing. Copy it from the backup first." }
} elseif (Test-Path -LiteralPath $keyFile) {
    throw "$keyFile exists already and is not replaced. (To save its password again: -PasswordOnly)"
}

while ($true) {
    $password = Read-Host -AsSecureString "Password of the signing key (at least 12 characters)"
    if ($password.Length -lt 12 -and -not $PasswordOnly) { Write-Host "Too short, at least 12 characters."; continue }
    if ($PasswordOnly) { break }
    $again = Read-Host -AsSecureString "The same password again"
    if ((ConvertFrom-Secure $password) -ceq (ConvertFrom-Secure $again)) { break }
    Write-Host "The two passwords are different, try again."
}

New-Item -ItemType Directory -Force $Folder | Out-Null
if (-not $PasswordOnly) {
    # 100 years: Android checks no expiry date, but a certificate has to have one.
    Invoke-Keytool "-genkeypair -keystore `"$keyFile`" -storetype PKCS12 -alias $alias -keyalg RSA -keysize 4096 -validity 36500 -dname `"CN=Burock DoCo`" -storepass:env DOCO_KEYSTORE_PASSWORD -keypass:env DOCO_KEYSTORE_PASSWORD" $password | Out-Null
}
# Fails when the password does not open the key.
$listing = Invoke-Keytool "-list -v -keystore `"$keyFile`" -alias $alias -storepass:env DOCO_KEYSTORE_PASSWORD" $password
$password | ConvertFrom-SecureString | Set-Content -LiteralPath $passwordFile -Encoding ascii

if ($listing -notmatch 'SHA256:\s*([0-9A-F:]{95})') { throw "keytool did not tell the certificate's SHA-256." }
$fingerprint = $Matches[1].Replace(":", "").ToLowerInvariant()
Write-Host ""
Write-Host "Ready: $keyFile"
Write-Host "Certificate SHA-256 (public, belongs into AppUpdater.kt): $fingerprint"
Write-Host "Now back up the key AND the password, see 'Signing key' in RELEASING.md."
