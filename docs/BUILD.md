# 构建与测试

[返回 README](../README.md) · [English](BUILD.en.md)

## 在 Windows 上构建

需要 PowerShell 7、.NET 10 SDK、JDK 21 和 Android SDK 36。安卓最低支持 Android 9。使用仓库的 Gradle Wrapper，首次构建需要下载依赖。

```powershell
.\build-windows.ps1
.\build-android.ps1
```

- Windows x64 自包含程序在 `out\win-x64\FishMic.exe`。首次构建从 VB-Audio 下载原版 `VBCABLE_Driver_Pack46.zip`，按 [VBCable.targets](../windows/VBCable.targets) 中的 SHA-256 校验后嵌入。启动安装前会再次校验。驱动缓存位于 `windows\obj\vendor`，不提交至 Git。校验失败时请核实上游版本，勿跳过校验。
- 需要纯源码构建且不携带驱动时，运行 `.\build-windows.ps1 -WithoutDriver`。输出在 `out\win-x64-no-driver`，缺少驱动时提供官网入口。直接使用 MSBuild 时可传入 `-p:BundleVBCable=false`。
- 签名安卓安装包在 `out\FishMic.apk`，应用 ID 为 `cn.myfishai.fishmic`。自动生成的签名文件保存在 `%LOCALAPPDATA%\FishMicBuild`，与仓库分离。请保留原签名身份以便覆盖升级。默认密码由本机 Windows 用户保护，换电脑前需另行安全迁移签名密钥和密码。
- 已有签名时可提供四个环境变量 `FISHMIC_STORE_FILE`、`FISHMIC_STORE_PASSWORD`、`FISHMIC_KEY_ALIAS`、`FISHMIC_KEY_PASSWORD`。不要提交签名文件、密码、配对信息或真机二维码。
- 调试版使用独立的 `cn.myfishai.fishmic.dev` 包名，可在 `android` 目录执行 `.\gradlew.bat :app:assembleDebug`。

## 开发验证

驱动测试检查原包校验、解压、异常包拒绝和清理，不会启动安装程序。音频测试需要已启用 VB-CABLE，只发送静音，不需要相机和麦克风权限。

```powershell
dotnet run --project qa -c Release -- --driver
dotnet run --project qa -c Release -- --jitter
```

如需验证真实局域网，先关闭正常接收端，再运行下面的开发测试。脚本通过 ADB 安装隔离的调试包及测试包，向调试包提供一次性测试二维码。实际发现、TLS 连接、音频传输和重连都走 Wi-Fi。测试程序重启接收器并重置凭据，断言旧码被拒绝。测试后可卸载调试包和测试包。

```powershell
.\qa\Test-Wireless.ps1 -Serial <设备标识>
```

图标生成记录见 [assets/prompt.md](../assets/prompt.md)。
