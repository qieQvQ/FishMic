<p align="center"><strong>简体中文</strong>　·　<a href="README.en.md">English</a>　·　<a href="https://github.com/qieQvQ/FishMic/releases/latest">版本发布</a>　·　<a href="https://myfishai.cn/">FishAi ↗</a></p>

<img src="docs/hero-zh.png" width="100%" alt="FishMic · 把安卓手机变成 Windows 无线麦克风，支持 Wi-Fi、48 kHz PCM 和断线重连">

电脑没麦克风？把手机放在手边，打开 **FishMic**，就能录教程、开会或语音输入。声音通过局域网加密传到电脑，**不用数据线、无线调试或账号**。

## 下载两个文件

**[国内下载 · Gitee 发行版](https://gitee.com/yu-zong97070/fishmic/releases/latest)**　打开后下载附件中的 `FishMic-Android.apk` 和 `FishMic-Windows-x64.exe`。下表提供 GitHub 直链。

| 设备 | 下载 | 用法 |
| --- | --- | --- |
| Android 9 及以上 | [**安卓安装包 · APK**](https://github.com/qieQvQ/FishMic/releases/latest/download/FishMic-Android.apk) | 手机安装，扫码配对 |
| Windows x64 | [**电脑接收端 · EXE**](https://github.com/qieQvQ/FishMic/releases/latest/download/FishMic-Windows-x64.exe) | 双击运行，内置 VB-CABLE 安装包 |

[查看全部版本](https://github.com/qieQvQ/FishMic/releases)　·　[SHA-256 校验值](https://github.com/qieQvQ/FishMic/releases/latest/download/SHA256SUMS.txt)　·　[从源码构建](docs/BUILD.md)

<a href="https://myfishai.cn/"><img src="docs/fishai-zh.png" width="100%" alt="FishAi · Ai聊天 · 聚合 Ai Api · 满血大模型 · 极高缓存 · 访问 myfishai.cn"></a>

## 第一次收音

1. **打开电脑端。** 手机连 Wi-Fi，电脑接同一路由器的 Wi-Fi 或网线。若提示缺少虚拟声卡，点「打开内置的 VB-CABLE 安装程序」，确认管理员提示，选择 **Install Driver**。安装后重启电脑，再打开 FishMic。
2. **手机扫一次码。** 点「扫码连接」，扫描电脑上的二维码。点「开始收音」并允许使用麦克风。说句话，确认电脑上的输入电平在动。
3. **选对麦克风。** 在 EV 录屏、OBS 或会议软件里，把麦克风设为 **CABLE Output (VB-Audio Virtual Cable)**。FishMic 已经负责向 CABLE Input 送入声音。

下次打开两端，在手机点「开始收音」即可。收音期间可以锁屏，网络恢复或电脑端重启后会自动重连。结束时在手机或通知栏点「停止收音」。

<details>
<summary><strong>查看新电脑上的驱动安装界面</strong></summary>

![FishMic 虚拟声卡安装向导](docs/windows-setup.png)

驱动已装好时会跳过此页。若安装窗口显示 **Remove Driver**，请关闭安装程序，在声音设置中确认 CABLE Input 和 CABLE Output 均已启用并保留原名，然后点「重新检测」。

</details>

## 用起来更顺手

| 想做什么 | 操作 |
| --- | --- |
| 录教程时隐藏配对码 | 按 `Esc`。配对码含连接凭据，请勿分享。泄露后在电脑端点「重置配对」。 |
| 临时静音 | 按 `Ctrl + M` 切换电脑输出。手机仍在收音，彻底停止请用手机上的停止按钮。 |
| 同时录下电脑声音 | 在录屏软件里另开系统声音。FishMic 只传手机麦克风，不采集其他安卓应用的内部音轨。 |
| 电脑没有声音 | 先看输入电平和静音状态，再确认录音软件选了 CABLE Output。若手机提示系统已静音，请先退出占用麦克风的通话或录音应用。 |
| 连不上或换了网络 | 确认两端在同一个 IPv4 私有子网、没有开启访客隔离，并允许 FishMic 使用本地 TCP 和 UDP 38736。 |

## 音质与隐私

- **48 kHz、16 位、单声道 PCM。** 每 10 毫秒传一帧，Windows 端预缓冲 160 毫秒来应对 Wi-Fi 抖动。预缓冲时长不等于端到端延迟。
- **声音留在局域网。** 手机核对扫码保存的电脑证书指纹，通过 TLS 传音。两端不保存录音文件，FishMic 不会把语音发给 FishAi 或云端。
- **由你控制收音。** 明确点开始、连接验证成功后才打开麦克风。手动停止或手机重启后，需要再次点开始。

## 开源许可

© 2026 [FishAi](https://myfishai.cn/) · FishMic 源码采用 [MIT 许可证](LICENSE)。欢迎修改、商用和再分发，请在副本或实质性部分中保留原版权与许可声明。

[VB-CABLE](https://vb-cable.com/) 是 VB-Audio 提供的独立捐赠软件，欢迎[支持作者或购买许可](https://vb-audio.com/Services/licensing.htm)。默认 Windows 版包含未经修改的标准版安装包。驱动及其他依赖遵循各自的许可，详见[第三方声明](docs/THIRD_PARTY_NOTICES.md)。
