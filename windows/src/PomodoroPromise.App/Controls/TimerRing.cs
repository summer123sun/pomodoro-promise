using System.Globalization;
using System.Windows;
using System.Windows.Media;

namespace PomodoroPromise.App.Controls;

/// <summary>
/// 环形计时进度（复刻 public/js/timer.js 的 SVG 环）。
/// 倒数语义：剩余比例越大，圆环越满。
/// </summary>
public sealed class TimerRing : FrameworkElement
{
    public static readonly DependencyProperty RatioProperty =
        DependencyProperty.Register(nameof(Ratio), typeof(double), typeof(TimerRing),
            new FrameworkPropertyMetadata(0d, FrameworkPropertyMetadataOptions.AffectsRender));

    public static readonly DependencyProperty ClockTextProperty =
        DependencyProperty.Register(nameof(ClockText), typeof(string), typeof(TimerRing),
            new FrameworkPropertyMetadata("00:00", FrameworkPropertyMetadataOptions.AffectsRender));

    public static readonly DependencyProperty KindTextProperty =
        DependencyProperty.Register(nameof(KindText), typeof(string), typeof(TimerRing),
            new FrameworkPropertyMetadata("", FrameworkPropertyMetadataOptions.AffectsRender));

    public static readonly DependencyProperty ActiveProperty =
        DependencyProperty.Register(nameof(Active), typeof(bool), typeof(TimerRing),
            new FrameworkPropertyMetadata(false, FrameworkPropertyMetadataOptions.AffectsRender));

    /// <summary>剩余比例 0~1。</summary>
    public double Ratio
    {
        get => (double)GetValue(RatioProperty);
        set => SetValue(RatioProperty, value);
    }

    /// <summary>倒计时文本（MM:SS）。</summary>
    public string ClockText
    {
        get => (string)GetValue(ClockTextProperty);
        set => SetValue(ClockTextProperty, value);
    }

    /// <summary>计时类型文本。</summary>
    public string KindText
    {
        get => (string)GetValue(KindTextProperty);
        set => SetValue(KindTextProperty, value);
    }

    /// <summary>是否处于运行/暂停状态（未激活时画灰色）。</summary>
    public bool Active
    {
        get => (bool)GetValue(ActiveProperty);
        set => SetValue(ActiveProperty, value);
    }

    // 画刷用 DynamicResource 绑定（SPEC §15.3）：换主题时自绘内容跟着变。

    public static readonly DependencyProperty TrackBrushProperty =
        DependencyProperty.Register(nameof(TrackBrush), typeof(Brush), typeof(TimerRing),
            new FrameworkPropertyMetadata(null, FrameworkPropertyMetadataOptions.AffectsRender));

    /// <summary>轨道颜色（默认取应用资源 LineBrush）。</summary>
    public Brush? TrackBrush
    {
        get => (Brush?)GetValue(TrackBrushProperty);
        set => SetValue(TrackBrushProperty, value);
    }

    public static readonly DependencyProperty BarBrushProperty =
        DependencyProperty.Register(nameof(BarBrush), typeof(Brush), typeof(TimerRing),
            new FrameworkPropertyMetadata(null, FrameworkPropertyMetadataOptions.AffectsRender));

    /// <summary>进度弧颜色（默认取应用资源 TomatoBrush）。</summary>
    public Brush? BarBrush
    {
        get => (Brush?)GetValue(BarBrushProperty);
        set => SetValue(BarBrushProperty, value);
    }

    public static readonly DependencyProperty ClockBrushProperty =
        DependencyProperty.Register(nameof(ClockBrush), typeof(Brush), typeof(TimerRing),
            new FrameworkPropertyMetadata(null, FrameworkPropertyMetadataOptions.AffectsRender));

    /// <summary>倒计时文字颜色（默认取应用资源 InkBrush）。</summary>
    public Brush? ClockBrush
    {
        get => (Brush?)GetValue(ClockBrushProperty);
        set => SetValue(ClockBrushProperty, value);
    }

    public static readonly DependencyProperty KindBrushProperty =
        DependencyProperty.Register(nameof(KindBrush), typeof(Brush), typeof(TimerRing),
            new FrameworkPropertyMetadata(null, FrameworkPropertyMetadataOptions.AffectsRender));

