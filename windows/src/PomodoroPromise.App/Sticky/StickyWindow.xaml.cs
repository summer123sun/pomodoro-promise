using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Threading;
using PomodoroPromise.App.Controls;
using PomodoroPromise.App.Core;
using PomodoroPromise.Domain;

namespace PomodoroPromise.App.Sticky;

/// <summary>
/// 悬浮便签（SPEC §13.5 + §17）：
/// 置顶、可拖动；拖到屏幕边缘 24px 内折叠为**横向药丸**并吸附贴边；
/// 悬停弹出**可交互预览卡**（独立浮窗，不抢焦点）；单击展开并交接主窗口「今日」视图；
/// 拖离可脱离贴边。贴边落点 / 预览卡夹取 / 胶囊缩放一律按**指针所在显示器**（user32）。
/// </summary>
public partial class StickyWindow : Window
{
    /// <summary>悬停多久弹出预览卡（毫秒）。</summary>
    private const int HoverDelayMs = 320;

    /// <summary>指针轮询间隔（毫秒）。</summary>
    private const int HoverPollMs = 100;

    private readonly AppController _controller;
    private readonly CapsulePreviewWindow _preview;
    private readonly DispatcherTimer _hoverTimer;

    private bool _collapsed;
    private DockEdge _dockEdge = DockEdge.Right;
    private double _relativeScale = 1.0;
    private double _scale = 1.0;

    private bool _dragging;
    private bool _dragMoved;
    private Point _dragStartScreen;
    private double _dragStartLeft;
    private double _dragStartTop;

    private bool _pointerOnCapsule;
    private DateTime _hoverEnteredAt = DateTime.UtcNow;

    public StickyWindow(AppController controller)
    {
        _controller = controller;
        InitializeComponent();

        _preview = new CapsulePreviewWindow(controller);
        _preview.OpenMainWindowRequested += OpenMainWindow;

        _controller.StateChanged += (_, _) => Render();
        _controller.Ticked += (_, _) => RenderClock();

        _hoverTimer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(HoverPollMs) };
        _hoverTimer.Tick += (_, _) => TickHover();

        Loaded += (_, _) =>
        {
            _scale = DpiScale();
            PositionInitial();
            Render();
            _hoverTimer.Start();
        };

