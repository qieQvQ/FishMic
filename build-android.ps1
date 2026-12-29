# Windows PowerShell 7, JDK 21, Android SDK 36.
# You may supply all four FISHMIC_* signing variables to use an existing key.
# The default signing identity stays OUTSIDE the project, bound to the Windows user.
$ErrorActionPreference = 'Stop'
$location = Join-Path $env:LOCALAPPDATA 'FishMicBuild'
$localSigning = [string]::IsNullOrEmpty($env:FISHMIC_STORE_FILE)
Push-Location (Join-Path $PSScriptRoot 'android')
try {
    if ($localSigning) {
        $null = New-Item -ItemType Directory -Force -Path $location
        $env:FISHMIC_STORE_FILE = Join-Path $location 'release.p12'
        $env:FISHMIC_KEY_ALIAS = 'fishmic'
        $passwordFile = Join-Path $location 'signing.dpapi'
        $hasKey = Test-Path -LiteralPath $env:FISHMIC_STORE_FILE
        if ($hasKey -and !(Test-Path -LiteralPath $passwordFile)) {
            throw 'Missing signing.dpapi. Restore the original signing files before updating this app.'
        }
        if (!(Test-Path -LiteralPath $passwordFile)) {
            $new = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
            $new | ConvertTo-SecureString -AsPlainText -Force | ConvertFrom-SecureString |
                Set-Content -LiteralPath $passwordFile -Encoding ascii
            $new = $null
        }
        $secret = Get-Content -LiteralPath $passwordFile | ConvertTo-SecureString
        $env:FISHMIC_STORE_PASSWORD = [Net.NetworkCredential]::new('', $secret).Password
        $env:FISHMIC_KEY_PASSWORD = $env:FISHMIC_STORE_PASSWORD
        if (!$hasKey) {
            & keytool -genkeypair -storetype PKCS12 -keystore $env:FISHMIC_STORE_FILE -alias $env:FISHMIC_KEY_ALIAS -storepass:env FISHMIC_STORE_PASSWORD -keypass:env FISHMIC_KEY_PASSWORD -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=FishMic Android' -noprompt
            if ($LASTEXITCODE) { throw 'keytool failed' }
        }
    }
    & .\gradlew.bat --console=plain :app:assembleRelease
    if ($LASTEXITCODE) { throw 'Android build failed' }
    $outDir = Join-Path $PSScriptRoot 'out'
    $null = New-Item -ItemType Directory -Force -Path $outDir
    Copy-Item -LiteralPath '.\app\build\outputs\apk\release\app-release.apk' -Destination (Join-Path $outDir 'FishMic.apk')
}
finally {
    if ($localSigning) {
        $env:FISHMIC_STORE_PASSWORD = $null
        $env:FISHMIC_KEY_PASSWORD = $null
        $env:FISHMIC_KEY_ALIAS = $null
        $env:FISHMIC_STORE_FILE = $null
    }
    Pop-Location
}
