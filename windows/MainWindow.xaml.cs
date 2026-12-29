using System;
using System.Diagnostics;
using System.IO;
using System.Threading;
using System.Windows;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using Forms = System.Windows.Forms;
using QRCoder;

namespace FishMic;

internal sealed partial class MainWindow : Window
{
    readonly EventWaitHandle showSignal;
    readonly DispatcherTimer pulse = new() { Interval = TimeSpan.FromMilliseconds(60) };
    readonly Forms.NotifyIcon tray = new();
    readonly Forms.ContextMenuStrip menu = new();
    readonly Forms.ToolStripMenuItem trayMute = new();
    readonly System.Drawing.Icon trayIcon;
    readonly Brush muted = Brush("#536F80"), teal = Brush("#007B70"), amber = Brush("#96520B");
    readonly Brush idle = Brush("#EDF3F7"), listening = Brush("#DCF7F0"), warning = Brush("#FFF2DD");
    readonly Geometry normalSpeaker = Geometry.Parse("M1,6 L4,6 L9,2 L9,14 L4,10 L1,10 Z M12,5 A4.5,4.5 0 0 1 12,11 M15,2.5 A8,8 0 0 1 15,13.5");
    readonly Geometry silentSpeaker = Geometry.Parse("M1,6 L4,6 L9,2 L9,14 L4,10 L1,10 Z M12,6 L16,10 M12,10 L16,6");
    Receiver? receiver;
    string startupError = "", lastQr = "";
    bool? showQr;
    bool wasConnected, wasPaired;
    double peak;
    int ticks;

    public MainWindow(EventWaitHandle signal)
    {
        showSignal = signal;
        InitializeComponent();
        var area = SystemParameters.WorkArea;
        var scale = Math.Min(1, Math.Min((area.Width - 24) / Width, (area.Height - 24) / Height));
        if (scale > 0) { Width *= scale; Height *= scale; }

        try
        {
            var image = new BitmapImage(new Uri("pack://application:,,,/fish.png"));
            image.Freeze();
            Brand.Background = Hero.Background = new ImageBrush(image) { Stretch = Stretch.UniformToFill };
            Icon = BitmapFrame.Create(new Uri("pack://application:,,,/FishMic.ico"));
        }
        catch (IOException) { /* Builds without artwork retain the default icon. */ }

        trayIcon = System.Drawing.Icon.ExtractAssociatedIcon(Environment.ProcessPath!)
                   ?? (System.Drawing.Icon)System.Drawing.SystemIcons.Application.Clone();
        tray.Icon = trayIcon;
        tray.Text = "FishMic";
        tray.MouseClick += (_, e) => { if (e.Button == Forms.MouseButtons.Left) BringUp(); };
        menu.Items.Add("打开 FishMic", null, (_, _) => BringUp());
        trayMute.Click += (_, _) => ToggleMute();
        menu.Items.Add(trayMute);
        menu.Items.Add(new Forms.ToolStripSeparator());
        menu.Items.Add("退出", null, (_, _) => Close());
        tray.ContextMenuStrip = menu;
        tray.Visible = true;

        pulse.Tick += (_, _) =>
        {
            if (showSignal.WaitOne(0)) BringUp();
            if (IsVisible || (++ticks % 16 == 0)) Refresh();
        };
        StateChanged += (_, _) => { if (WindowState == WindowState.Minimized) Hide(); };
        ContentRendered += Ready;
    }

    static Brush Brush(string color) => new SolidColorBrush((Color)ColorConverter.ConvertFromString(color));

    void Ready(object? sender, EventArgs e)
    {
        ContentRendered -= Ready;
        Start();
        pulse.Start();
    }

    void Start()
    {
        startupError = "";
        CheckDevice(true);
        try
        {
            receiver = new Receiver();
            receiver.Start();
            receiver.Mixer.VoiceGain = (int)Gain.Value;
        }
        catch (Exception ex)
        {
            receiver?.Dispose();
            receiver = null;
            startupError = ex.Message;
        }
        Refresh();
    }

