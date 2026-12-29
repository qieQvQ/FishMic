using System;
using System.ComponentModel;
using System.Diagnostics;
using System.Windows;
using System.Windows.Input;

namespace FishMic;

internal sealed partial class MainWindow
{
    CableState cable = CableState.Unknown;
    bool inspecting, installing, setupExited;
    string guideMessage = "";
    long nextCheck;
    bool GuideVisible => inspecting || installing || cable != CableState.Ready;

    void CheckDevice(bool force = false)
    {
        if (installing || (!force && Environment.TickCount64 < nextCheck)) return;
        var result = CableProbe.Check();
        nextCheck = Environment.TickCount64 + (result == CableState.Ready ? 5000 : 2000);
        if (result != cable)
        {
            inspecting = false;
            guideMessage = "";
            showQr = null;
        }
        cable = result;
        DrawGuide();
    }

    void DrawGuide()
    {
        var ready = cable == CableState.Ready;
        var missing = cable == CableState.Missing;
        var embedded = CableInstaller.Bundled;
        var guide = GuideVisible;
        AudioPanel.Visibility = guide ? Visibility.Collapsed : Visibility.Visible;
        DriverPanel.Visibility = guide ? Visibility.Visible : Visibility.Collapsed;
        ShowCode.Visibility = Reset.Visibility = guide ? Visibility.Collapsed : Visibility.Visible;
        Recheck.Visibility = SoundSettings.Visibility = guide ? Visibility.Visible : Visibility.Collapsed;
        Recheck.IsEnabled = DriverAction.IsEnabled = !installing;
        DriverInfo.Visibility = ready ? Visibility.Visible : Visibility.Collapsed;
        DriverInfo.Content = inspecting ? "返回收音" : "虚拟声卡";
        DriverInfo.ToolTip = inspecting ? "返回收音界面" : "查看 VB-CABLE 状态与来源";
        ErrorMessage.MaxWidth = guide ? 390 : 400;
        if (!guide) return;

        if (ready)
        {
            DriverTitle.Text = "虚拟声卡已就绪";
            DriverBody.Text = "VB-CABLE 将手机的声音送到 Windows 录音软件。两个音频设备都已启用。";
            StepOne.Text = "FishMic 自动输出到 CABLE Input";
            StepTwo.Text = "录屏软件的麦克风选 CABLE Output";
            DriverAction.Content = "返回收音界面";
        }
        else if (missing)
        {
            DriverTitle.Text = "安装虚拟声卡";
            DriverBody.Text = "这台电脑还缺少 VB-CABLE。装好后，录屏和语音软件就能把手机当作麦克风。";
            StepOne.Text = embedded ? "确认管理员权限，点击 Install Driver" : "下载 Windows 版并解压全部文件";
            StepTwo.Text = embedded ? "安装完成后，重启电脑并打开 FishMic" : "以管理员身份安装 x64 版，再重启电脑";
            DriverAction.Content = installing ? "等待安装程序结束…" :
                embedded ? "打开内置的 VB-CABLE 安装程序" : "前往 VB-Audio 官网下载";
        }
        else
        {
            DriverTitle.Text = "检查虚拟声卡";
            DriverBody.Text = cable == CableState.Disabled
                ? "已检测到 VB-CABLE，但音频设备未就绪。请检查设备是否停用或改过名称。"
                : "暂时无法读取音频设备。请检查 Windows 声音设置，然后重新检测。";
            StepOne.Text = "播放设备中启用 CABLE Input";
            StepTwo.Text = "录音设备中启用 CABLE Output";
            DriverAction.Content = "打开 Windows 声音设置";
        }

        DriverNote.Foreground = guideMessage.Length > 0 ? amber : muted;
        DriverNote.Text = guideMessage.Length > 0 ? guideMessage :
            installing ? "请在官方安装窗口操作。若显示 Remove Driver，请关闭安装程序并检查设备。" :
            setupExited ? "如果安装已完成，请先保存工作并重启电脑。FishMic 不会自动重启系统。" :
            ready ? "无需再次安装。可以在声音设置中检查设备音量。" :
            !missing ? "检查后会自动更新。若刚安装完驱动，请重启电脑。" :
            embedded ? "已内置官方标准版，可离线安装。只需安装一次。" :
            "选择标准版 VB-CABLE，无需下载 A+B 或 C+D。";
    }

    void RecheckClick(object sender, RoutedEventArgs e)
    {
        guideMessage = "";
        CheckDevice(true);
        if (GuideVisible && cable != CableState.Ready)
            guideMessage = cable == CableState.Missing ? "尚未检测到驱动。已完成安装时，请先重启电脑。" :
                "设备仍未就绪，请检查播放和录音设备是否都已启用。";
        DrawGuide();
        Refresh();
    }

    void DriverInfoClick(object sender, RoutedEventArgs e)
    {
        inspecting = !inspecting;
        guideMessage = "";
        CheckDevice(true);
        Refresh();
    }

    async void DriverActionClick(object sender, RoutedEventArgs e)
    {
        if (installing) return;
        var previous = cable;
        CheckDevice(true);
        if (cable != previous) { Refresh(); return; }
        if (cable == CableState.Ready) { DriverInfoClick(sender, e); return; }
        if (cable != CableState.Missing) { OpenSound(sender, e); return; }
        if (!CableInstaller.Bundled) { DriverWebsite(sender, e); return; }
        installing = true;
        guideMessage = "";
        DrawGuide();
        try
        {
            await CableInstaller.RunAsync();
            // Exiting the vendor UI does not prove that installation succeeded.
            setupExited = true;
        }
        catch (Win32Exception ex) when (ex.NativeErrorCode == 1223)
        {
            guideMessage = "已取消管理员授权。准备好后可再次打开安装程序。";
        }
        catch (Exception)
        {
            guideMessage = "无法校验或打开内置安装包，请通过下方官网链接手动下载。";
        }
        finally
        {
            installing = false;
            CheckDevice(true);
            Refresh();
        }
    }

    void OpenVendor(string address)
    {
        try { Process.Start(new ProcessStartInfo(address) { UseShellExecute = true }); }
        catch (Exception) { MessageBox.Show(this, "请用浏览器访问 " + address, "VB-Audio"); }
    }

    void DriverWebsite(object sender, RoutedEventArgs e) => OpenVendor(CableInstaller.Website);
    void DriverLicense(object sender, RoutedEventArgs e) => OpenVendor(CableInstaller.License);

    protected override void OnClosing(CancelEventArgs e)
    {
        if (installing)
        {
            // Keep the files available while the separate setup window uses them.
            e.Cancel = true;
            MessageBox.Show(this, "请先关闭 VB-CABLE 安装窗口，再退出 FishMic。", "FishMic");
        }
        base.OnClosing(e);
    }
}
