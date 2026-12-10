using System.Windows;
using System.Windows.Media;

namespace PomodoroPromise.App.Sticky;

/// <summary>贴边方向。</summary>
public enum DockEdge
{
    /// <summary>贴左边缘（胶囊左侧平齐、右侧全圆）。</summary>
    Left,
    /// <summary>贴右边缘（胶囊右侧平齐、左侧全圆）。</summary>
    Right,
    /// <summary>贴上边缘（胶囊上侧平齐、下侧全圆）。</summary>
    Top,
    /// <summary>贴下边缘（胶囊下侧平齐、上侧全圆）。</summary>
    Bottom
}

/// <summary>
/// 胶囊 / 预览卡的**纯几何**计算（不触碰窗口、不调用 user32，可直接单测）。
/// 坐标系统一为 WPF 设备无关单位（DIP）；物理像素 ↔ DIP 的换算由调用方完成。
/// </summary>
public static class DockGeometry
{
    /// <summary>胶囊基准宽（DIP，横向药丸）。</summary>
    public const double CapsuleBaseWidth = 210;

    /// <summary>胶囊基准高（DIP，约 46px，对齐 PaperTodo 胶囊高度量级）。</summary>
    public const double CapsuleBaseHeight = 46;

    /// <summary>展开态窗口尺寸（DIP，SPEC §13.5 保持 336×236）。</summary>
    public const double ExpandedWidth = 336;

    /// <summary>展开态窗口尺寸（DIP）。</summary>
    public const double ExpandedHeight = 236;

    /// <summary>拖到边缘多少像素内触发折叠贴边（SPEC §13.5）。</summary>
    public const double EdgeThreshold = 24;

    /// <summary>阴影留白（窗口四边各留出的透明边距）。</summary>
    public const double ShadowMargin = 8;

    /// <summary>预览卡宽度（DIP）。</summary>
    public const double PreviewCardWidth = 300;

    /// <summary>预览卡最大高度（DIP，超出则内部滚动）。</summary>
    public const double PreviewCardMaxHeight = 360;

    /// <summary>胶囊可见区尺寸（不含阴影留白）。</summary>
    public static Size CapsuleSize(double relativeScale)
    {
        double s = relativeScale > 0 ? relativeScale : 1.0;
        return new Size(CapsuleBaseWidth * s, CapsuleBaseHeight * s);
    }

    /// <summary>胶囊态**窗口**尺寸 = 可见胶囊 + 两侧阴影留白。</summary>
    public static Size CapsuleWindowSize(double relativeScale)
    {
        Size visible = CapsuleSize(relativeScale);
        return new Size(visible.Width + ShadowMargin * 2, visible.Height + ShadowMargin * 2);
    }

    /// <summary>
    /// 贴边落点：返回**窗口**左上角坐标，保证可见胶囊正好贴住工作区对应边缘。
    /// </summary>
    public static Point DockPoint(Rect workArea, Size windowSize, DockEdge edge, double preferredLeft, double preferredTop)
    {
        double minX = workArea.Left - ShadowMargin;
        double maxX = workArea.Right - windowSize.Width + ShadowMargin;
        double minY = workArea.Top - ShadowMargin;
        double maxY = workArea.Bottom - windowSize.Height + ShadowMargin;

        double x;
        double y;
        switch (edge)
        {
            case DockEdge.Left:
                x = minX;
                y = preferredTop;
                break;
            case DockEdge.Right:
                x = maxX;
                y = preferredTop;
                break;
            case DockEdge.Top:
                x = preferredLeft;
                y = minY;
                break;
            default:
                x = preferredLeft;
                y = maxY;
                break;
        }

        x = Math.Clamp(x, Math.Min(minX, maxX), Math.Max(minX, maxX));
        y = Math.Clamp(y, Math.Min(minY, maxY), Math.Max(minY, maxY));
        return new Point(x, y);
    }

    /// <summary>
    /// 预览卡夹取：保证卡片完整落在工作区内（不出屏）。
    /// </summary>
    public static Point ClampCardPosition(Size cardSize, Point desired, Rect workArea)
    {
        double maxX = workArea.Right - cardSize.Width;
        double maxY = workArea.Bottom - cardSize.Height;
        double x = Math.Clamp(desired.X, workArea.Left, Math.Max(workArea.Left, maxX));
        double y = Math.Clamp(desired.Y, workArea.Top, Math.Max(workArea.Top, maxY));
        return new Point(x, y);
    }

    /// <summary>
    /// 胶囊外形：贴边一侧为直角，另一侧全圆（PaperTodo 的「半粒药丸」）。
    /// </summary>
    public static Geometry CapsuleGeometry(Rect bounds, DockEdge edge, double radius)
    {
        double x = bounds.X;
        double y = bounds.Y;
        double w = bounds.Width;
        double h = bounds.Height;
        double r = Math.Min(radius, Math.Min(w, h) / 2);

        var figure = new PathFigure { StartPoint = new Point(x, y), IsClosed = true };
        switch (edge)
        {
            case DockEdge.Left:
                figure.Segments.Add(new LineSegment(new Point(x + w - r, y), true));
                figure.Segments.Add(Arc(new Point(x + w, y + r), r, SweepDirection.Clockwise));
                figure.Segments.Add(new LineSegment(new Point(x + w, y + h - r), true));
                figure.Segments.Add(Arc(new Point(x + w - r, y + h), r, SweepDirection.Clockwise));
                figure.Segments.Add(new LineSegment(new Point(x, y + h), true));
                break;
            case DockEdge.Right:
                figure.StartPoint = new Point(x + w, y);
                figure.Segments.Add(new LineSegment(new Point(x + r, y), true));
                figure.Segments.Add(Arc(new Point(x, y + r), r, SweepDirection.Counterclockwise));
                figure.Segments.Add(new LineSegment(new Point(x, y + h - r), true));
                figure.Segments.Add(Arc(new Point(x + r, y + h), r, SweepDirection.Counterclockwise));
                figure.Segments.Add(new LineSegment(new Point(x + w, y + h), true));
                break;
            case DockEdge.Top:
                figure.Segments.Add(new LineSegment(new Point(x + w, y), true));
                figure.Segments.Add(new LineSegment(new Point(x + w, y + h - r), true));
                figure.Segments.Add(Arc(new Point(x + w - r, y + h), r, SweepDirection.Clockwise));
                figure.Segments.Add(new LineSegment(new Point(x + r, y + h), true));
                figure.Segments.Add(Arc(new Point(x, y + h - r), r, SweepDirection.Clockwise));
                break;
            default:
                figure.Segments.Add(new LineSegment(new Point(x, y + h), true));
                figure.Segments.Add(new LineSegment(new Point(x + w, y + h), true));
                figure.Segments.Add(new LineSegment(new Point(x + w, y + r), true));
                figure.Segments.Add(Arc(new Point(x + w - r, y), r, SweepDirection.Counterclockwise));
                figure.Segments.Add(new LineSegment(new Point(x + r, y), true));
                figure.Segments.Add(Arc(new Point(x, y + r), r, SweepDirection.Counterclockwise));
                break;
        }

        var geometry = new PathGeometry();
        geometry.Figures.Add(figure);
        geometry.Freeze();
        return geometry;
    }

    private static ArcSegment Arc(Point to, double r, SweepDirection sweep) =>
        new ArcSegment(to, new Size(r, r), 0, false, sweep, true);
}
