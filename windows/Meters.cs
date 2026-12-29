using System;
using System.Windows;
using System.Windows.Media;

namespace FishMic;

// Display the input, including when local playback is muted. No audio samples
// are retained here, just the last few seconds of peak levels for the meter.
internal sealed class Meter : FrameworkElement
{
    const int Count = 65;
    readonly double[] peaks = new double[Count];
    readonly Brush signal = new LinearGradientBrush(Color.FromRgb(0, 170, 153), Color.FromRgb(63, 209, 192), 90);
    readonly Brush dot = new SolidColorBrush(Color.FromRgb(182, 215, 217));
    readonly Brush hot = new SolidColorBrush(Color.FromRgb(226, 123, 61));
    readonly Pen guide = new(new SolidColorBrush(Color.FromArgb(26, 55, 128, 134)), 1);
    int next;
    int quietFrames = Count;

    public void Add(int amplitude)
    {
        if (amplitude == 0 && quietFrames >= Count) return;
        quietFrames = amplitude > 0 ? 0 : quietFrames + 1;
        peaks[next] = Math.Clamp(1 + 20 * Math.Log10(Math.Max(amplitude, 1) / 32768d) / 56, 0, 1);
        next = (next + 1) % Count;
        InvalidateVisual();
    }

    protected override void OnRender(DrawingContext dc)
    {
        var step = ActualWidth / Count;
        var width = Math.Max(1, step - 2);
        var center = ActualHeight / 2;
        for (int i = 0; i < 5; i++)
        {
            var x = i * (ActualWidth - step) / 4 + step / 2;
            dc.DrawLine(guide, new Point(x, 0), new Point(x, ActualHeight));
        }
        for (int i = 0; i < Count; i++)
        {
            var amount = peaks[(i + next) % Count];
            var half = Math.Max(width / 2, amount * center);
            var bar = new Rect((i + .5) * step - width / 2, center - half, width, half * 2);
            dc.DrawRoundedRectangle(amount <= .02 ? dot : amount > .96 ? hot : signal, null, bar, width / 2, width / 2);
        }
    }
}

// Decorative echo lines framing the pairing code. They never represent a signal.
internal sealed class EchoLines : FrameworkElement
{
    protected override void OnRender(DrawingContext dc)
    {
        dc.PushClip(new RectangleGeometry(new Rect(RenderSize), 22, 22));
        for (int i = 0; i <= 15; i++)
        {
            double y = ActualHeight * .43 - 55 + 6 * i;
            var path = new StreamGeometry();
            using (var stream = path.Open())
            {
                stream.BeginFigure(new Point(-4, y + i * 2), false, false);
                stream.BezierTo(new Point(78, y + 80 - 10 * i), new Point(95, y - 68), new Point(175, y), true, true);
                stream.BezierTo(new Point(280, y + 85), new Point(292, y + 18 - i * 7), new Point(ActualWidth + 4, y - 22), true, true);
            }
            dc.DrawGeometry(null, new Pen(new SolidColorBrush(Color.FromArgb((byte)(24 + i), 15, 178, 163)), 1), path);
        }
        dc.Pop();
    }
}