        Closed += (_, _) =>
        {
            _hoverTimer.Stop();
            _preview.Close();
        };
    }

    /// <summary>当前是否处于胶囊（折叠）态。</summary>
    public bool IsCollapsed => _collapsed;

    /// <summary>当前贴边方向（胶囊态有效）。</summary>
    public DockEdge DockEdge => _dockEdge;

    // ---------------- 坐标 / 显示器 ----------------

    private double DpiScale()
    {
        double s = VisualTreeHelper.GetDpi(this).DpiScaleX;
        return s > 0 ? s : 1.0;
    }

    private static Rect ToDip(Rect px, double scale) =>
        new Rect(px.X / scale, px.Y / scale, px.Width / scale, px.Height / scale);

    /// <summary>指针所在显示器的工作区（DIP）。</summary>
    private Rect CursorWorkArea()
    {
        MonitorInfo monitor = MonitorInfo.FromCursor();
        return ToDip(monitor.WorkAreaPx, _scale);
    }

    /// <summary>窗口所在显示器的工作区（DIP）。</summary>
    private Rect WindowWorkArea()
    {
        Point px = new Point((Left + Width / 2) * _scale, (Top + Height / 2) * _scale);
        MonitorInfo monitor = MonitorInfo.FromPoint(px);
        return ToDip(monitor.WorkAreaPx, _scale);
    }

    /// <summary>相对缩放系数：目标显示器 DPI / 进程 DPI（单显示器时恒为 1）。</summary>
    private static double RelativeScale(MonitorInfo monitor, double processScale)
    {
        if (monitor.DpiScale <= 0 || processScale <= 0) return 1.0;
        double ratio = monitor.DpiScale / processScale;
        return ratio > 0.2 && ratio < 5 ? ratio : 1.0;
    }

    private void PositionInitial()
    {
        Rect work = WindowWorkArea();
        Left = work.Right - DockGeometry.ExpandedWidth - 40;
        Top = work.Top + 40;
    }

    // ---------------- 渲染 ----------------

    public void Render()
    {
        if (!IsLoaded) return;
        AppState state = _controller.State;
        CommittedEntry? entry = state.Today.Committed.FirstOrDefault(e => e.ActivityId == state.Today.CurrentActivityId);

        StickyTitle.Text = entry?.Title ?? "还没有当前活动";
        CapsuleTitle.Text = entry?.Title ?? "空闲";
        StickyStatus.Text = state.Timer.Status switch
        {
            "running" => "进行中",
            "paused" => "已暂停",
            _ => "空闲"
        };
        RenderClock();
        RenderActions();
    }

    private void RenderClock()
    {
        if (!IsLoaded) return;
        AppState state = _controller.State;
        int total = Math.Max(1, state.Timer.Minutes) * 60;
        int left = _controller.RemainingSeconds;
        StickyRing.Ratio = Math.Clamp((double)left / total, 0d, 1d);
        StickyRing.ClockText = FormatClock(left);
        StickyRing.KindText = KindLabel(state.Timer.Kind);
        StickyRing.Active = state.Timer.Status is "running" or "paused";
        StickyClock.Text = FormatClock(left);
        CapsuleClock.Text = FormatClock(left);
    }

    private void RenderActions()
    {
        StickyActions.Children.Clear();
        AppState state = _controller.State;

        if (state.Timer.Status is not ("running" or "paused"))
        {
            StickyActions.Children.Add(SmallButton("开始", "StickyStart", OnStart));
        }
        else if (state.Timer.Status == "running")
        {
            StickyActions.Children.Add(SmallButton("暂停", "StickyPause", () =>
                _controller.MutateVoid((svc, st) => svc.TimerPause(st))));
            StickyActions.Children.Add(SmallButton("放弃", "StickyStop", OnStop));
        }
        else
        {
            StickyActions.Children.Add(SmallButton("继续", "StickyResume", () =>
                _controller.MutateVoid((svc, st) => svc.TimerResume(st))));
        }
    }

    private void OnStart()
    {
        AppState state = _controller.State;
        string? activityId = state.Today.CurrentActivityId;
        if (string.IsNullOrEmpty(activityId))
        {
            _controller.SetStatus("请先选一个当前活动");
            return;
        }
        _controller.MutateVoid((svc, st) => svc.TimerStart(st, new TimerInput
        {
            Kind = "focus",
            Minutes = st.Settings.PomodoroMinutes,
            ActivityId = activityId
        }));
    }

    private void OnStop()
    {
        _controller.MutateVoid((svc, st) => svc.TimerStop(st));
        SoundService.Thunk();
    }

    // ---------------- 拖动 / 贴边 / 折叠 ----------------

    protected override void OnMouseDown(MouseButtonEventArgs e)
    {
        base.OnMouseDown(e);
    }

    protected override void OnMouseUp(MouseButtonEventArgs e)
    {
        base.OnMouseUp(e);
    }

    private void OnDragDown(object sender, MouseButtonEventArgs e)
    {
        // 按钮上的点击不触发拖动
        if (FindAncestor<Button>(e.OriginalSource as DependencyObject) is not null) return;

        _dragging = true;
        _dragMoved = false;
        // 记录光标位置（不是窗口原点），否则任何点击都会被误判为拖动
        _dragStartScreen = PointToScreen(e.GetPosition(this));
        _dragStartLeft = Left;
        _dragStartTop = Top;
        RootHost.CaptureMouse();
        e.Handled = true;
    }

    private void OnDragMove(object sender, MouseEventArgs e)
    {
        if (!_dragging) return;
        Point now = PointToScreen(e.GetPosition(this));
        // 屏幕坐标是**物理像素**，窗口位置是 **DIP**：必须按 DPI 换算，否则高 DPI 下窗口会「飞」得比指针快
        double dx = (now.X - _dragStartScreen.X) / _scale;
        double dy = (now.Y - _dragStartScreen.Y) / _scale;
        if (Math.Abs(dx) > 3 || Math.Abs(dy) > 3) _dragMoved = true;
        if (!_dragMoved) return;

        Left = _dragStartLeft + dx;
        Top = _dragStartTop + dy;
    }

    private void OnDragUp(object sender, MouseButtonEventArgs e)
    {
        if (!_dragging) return;
        _dragging = false;
        RootHost.ReleaseMouseCapture();

        if (!_dragMoved)
        {
            // 视为点击：胶囊态点击 → 展开便签 + 交接主窗口「今日」视图（SPEC §17）
            if (_collapsed)
            {
                Expand();
                OpenMainWindow();
            }
            return;
        }

        CheckEdge();
    }

    /// <summary>
    /// 拖拽结束后判定贴边：按**指针所在显示器**的工作区，
    /// 距边缘 24px 内折叠贴边（SPEC §13.5 的 24px 吸附阈值保持不变）。
    /// </summary>
    private void CheckEdge()
    {
        Rect work = CursorWorkArea();
        double threshold = DockGeometry.EdgeThreshold;

        if (Left <= work.Left + threshold) Collapse(DockEdge.Left);
        else if (Left + Width >= work.Right - threshold) Collapse(DockEdge.Right);
        else if (Top <= work.Top + threshold) Collapse(DockEdge.Top);
        else if (Top + Height >= work.Bottom - threshold) Collapse(DockEdge.Bottom);
        else if (_collapsed) Expand();
    }

    /// <summary>折叠为横向药丸并吸附到指定边缘（180ms CubicEase，SPEC §15.5）。</summary>
    public void Collapse(DockEdge edge)
    {
        _collapsed = true;
        _dockEdge = edge;
        HidePreview();

        MonitorInfo monitor = MonitorInfo.FromCursor();
        _relativeScale = RelativeScale(monitor, _scale);
        Size windowSize = DockGeometry.CapsuleWindowSize(_relativeScale);

        Rect work = ToDip(monitor.WorkAreaPx, _scale);
        Point target = DockGeometry.DockPoint(work, windowSize, edge, Left, Top);

        Root.Visibility = Visibility.Collapsed;
        CapsulePanel.Visibility = Visibility.Visible;
        UpdateCapsuleVisual();

        Left = target.X;
        Top = target.Y;
        AnimateTransition(windowSize.Width, windowSize.Height, () =>
        {
            Root.Visibility = Visibility.Collapsed;
            CapsulePanel.Visibility = Visibility.Visible;
            UpdateCapsuleVisual();
        });
    }

    /// <summary>展开为完整便签（180ms CubicEase 过渡，SPEC §15.5）。</summary>
    public void Expand()
    {
        if (!_collapsed) return;
        _collapsed = false;
        HidePreview();

        Rect work = WindowWorkArea();
        Left = Math.Clamp(Left, work.Left + DockGeometry.ShadowMargin,
            Math.Max(work.Left + DockGeometry.ShadowMargin, work.Right - DockGeometry.ExpandedWidth - DockGeometry.ShadowMargin));
        Top = Math.Clamp(Top, work.Top + DockGeometry.ShadowMargin,
            Math.Max(work.Top + DockGeometry.ShadowMargin, work.Bottom - DockGeometry.ExpandedHeight - DockGeometry.ShadowMargin));

        AnimateTransition(DockGeometry.ExpandedWidth, DockGeometry.ExpandedHeight, () =>
        {
            Root.Visibility = Visibility.Visible;
            CapsulePanel.Visibility = Visibility.Collapsed;
        });
    }

    /// <summary>按当前贴边方向与尺寸重算药丸外形。</summary>
    private void UpdateCapsuleVisual()
    {
        Size visible = DockGeometry.CapsuleSize(_relativeScale);
        CapsulePath.Data = DockGeometry.CapsuleGeometry(new Rect(0, 0, visible.Width, visible.Height), _dockEdge, visible.Height / 2);
        CapsuleTitle.MaxWidth = Math.Max(40, visible.Width - 118);
    }

    /// <summary>宽度 / 高度 / 透明度过渡（Storyboard + CubicEase，180ms）。</summary>
    private void AnimateTransition(double targetWidth, double targetHeight, Action? completed = null)
    {
        var duration = new Duration(TimeSpan.FromMilliseconds(180));
        var ease = new CubicEase { EasingMode = EasingMode.EaseOut };

        var width = new DoubleAnimation(Width, targetWidth, duration) { EasingFunction = ease };
        var height = new DoubleAnimation(Height, targetHeight, duration) { EasingFunction = ease };
        Storyboard.SetTarget(width, this);
        Storyboard.SetTargetProperty(width, new PropertyPath(Window.WidthProperty));
        Storyboard.SetTarget(height, this);
        Storyboard.SetTargetProperty(height, new PropertyPath(Window.HeightProperty));

        // 淡入必须**以 1.0 收尾**：早前版本把透明度动画到 0 且用 HoldEnd 钉死，
        // 结果整窗 alpha=0 —— 胶囊看不见、也整窗点不到（分层窗口按 alpha 命中测试）。
        RootHost.Opacity = 0.35;
        var opacity = new DoubleAnimation(RootHost.Opacity, 1.0, duration)
        {
            EasingFunction = ease,
            FillBehavior = FillBehavior.HoldEnd
        };
        Storyboard.SetTarget(opacity, RootHost);
        Storyboard.SetTargetProperty(opacity, new PropertyPath(UIElement.OpacityProperty));

        var storyboard = new Storyboard();
        storyboard.Children.Add(width);
        storyboard.Children.Add(height);
        storyboard.Children.Add(opacity);
        storyboard.Completed += (s, e) =>
        {
            Width = targetWidth;
            Height = targetHeight;
            RootHost.Opacity = 1.0;
            completed?.Invoke();
        };
        storyboard.Begin(this, true);
    }

    // ---------------- 悬停预览卡 ----------------

    private void TickHover()
    {
        if (_dragging)
        {
            // 拖动开始立即收起预览卡（PaperTodo 的 drag protection）
            HidePreview();
            return;
        }

        Point cursor = MonitorInfo.CursorPositionPx();
        bool onCapsule = IsPointerOverCapsule(cursor);
        bool onCard = IsPointerOverPreview(cursor);

        if (onCapsule)
        {
            if (!_pointerOnCapsule)
            {
                _pointerOnCapsule = true;
                _hoverEnteredAt = DateTime.UtcNow;
            }
            if (!_preview.IsVisible && (DateTime.UtcNow - _hoverEnteredAt).TotalMilliseconds >= HoverDelayMs)
            {
                _preview.ShowAt(cursor);
            }
            return;
        }

        _pointerOnCapsule = false;
        if (_preview.IsVisible && !onCard) HidePreview();
    }

    private bool IsPointerOverCapsule(Point cursorPx)
    {
        if (!_collapsed) return false;
        Size visible = DockGeometry.CapsuleSize(_relativeScale);
        Rect dip = new Rect(Left + DockGeometry.ShadowMargin, Top + DockGeometry.ShadowMargin, visible.Width, visible.Height);
        return ToPx(dip).Contains(cursorPx);
    }

    private bool IsPointerOverPreview(Point cursorPx)
    {
        if (!_preview.IsVisible) return false;
        Rect dip = new Rect(_preview.Left, _preview.Top, _preview.ActualWidth, _preview.ActualHeight);
        return ToPx(dip).Contains(cursorPx);
    }

    private Rect ToPx(Rect dip) =>
        new Rect(dip.X * _scale, dip.Y * _scale, dip.Width * _scale, dip.Height * _scale);

    private void HidePreview()
    {
        _pointerOnCapsule = false;
        _preview.HideCard();
    }

    /// <summary>无缝隙交接：打开 / 聚焦主窗口并切到「今日」视图。</summary>
    private void OpenMainWindow()
    {
        if (Application.Current is not PomodoroPromise.App.App app) return;
        var shell = app.Shell;
        if (shell is null) return;
        if (!shell.IsVisible) shell.Show();
        shell.Show("today");
        shell.Activate();
    }

    // ---------------- 小工具 ----------------

    private static T? FindAncestor<T>(DependencyObject? element) where T : DependencyObject
    {
        while (element is not null)
        {
            if (element is T typed) return typed;
            element = VisualTreeHelper.GetParent(element);
        }
        return null;
    }

    private static string FormatClock(int totalSeconds)
    {
        int s = Math.Max(0, totalSeconds);
        int m = Math.Min(99, s / 60);
        return m.ToString("00") + ":" + (s % 60).ToString("00");
    }

    private static string KindLabel(string kind) => kind switch
    {
        "shortBreak" => "短休息",
        "longBreak" => "长休息",
        "transaction" => "事务钟",
        _ => "专注"
    };

    private static Button SmallButton(string label, string automationId, Action onClick)
    {
        var button = new Button { Content = label, Padding = new Thickness(8, 3, 8, 3), Margin = new Thickness(0, 0, 6, 0), FontSize = 12 };
        System.Windows.Automation.AutomationProperties.SetAutomationId(button, automationId);
        button.Click += (_, _) => onClick();
        return button;
    }
}
