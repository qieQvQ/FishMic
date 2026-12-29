using System;
using System.Threading;
using System.Windows;

namespace FishMic;

internal sealed class App : Application
{
    [STAThread]
    public static void Main()
    {
        using var show = new EventWaitHandle(false, EventResetMode.AutoReset, @"Local\FishMic.Show.1");
        using var mutex = new Mutex(true, @"Local\FishMic.Receiver.1", out var first);
        if (!first)
        {
            show.Set();
            return;
        }

        try
        {
            var app = new App { ShutdownMode = ShutdownMode.OnMainWindowClose };
            app.Run(new MainWindow(show));
        }
        catch (Exception ex)
        {
            MessageBox.Show("无法启动 FishMic。\n" + ex.Message, "FishMic", MessageBoxButton.OK, MessageBoxImage.Error);
        }
        finally
        {
            mutex.ReleaseMutex();
        }
    }
}
