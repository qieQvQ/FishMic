<p align="center"><a href="README.md">简体中文</a>　·　<strong>English</strong>　·　<a href="https://github.com/qieQvQ/FishMic/releases/latest">Releases</a>　·　<a href="https://myfishai.cn/">FishAi ↗</a></p>

<img src="docs/hero-en.png" width="100%" alt="FishMic · Use your Android phone as a wireless Windows microphone over Wi-Fi with 48 kHz PCM and automatic reconnection">

**FishMic** turns your Android phone into a Windows microphone for screen recordings, calls, and dictation. Audio travels over an encrypted connection on your local network. **No USB cable, wireless debugging, or account required.**

## Download both apps

**[Gitee mirror for mainland China](https://gitee.com/yu-zong97070/fishmic/releases/latest)** · Download `FishMic-Android.apk` and `FishMic-Windows-x64.exe` from the release attachments. The links below use GitHub.

| Device | Download | What to do |
| --- | --- | --- |
| Android 9 or later | [**Android app · APK**](https://github.com/qieQvQ/FishMic/releases/latest/download/FishMic-Android.apk) | Install on your phone and scan the pairing code. |
| Windows x64 | [**Windows receiver · EXE**](https://github.com/qieQvQ/FishMic/releases/latest/download/FishMic-Windows-x64.exe) | Run directly. The VB-CABLE installer is included. |

[All releases](https://github.com/qieQvQ/FishMic/releases)　·　[SHA-256 checksums](https://github.com/qieQvQ/FishMic/releases/latest/download/SHA256SUMS.txt)　·　[Build from source](docs/BUILD.en.md)

<a href="https://myfishai.cn/"><img src="docs/fishai-en.png" width="100%" alt="FishAi · AI Chat · Unified AI API · Full-Scale LLMs · Extensive Caching · Visit myfishai.cn"></a>

## Get your first sound

The apps currently use Chinese labels. The steps below include the exact buttons to look for.

1. **Open the Windows receiver.** Connect your phone to Wi-Fi and your PC to the same router via Wi-Fi or Ethernet. If the virtual cable is missing, click **打开内置的 VB-CABLE 安装程序**, approve the Windows prompt, then click **Install Driver**. Restart Windows and reopen FishMic.
2. **Scan once.** Tap **扫码连接** on your phone and scan the QR code on your PC. Tap **开始收音** and allow microphone access. Speak and watch the input meter on Windows.
3. **Choose the microphone.** In OBS, your meeting app, or your screen recorder, select **CABLE Output (VB-Audio Virtual Cable)** as the microphone. FishMic sends audio to CABLE Input.

Next time, open both apps and tap **开始收音**. You can lock the phone while streaming. If Wi-Fi drops or the receiver restarts, FishMic reconnects automatically. Tap **停止收音** in the app or notification to stop.

<details>
<summary><strong>See the first-run driver guide</strong></summary>

![FishMic driver setup guide](docs/windows-setup.png)

FishMic skips this step when both devices are available. If the installer shows **Remove Driver**, close it. In Windows sound settings, make sure CABLE Input and CABLE Output are enabled and have their original names. Click **重新检测** to check again.

</details>

## Everyday controls

| Task | How |
| --- | --- |
| Hide the pairing code | Press `Esc`. The code contains credentials. If it appears in a recording, click **重置配对** to revoke it. |
| Mute briefly | Press `Ctrl + M` to mute Windows output. The phone keeps streaming until you stop it on the phone. |
| Record PC audio too | Enable desktop audio in your recording app. FishMic captures the phone microphone only, excluding internal audio from other Android apps. |
| Fix silence | Check the meter, mute state, and CABLE Output selection. End other calls or recording sessions that may be using the phone microphone. |
| Troubleshoot pairing | Use the same private IPv4 subnet, check for Wi-Fi client isolation, and allow local TCP and UDP traffic on port 38736 for FishMic. |

## Audio and privacy

- **48 kHz, 16-bit mono PCM.** FishMic sends 10 ms frames. The Windows receiver prebuffers 160 ms to absorb Wi-Fi jitter. This figure describes the buffer, not total latency.
- **Local audio.** The phone verifies the certificate fingerprint from the QR code before sending audio over TLS. Neither app saves recordings or sends your audio to FishAi or any cloud service.
- **You control the microphone.** Capture starts after you tap Start and the connection is authenticated. After a manual stop or phone restart, tap Start again.

## License

© 2026 [FishAi](https://myfishai.cn/) · FishMic source code is available under the [MIT License](LICENSE). You may modify, sell, and redistribute it. Keep the copyright and permission notices in copies or substantial portions.

[VB-CABLE](https://vb-cable.com/) is donationware by VB-Audio. [Contributions and license purchases are welcome.](https://vb-audio.com/Services/licensing.htm) The default Windows build includes the unmodified standard package. The driver and other dependencies retain their own licenses. See [third-party notices](docs/THIRD_PARTY_NOTICES.md).