    void Refresh()
    {
        CheckDevice();
        var connected = receiver?.Connected == true;
        var paired = receiver?.Paired == true;
        if ((connected && !wasConnected) || (paired && !wasPaired)) showQr = null;
        wasConnected = connected;
        wasPaired = paired;
        var paused = receiver?.Mixer.Paused == true;
        var address = receiver?.Address ?? "";
        var error = receiver?.Error ?? startupError;
        var network = address.Length > 0;
        var displayCode = !GuideVisible && network && (showQr ?? !paired);
        var qr = displayCode ? receiver!.QrText : "";
        if (lastQr != qr)
        {
            Code.Source = qr == "" ? null : MakeQr(qr);
            lastQr = qr;
        }
        QrCard.Visibility = displayCode ? Visibility.Visible : Visibility.Collapsed;
        Pulse.Visibility = displayCode ? Visibility.Collapsed : Visibility.Visible;
        ShowCode.Content = displayCode ? "隐藏二维码" : "显示二维码";
        ShowCode.IsEnabled = network;
        Reset.IsEnabled = receiver != null;
        MuteButton.IsEnabled = trayMute.Enabled = receiver != null;
        MuteText.Text = trayMute.Text = paused ? "恢复输出" : "静音输出";
        Speaker.Data = paused ? silentSpeaker : normalSpeaker;
        MuteButton.Background = paused ? warning : Brushes.White;
        MuteButton.Foreground = paused ? amber : muted;
        var title = installing ? "正在安装" : cable == CableState.Missing ? "需要虚拟声卡" :
                    cable != CableState.Ready ? "设备未就绪" : error.Length > 0 ? "请检查接收端" :
                    !network ? "等待网络" : paused ? "输出已静音" :
                    connected ? "正在收音" : paired ? "等待重连" : "等待扫码";
        if (StateLabel.Text != title || tray.Text == "FishMic")
        {
            StateLabel.Text = title;
            tray.Text = "FishMic · " + title;
            var alert = paused || error.Length > 0 || cable != CableState.Ready;
            StateLabel.Foreground = alert ? amber : connected ? teal : muted;
            Chip.Background = alert ? warning : connected ? listening : idle;
        }

        if (receiver == null)
        {
            PairTitle.Text = "接收端启动失败";
            PairDetail.Text = "点击下方提示查看详情并重试";
        }
        else if (GuideVisible && cable != CableState.Ready)
        {
            PairTitle.Text = "设置无线麦克风";
            PairDetail.Text = "声卡就绪后，自动返回连接界面";
        }
        else if (!network)
        {
            PairTitle.Text = "等待局域网连接";
            PairDetail.Text = "请检查电脑的 Wi-Fi 或网线";
        }
        else if (displayCode)
        {
            PairTitle.Text = "用手机端 FishMic 扫码";
            PairDetail.Text = "手机和电脑需连接同一局域网";
        }
        else if (connected)
        {
            PairTitle.Text = paused ? "电脑已静音" : "手机已连接";
            var elapsed = TimeSpan.FromMilliseconds(receiver.Frames * 10);
            PairDetail.Text = paused ? "手机仍在收音，录屏软件暂时收不到声音" :
                $"已收音  {(int)elapsed.TotalHours:D2}:{elapsed.Minutes:D2}:{elapsed.Seconds:D2}";
        }
        else
        {
            PairTitle.Text = paired ? "已保存配对" : inspecting ? "等待手机配对" : "配对码已隐藏";
            PairDetail.Text = paired ? "手机开启麦克风后将自动重连" : inspecting ? "返回收音界面即可扫码连接" : "点击下方「显示二维码」继续配对";
        }

        Address.Text = setupExited && cable == CableState.Ready ? "如刚安装完驱动，请重启电脑" :
            address.Length > 0 ? address : "未连接到局域网";
        AddressRow.Visibility = error.Length > 0 ? Visibility.Collapsed : Visibility.Visible;
        ErrorMessage.Visibility = error.Length > 0 ? Visibility.Visible : Visibility.Collapsed;
        ErrorText.Text = receiver == null ? "点击重试  ·  " + error : error;
        ErrorMessage.ToolTip = error;
        var input = receiver?.Mixer.VoicePeak() ?? 0;
        Wave.Add(connected ? input : 0);
        peak = connected ? Math.Max(input, peak * .8) : 0;
        Peak.Text = peak >= 1 ? $"{20 * Math.Log10(peak / 32768):0.0}" : "—";
    }

