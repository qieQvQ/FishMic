# Run in PowerShell 7 on a development PC. Installs only the isolated .dev APKs.
param(
    [Parameter(Mandatory)][string]$Serial,
    [string]$Adb = 'adb.exe',
    [int]$AdbPort = 5037
)
$ErrorActionPreference = 'Stop'
$target = @('-P',"$AdbPort",'-s',$Serial)
$Adb = (Get-Command $Adb -CommandType Application).Source
$testUser = (& $Adb @target shell am get-current-user).Trim()
if ($testUser -ne '0') { throw 'Use an Android device with the owner profile active.' }
$root = Split-Path $PSScriptRoot -Parent
Push-Location $root
try {
    & dotnet build qa -c Release
    if ($LASTEXITCODE) { throw 'Test host build failed.' }
    Push-Location android
    try {
        & .\gradlew.bat --console=plain :app:assembleDebug :app:assembleDebugAndroidTest
        if ($LASTEXITCODE) { throw 'Android test build failed.' }
        foreach ($file in 'debug\app-debug.apk','androidTest\debug\app-debug-androidTest.apk') {
            & $Adb @target install -r --user 0 "app\build\outputs\apk\$file"
            if ($LASTEXITCODE) { throw 'Test install failed.' }
        }
    } finally { Pop-Location }

    $exe = Join-Path $PSScriptRoot 'bin\Release\net10.0-windows\FishMic.Check.exe'
    $outDir = New-Item -ItemType Directory -Force -Path (Join-Path $root 'out')
    $log = Join-Path $outDir.FullName 'wifi.log'
    $errors = Join-Path $outDir.FullName 'wifi-err.log'
    $run = Start-Process -FilePath $exe -ArgumentList '--wifi' -WindowStyle Hidden -PassThru -RedirectStandardOutput $log -RedirectStandardError $errors
    for ($i=0; $i -lt 80 -and !$run.HasExited; $i++) {
        $line = Get-Content -LiteralPath $log | Where-Object { $_ -like 'FIXTURE=*' }
        if ($line) { break }
        Start-Sleep -Milliseconds 200
    }
    if (!$line) { Get-Content $errors; throw 'Close the normal receiver and check LAN access and VB-CABLE.' }

    # Only a temporary QR for the test instance. Keep it off shared phone storage
    # and out of command arguments. No microphone or camera permission required.
    $startInfo = [Diagnostics.ProcessStartInfo]::new()
    $startInfo.FileName = $Adb
    $startInfo.UseShellExecute = $false
    $startInfo.RedirectStandardInput = $true
    $startInfo.CreateNoWindow = $true
    $copyCommand = "run-as cn.myfishai.fishmic.dev sh -c 'mkdir -p files && base64 -d > files/fixture.png'"
    foreach ($argument in ($target + @('shell','-T',$copyCommand))) {
        $startInfo.ArgumentList.Add($argument)
    }
    $copy = [Diagnostics.Process]::Start($startInfo)
    $bytes = [Text.Encoding]::ASCII.GetBytes([Convert]::ToBase64String([IO.File]::ReadAllBytes($line.Substring(8))) + [char]10)
    $copy.StandardInput.BaseStream.Write($bytes,0,$bytes.Length)
    $copy.StandardInput.BaseStream.Close()
    $copy.WaitForExit()
    if ($copy.ExitCode) { throw 'Could not load the test QR.' }
    $result = & $Adb @target shell am instrument --user 0 -w -e class cn.myfishai.fishmic.WirelessTest 'cn.myfishai.fishmic.dev.test/androidx.test.runner.AndroidJUnitRunner'
    $result
    $finished = $run.WaitForExit(10000)
    Get-Content $log,$errors | Where-Object { $_ -notlike 'FIXTURE=*' }
    if (!$finished -or $run.ExitCode -ne 0 -or !($result -match 'OK \(2 tests\)')) {
        throw 'Wireless test failed. An idle test receiver exits after three minutes.'
    }
} finally { Pop-Location }
