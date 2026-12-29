# Build and test FishMic

[English README](../README.en.md) · [简体中文](BUILD.md)

Use PowerShell 7 on Windows. The receiver needs the .NET 10 SDK. The mobile app uses JDK 21, Android SDK 36 and the included Gradle wrapper. The first build downloads dependencies.

## Windows

```powershell
.\build-windows.ps1
```

The self-contained Windows x64 executable is written to `out\win-x64\FishMic.exe`. The default build downloads the original VB-CABLE standard archive from VB-Audio and verifies the SHA-256 in [VBCable.targets](../windows/VBCable.targets). The archive is cached in `windows\obj\vendor` and embedded unchanged. FishMic verifies the package again before opening the vendor installer. Investigate any checksum mismatch before updating the pinned version.

To build without the proprietary driver package, use `.\build-windows.ps1 -WithoutDriver`. This writes to `out\win-x64-no-driver` and directs users to the vendor if necessary. The corresponding MSBuild option is `-p:BundleVBCable=false`.

## Android

```powershell
.\build-android.ps1
```

The signed release is written to `out\FishMic.apk`. The application ID is `cn.myfishai.fishmic`. The default script stores a new signing identity in `%LOCALAPPDATA%\FishMicBuild`. The password is protected by Windows for the current user. Keep the signing key and password safe to sign subsequent updates. Securely migrate both before moving to another machine.

For an existing signing identity, set `FISHMIC_STORE_FILE`, `FISHMIC_STORE_PASSWORD`, `FISHMIC_KEY_ALIAS`, and `FISHMIC_KEY_PASSWORD`. Never commit signing material, passwords, real pairing codes, or device state.

For a development build with the separate ID `cn.myfishai.fishmic.dev`, run `.\gradlew.bat :app:assembleDebug` from the `android` directory.

## Tests

```powershell
dotnet run --project qa -c Release -- --driver
dotnet run --project qa -c Release -- --jitter
```

The driver check tests the archive, bad hashes, extraction and cleanup without launching the installer. The jitter test requires VB-CABLE and sends silence.

To test Wi-Fi, close the normal receiver first. The script uses ADB to install the isolated development app, test APK and a disposable QR fixture. Discovery, TLS, silent frames and reconnection all use Wi-Fi. The test restarts the receiver, resets the credential and checks that the old code is rejected.

```powershell
.\qa\Test-Wireless.ps1 -Serial <device-id>
```

See [third-party notices](THIRD_PARTY_NOTICES.md) before redistributing builds.