    static BitmapImage MakeQr(string payload)
    {
        // Keep QR data only in memory. Four white modules around the code
        // remain inside the image so card edges never cover finder patterns.
        var bytes = PngByteQRCodeHelper.GetQRCode(payload, QRCodeGenerator.ECCLevel.M, 8);
        using var stream = new MemoryStream(bytes);
        var result = new BitmapImage();
        result.BeginInit();
        result.CacheOption = BitmapCacheOption.OnLoad;
        result.StreamSource = stream;
        result.EndInit();
        result.Freeze();
        return result;
    }

    void ToggleMute()
    {
        if (receiver == null) return;
        receiver.Mixer.Paused = !receiver.Mixer.Paused;
        Refresh();
    }

    void GainChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
    {
        if (GainLabel != null) GainLabel.Text = $"{e.NewValue:0}%";
        if (receiver != null) receiver.Mixer.VoiceGain = (int)e.NewValue;
    }

    void ShowCodeClick(object sender, RoutedEventArgs e)
    {
        showQr = QrCard.Visibility != Visibility.Visible;
        Refresh();
    }

    void ResetClick(object sender, RoutedEventArgs e)
    {
        if (receiver == null) return;
        if (MessageBox.Show(this, "重置后会断开当前连接，所有已配对的手机都需要重新扫码。确定重置吗？",
                            "重置配对", MessageBoxButton.YesNo, MessageBoxImage.Question, MessageBoxResult.No)
            != MessageBoxResult.Yes) return;
        try
        {
            receiver.ResetPairing();
            showQr = true;
            Refresh();
        }
        catch (Exception ex)
        {
            MessageBox.Show(this, "无法重置配对。\n" + ex.Message, "FishMic", MessageBoxButton.OK, MessageBoxImage.Error);
        }
    }

    void ErrorClick(object sender, RoutedEventArgs e)
    {
        if (receiver != null) MessageBox.Show(this, ErrorText.Text, "FishMic", MessageBoxButton.OK, MessageBoxImage.Information);
        else if (MessageBox.Show(this, startupError + "\n\n现在重新启动接收端吗？", "FishMic",
                                 MessageBoxButton.YesNo, MessageBoxImage.Warning) == MessageBoxResult.Yes) Start();
    }

    void FishAiClick(object sender, RoutedEventArgs e) => OpenWebsite("https://myfishai.cn/", "FishAi");

    void OpenWebsite(string address, string title)
    {
        try { Process.Start(new ProcessStartInfo(address) { UseShellExecute = true }); }
        catch (Exception) { MessageBox.Show(this, "请用浏览器访问 " + address, title); }
    }

    void OpenSound(object sender, RoutedEventArgs e)
    {
        try { Process.Start(new ProcessStartInfo("ms-settings:sound") { UseShellExecute = true }); }
        catch (Exception) { MessageBox.Show(this, "请在 Windows 设置中打开「系统 → 声音」。", "FishMic"); }
    }

    void BringUp()
    {
        Show();
        WindowState = WindowState.Normal;
        Activate();
        Refresh();
    }

    void KeyPressed(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.M && Keyboard.Modifiers == ModifierKeys.Control) { ToggleMute(); e.Handled = true; }
        if (e.Key == Key.Escape && QrCard.Visibility == Visibility.Visible) { showQr = false; Refresh(); e.Handled = true; }
    }

    void MuteClick(object sender, RoutedEventArgs e) => ToggleMute();
    void Minimize(object sender, RoutedEventArgs e) => WindowState = WindowState.Minimized;
    void ExitApp(object sender, RoutedEventArgs e) => Close();

    protected override void OnClosed(EventArgs e)
    {
        pulse.Stop();
        tray.Visible = false;
        tray.Dispose();
        menu.Dispose();
        trayIcon.Dispose();
        receiver?.Dispose();
        base.OnClosed(e);
    }
}
