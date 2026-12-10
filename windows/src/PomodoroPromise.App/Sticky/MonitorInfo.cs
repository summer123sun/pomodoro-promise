using System;
using System.Runtime.InteropServices;
using System.Windows;

namespace PomodoroPromise.App.Sticky;

/// <summary>
/// 显示器信息（user32 P/Invoke）：指针所在显示器的工作区与 DPI。
///
/// 背景：<see cref="SystemParameters.WorkArea"/> 只给**主显示器**的工作区，
/// 多显示器场景必须自己问 user32（SPEC §13.5 + 本轮 §17）。
/// </summary>
public sealed class MonitorInfo
{
    /// <summary>该显示器的物理工作区（像素）。</summary>
    public Rect WorkAreaPx { get; }

    /// <summary>该显示器的物理边界（像素）。</summary>
    public Rect BoundsPx { get; }

    /// <summary>该显示器对当前进程生效的 DPI 缩放（DPI / 96）。</summary>
    public double DpiScale { get; }

    /// <summary>显示器句柄。</summary>
    public IntPtr Handle { get; }

    private MonitorInfo(IntPtr handle, Rect boundsPx, Rect workAreaPx, double dpiScale)
    {
        Handle = handle;
        BoundsPx = boundsPx;
        WorkAreaPx = workAreaPx;
        DpiScale = dpiScale;
    }

    /// <summary>取包含该物理点的显示器（找不到时取最近的）。</summary>
    public static MonitorInfo FromPoint(Point physicalPoint)
    {
        IntPtr handle = MonitorFromPoint(new POINT { X = (int)Math.Round(physicalPoint.X), Y = (int)Math.Round(physicalPoint.Y) }, 2 /* MONITOR_DEFAULTTONEAREST */);
        if (handle == IntPtr.Zero) return Primary();

        var info = new MONITORINFO { cbSize = Marshal.SizeOf<MONITORINFO>() };
        if (!GetMonitorInfo(handle, ref info)) return Primary();

        Rect bounds = ToRect(info.rcMonitor);
        Rect work = ToRect(info.rcWork);
        double scale = DpiScaleOf(handle);
        return new MonitorInfo(handle, bounds, work, scale);
    }

    /// <summary>取指针当前所在显示器。</summary>
    public static MonitorInfo FromCursor() => FromPoint(CursorPositionPx());

    /// <summary>主显示器信息。</summary>
    public static MonitorInfo Primary()
    {
        IntPtr handle = MonitorFromPoint(new POINT { X = 0, Y = 0 }, 2);
        if (handle == IntPtr.Zero) return new MonitorInfo(IntPtr.Zero, new Rect(0, 0, 1920, 1080), new Rect(0, 0, 1920, 1080), 1.0);

        var info = new MONITORINFO { cbSize = Marshal.SizeOf<MONITORINFO>() };
        if (!GetMonitorInfo(handle, ref info)) return new MonitorInfo(IntPtr.Zero, new Rect(0, 0, 1920, 1080), new Rect(0, 0, 1920, 1080), 1.0);

        return new MonitorInfo(handle, ToRect(info.rcMonitor), ToRect(info.rcWork), DpiScaleOf(handle));
    }

    /// <summary>当前指针位置（物理像素）。</summary>
    public static Point CursorPositionPx()
    {
        if (GetCursorPos(out POINT p)) return new Point(p.X, p.Y);
        return new Point(0, 0);
    }

    private static double DpiScaleOf(IntPtr monitor)
    {
        // MDT_EFFECTIVE_DPI = 0：进程感知到的该显示器有效 DPI。
        // 进程若是 system-DPI 感知，所有显示器都返回系统 DPI（此时相对缩放系数恒为 1）。
        if (GetDpiForMonitor(monitor, 0, out uint dpiX, out uint _) == 0 && dpiX > 0)
        {
            return dpiX / 96.0;
        }
        return 1.0;
    }

    private static Rect ToRect(RECT r) => new Rect(r.Left, r.Top, r.Right - r.Left, r.Bottom - r.Top);

    [StructLayout(LayoutKind.Sequential)]
    private struct RECT { public int Left, Top, Right, Bottom; }

    [StructLayout(LayoutKind.Sequential)]
    private struct POINT { public int X, Y; }

    [StructLayout(LayoutKind.Sequential)]
    private struct MONITORINFO
    {
        public int cbSize;
        public RECT rcMonitor;
        public RECT rcWork;
        public uint dwFlags;
    }

    [DllImport("user32.dll")]
    private static extern IntPtr MonitorFromPoint(POINT pt, uint dwFlags);

    [DllImport("user32.dll", CharSet = CharSet.Auto)]
    private static extern bool GetMonitorInfo(IntPtr hMonitor, ref MONITORINFO lpmi);

    [DllImport("user32.dll")]
    private static extern bool GetCursorPos(out POINT lpPoint);

    [DllImport("shcore.dll")]
    private static extern int GetDpiForMonitor(IntPtr hmonitor, int dpiType, out uint dpiX, out uint dpiY);
}
