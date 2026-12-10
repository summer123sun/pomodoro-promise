using System.Windows;
using System.Windows.Media;
using PomodoroPromise.Domain;

namespace PomodoroPromise.App.Controls;

/// <summary>
/// 预估格渲染（SPEC §13.4 符号渲染约定）。
/// 几何与配色复刻 android/app/src/main/java/com/xy/promisepromise/ui/SlotsView.java：
/// 形状 17、圆角 2、描边 1.8、X 为番茄红、内缩 0.32。
/// 严格按 slots 数组顺序渲染，不重排。
/// </summary>
public sealed class SlotView : FrameworkElement
{
    public static readonly DependencyProperty SlotsProperty =
        DependencyProperty.Register(
            nameof(Slots),
            typeof(IList<Slot>),
            typeof(SlotView),
            new FrameworkPropertyMetadata(null, FrameworkPropertyMetadataOptions.AffectsMeasure | FrameworkPropertyMetadataOptions.AffectsRender));

    public IList<Slot>? Slots
    {
        get => (IList<Slot>?)GetValue(SlotsProperty);
        set => SetValue(SlotsProperty, value);
    }

    private const double Shape = 17;
    private const double Gap = 5;

    // 画刷用 DynamicResource 绑定（SPEC §15.3）：换主题时自绘内容跟着变。

    public static readonly DependencyProperty StrokeBrushProperty =
        DependencyProperty.Register(nameof(StrokeBrush), typeof(Brush), typeof(SlotView),
            new FrameworkPropertyMetadata(null, FrameworkPropertyMetadataOptions.AffectsRender));

    /// <summary>形状描边颜色（默认取应用资源 InkBrush）。</summary>
    public Brush? StrokeBrush
    {
        get => (Brush?)GetValue(StrokeBrushProperty);
        set => SetValue(StrokeBrushProperty, value);
    }

    public static readonly DependencyProperty CrossBrushProperty =
        DependencyProperty.Register(nameof(CrossBrush), typeof(Brush), typeof(SlotView),
            new FrameworkPropertyMetadata(null, FrameworkPropertyMetadataOptions.AffectsRender));

    /// <summary>红色 X 颜色（默认取应用资源 TomatoBrush）。</summary>
    public Brush? CrossBrush
    {
        get => (Brush?)GetValue(CrossBrushProperty);
        set => SetValue(CrossBrushProperty, value);
    }

    private Brush ResolveBrush(Brush? bound, string resourceKey, Color fallback)
    {
        if (bound is not null) return bound;
        if (Application.Current?.TryFindResource(resourceKey) is Brush found) return found;
        return new SolidColorBrush(fallback);
    }

    protected override Size MeasureOverride(Size availableSize)
    {
        IList<Slot>? slots = Slots;
        if (slots is null || slots.Count == 0) return new Size(0, 0);
        double width = slots.Count * Shape + (slots.Count - 1) * Gap;
        return new Size(width, Shape * 1.45);
    }

    protected override Size ArrangeOverride(Size finalSize) => finalSize;

    protected override void OnRender(DrawingContext dc)
    {
        IList<Slot>? slots = Slots;
        if (slots is null || slots.Count == 0) return;

        var ink = new Pen(ResolveBrush(StrokeBrush, "InkBrush", Color.FromRgb(0x33, 0x32, 0x2E)), 1.8);
        var cross = new Pen(ResolveBrush(CrossBrush, "TomatoBrush", Color.FromRgb(0xE4, 0x57, 0x2E)), 2.0)
        {
            StartLineCap = PenLineCap.Round,
            EndLineCap = PenLineCap.Round
        };

        double x = 0;
        double top = (ActualHeight - Shape) / 2;

        foreach (Slot slot in slots)
        {
            var box = new Rect(x, top, Shape, Shape);

            if (slot.Kind == SlotKind.Box)
            {
                dc.DrawRoundedRectangle(null, ink, box, 2, 2);
            }
            else if (slot.Kind == SlotKind.Circle)
            {
                dc.DrawEllipse(null, ink, new Point(box.Left + box.Width / 2, box.Top + box.Height / 2), Shape / 2, Shape / 2);
            }
            else
            {
                var geometry = new StreamGeometry();
                using (StreamGeometryContext ctx = geometry.Open())
                {
                    ctx.BeginFigure(new Point(x + Shape / 2, top), true, true);
                    ctx.LineTo(new Point(x + Shape, top + Shape), true, false);
                    ctx.LineTo(new Point(x, top + Shape), true, false);
                }
                dc.DrawGeometry(null, ink, geometry);
            }

            if (slot.Filled)
            {
                double inset = Shape * 0.32;
                dc.DrawLine(cross, new Point(box.Left + inset, box.Top + inset), new Point(box.Right - inset, box.Bottom - inset));
                dc.DrawLine(cross, new Point(box.Right - inset, box.Top + inset), new Point(box.Left + inset, box.Bottom - inset));
            }

            x += Shape + Gap;
        }
    }
}
