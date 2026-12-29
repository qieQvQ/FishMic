# Publish a self-contained desktop receiver with VB-Audio's unmodified base package.
param([switch]$WithoutDriver)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    $bundle = !$WithoutDriver
    $destination = if ($bundle) { 'out\win-x64' } else { 'out\win-x64-no-driver' }
    & dotnet publish windows\FishMic.csproj -c Release -r win-x64 --self-contained true "-p:BundleVBCable=$bundle" -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -p:EnableCompressionInSingleFile=true -p:DebugType=None -o $destination
    if ($LASTEXITCODE) { throw 'Windows build failed' }
}
finally { Pop-Location }