    /// <summary>类型文字颜色（默认取应用资源 MutedBrush）。</summary>
    public Brush? KindBrush
    {
        get => (Brush?)GetValue(KindBrushProperty);
        set => SetValue(KindBrushProperty, value);
    }

    /// <summary>取绑定的画刷；没绑定就回落到应用资源里的同名画刷。</summary>
    private Brush ResolveBrush(Brush? bound, string resourceKey, Color fallback)
    {
        if (bound is not null) return bound;
        if (Application.Current?.TryFindResource(resourceKey) is Brush found) return found;
        return new SolidColorBrush(fallback);
    }

    /// <summary>
    /// 按可用空间测量（上限 200），避免在窄容器里强行占满导致父容器被撑高、控件被裁切。
    /// </summary>
    protected override Size MeasureOverride(Size availableSize)
    {
        double w = double.IsInfinity(availableSize.Width) || availableSize.Width <= 0 ? 200 : Math.Min(availableSize.Width, 200);
        double h = double.IsInfinity(availableSize.Height) || availableSize.Height <= 0 ? 200 : Math.Min(availableSize.Height, 200);
        return new Size(w, h);
    }

    protected override Size ArrangeOverride(Size finalSize) => finalSize;

    protected override void OnRender(DrawingContext dc)
    {
        double size = Math.Min(ActualWidth, ActualHeight);
        if (size <= 0) return;

        double radius = size * 0.44;
        double stroke = size * 0.06;
        var center = new Point(ActualWidth / 2, ActualHeight / 2);

        var trackPen = new Pen(ResolveBrush(TrackBrush, "LineBrush", Color.FromRgb(0xE3, 0xDC, 0xD1)), stroke);
        dc.DrawEllipse(null, trackPen, center, radius, radius);

        double ratio = Math.Clamp(Ratio, 0d, 1d);
        if (ratio > 0.0001)
        {
            double sweep = 360d * ratio;
            var geometry = new StreamGeometry();
            using (StreamGeometryContext ctx = geometry.Open())
            {
                ctx.BeginFigure(PointOn(center, radius, -90d), false, false);
                ctx.ArcTo(PointOn(center, radius, -90d + sweep), new Size(radius, radius), 0d,
                    sweep > 180d, SweepDirection.Clockwise, true, false);
            }
            Brush bar = Active
                ? ResolveBrush(BarBrush, "TomatoBrush", Color.FromRgb(0xE4, 0x57, 0x2E))
                : ResolveBrush(null, "MutedBrush", Color.FromRgb(0xC9, 0xC1, 0xB6));
            dc.DrawGeometry(null, new Pen(bar, stroke) { StartLineCap = PenLineCap.Round, EndLineCap = PenLineCap.Round }, geometry);
        }

        double dip = 96d;
        var clock = new FormattedText(
            ClockText,
            CultureInfo.CurrentCulture,
            FlowDirection.LeftToRight,
            new Typeface(new FontFamily("Consolas"), FontStyles.Normal, FontWeights.Bold, FontStretches.Normal),
            size * 0.20,
            ResolveBrush(ClockBrush, "InkBrush", Color.FromRgb(0x33, 0x32, 0x2E)),
            dip);
        dc.DrawText(clock, new Point(center.X - clock.Width / 2, center.Y - clock.Height / 2 - size * 0.03));

        if (!string.IsNullOrEmpty(KindText))
        {
            var kind = new FormattedText(
                KindText,
                CultureInfo.CurrentCulture,
                FlowDirection.LeftToRight,
                new Typeface(new FontFamily("Microsoft YaHei UI"), FontStyles.Normal, FontWeights.Normal, FontStretches.Normal),
                size * 0.065,
                ResolveBrush(KindBrush, "MutedBrush", Color.FromRgb(0x8A, 0x81, 0x78)),
                dip);
            dc.DrawText(kind, new Point(center.X - kind.Width / 2, center.Y + clock.Height * 0.35));
        }
    }

    private static Point PointOn(Point center, double radius, double degrees)
    {
        double rad = degrees * Math.PI / 180d;
        return new Point(center.X + radius * Math.Cos(rad), center.Y + radius * Math.Sin(rad));
    }
}
