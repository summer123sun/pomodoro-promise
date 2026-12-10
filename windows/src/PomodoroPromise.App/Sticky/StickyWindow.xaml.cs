using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using PomodoroPromise.App.Controls;
using PomodoroPromise.App.Core;
using PomodoroPromise.Domain;

namespace PomodoroPromise.App.Sticky;

/// <summary>
/// 悬浮便签（SPEC §13.5）：
/// 置顶、可拖动；拖到屏幕边缘 24px 内折叠为 44px 宽胶囊并吸附贴边；
/// 悬停 ToolTip 预览内容；单击展开；拖离可脱离贴边。
/// </summary>
public partial class StickyWindow : Window
{
    // 窗口尺寸含 8px 阴影留白（Root.Margin = 8），内容区仍是 44x140 / 320x220
    private const double CapsuleWidth = 60;
    private const double CapsuleHeight = 156;
    private const double ExpandedWidth = 336;
    private const double ExpandedHeight = 236;
    private const double EdgeThreshold = 24;

    private readonly AppController _controller;
    private bool _collapsed;

    public StickyWindow(AppController controller)
    {
        _controller = controller;
        InitializeComponent();
        CapsuleClock.LayoutTransform = new RotateTransform(90);
        _controller.StateChanged += (_, _) => Render();
        _controller.Ticked += (_, _) => RenderClock();
        Loaded += (_, _) =>
        {
            PositionInitial();
            Render();
        };
    }

    /// <summary>当前是否处于胶囊（折叠）态。</summary>
    public bool IsCollapsed => _collapsed;

    private static Rect WorkArea => SystemParameters.WorkArea;

    private void PositionInitial()
    {
        Rect work = WorkArea;
        Left = work.Right - ExpandedWidth - 40;
        Top = work.Top + 40;
    }

    public void Render()
    {
        if (!IsLoaded) return;
        AppState state = _controller.State;
        CommittedEntry? entry = state.Today.Committed.FirstOrDefault(e => e.ActivityId == state.Today.CurrentActivityId);

        StickyTitle.Text = entry?.Title ?? "还没有当前活动";
        StickyStatus.Text = state.Timer.Status switch
        {
            "running" => "进行中",
            "paused" => "已暂停",
            _ => "空闲"
        };
        RenderClock();
        RenderActions();

        // 悬停预览内容（ToolTip）
        var preview = new StackPanel { Margin = new Thickness(6, 4, 6, 4) };
        preview.Children.Add(new TextBlock { Text = entry?.Title ?? "（无当前活动）", FontWeight = FontWeights.SemiBold });
        preview.Children.Add(new TextBlock { Text = "剩余 " + FormatClock(_controller.RemainingSeconds), Margin = new Thickness(0, 3, 0, 0) });
        if (entry is not null)
        {
            preview.Children.Add(new SlotView { Slots = entry.Slots, Margin = new Thickness(0, 4, 0, 0) });
        }
        ToolTipService.SetToolTip(CapsulePanel, preview);
    }

    private void RenderClock()
    {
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

    private bool _dragging;
    private bool _dragMoved;
    private Point _dragStartScreen;
    private double _dragStartLeft;
    private double _dragStartTop;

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
        Root.CaptureMouse();
        e.Handled = true;
    }

    private void OnDragMove(object sender, MouseEventArgs e)
    {
        if (!_dragging) return;
        Point now = PointToScreen(e.GetPosition(this));
        double dx = now.X - _dragStartScreen.X;
        double dy = now.Y - _dragStartScreen.Y;
        if (Math.Abs(dx) > 3 || Math.Abs(dy) > 3) _dragMoved = true;
        if (!_dragMoved) return;

        Left = _dragStartLeft + dx;
        Top = _dragStartTop + dy;
    }

    private void OnDragUp(object sender, MouseButtonEventArgs e)
    {
        if (!_dragging) return;
        _dragging = false;
        Root.ReleaseMouseCapture();

        if (!_dragMoved)
        {
            // 视为点击：胶囊态点击展开
            if (_collapsed) Expand();
            return;
        }

        CheckEdge();
    }

    private void CheckEdge()
    {
        Rect work = WorkArea;
        if (Left <= work.Left + EdgeThreshold)
        {
            Collapse(work.Left);
        }
        else if (Left + Width >= work.Right - EdgeThreshold)
        {
            Collapse(work.Right - CapsuleWidth);
        }
        else if (_collapsed)
        {
            Expand();
        }
    }

    /// <summary>折叠为 44px 胶囊并吸附到指定左边距（180ms CubicEase 过渡，SPEC §15.5）。</summary>
    public void Collapse(double left)
    {
        _collapsed = true;
        Root.Padding = new Thickness(6);
        Root.CornerRadius = new CornerRadius(22);
        Left = left;
        Top = Math.Clamp(Top, WorkArea.Top, Math.Max(WorkArea.Top, WorkArea.Bottom - CapsuleHeight));
        AnimateTransition(CapsuleWidth, CapsuleHeight, 0.0, () =>
        {
            ExpandedPanel.Visibility = Visibility.Collapsed;
            CapsulePanel.Visibility = Visibility.Visible;
        });
    }

    /// <summary>展开为完整便签（180ms CubicEase 过渡，SPEC §15.5）。</summary>
    public void Expand()
    {
        _collapsed = false;
        ExpandedPanel.Visibility = Visibility.Visible;
        CapsulePanel.Visibility = Visibility.Collapsed;
        Root.Padding = new Thickness(12);
        Root.CornerRadius = new CornerRadius(12);
        Rect work = WorkArea;
        Left = Math.Clamp(Left, work.Left + 8, Math.Max(work.Left + 8, work.Right - ExpandedWidth - 8));
        Top = Math.Clamp(Top, work.Top + 8, Math.Max(work.Top + 8, work.Bottom - ExpandedHeight - 8));
        Root.Opacity = 0.0;
        AnimateTransition(ExpandedWidth, ExpandedHeight, 1.0);
    }

    /// <summary>宽度 / 透明度过渡（Storyboard + CubicEase，180ms）。</summary>
    private void AnimateTransition(double targetWidth, double targetHeight, double targetOpacity, Action? completed = null)
    {
        var duration = new Duration(TimeSpan.FromMilliseconds(180));
        var ease = new CubicEase { EasingMode = EasingMode.EaseOut };

        var width = new DoubleAnimation(Width, targetWidth, duration) { EasingFunction = ease };
        var height = new DoubleAnimation(Height, targetHeight, duration) { EasingFunction = ease };
        Storyboard.SetTarget(width, this);
        Storyboard.SetTargetProperty(width, new PropertyPath(Window.WidthProperty));
        Storyboard.SetTarget(height, this);
        Storyboard.SetTargetProperty(height, new PropertyPath(Window.HeightProperty));

        var opacity = new DoubleAnimation(Root.Opacity, targetOpacity, duration)
        {
            EasingFunction = ease,
            FillBehavior = FillBehavior.HoldEnd
        };
        Storyboard.SetTarget(opacity, Root);
        Storyboard.SetTargetProperty(opacity, new PropertyPath(UIElement.OpacityProperty));

        var storyboard = new Storyboard();
        storyboard.Children.Add(width);
        storyboard.Children.Add(height);
        storyboard.Children.Add(opacity);
        storyboard.Completed += (s, e) =>
        {
            Width = targetWidth;
            Height = targetHeight;
            opacity.FillBehavior = FillBehavior.Stop;
            Root.Opacity = 1.0;
            completed?.Invoke();
        };
        storyboard.Begin(this, true);
    }

    private static T? FindAncestor<T>(DependencyObject? element) where T : DependencyObject
    {
        while (element is not null)
        {
            if (element is T typed) return typed;
            element = VisualTreeHelper.GetParent(element);
        }
        return null;
    }

    // ---------------- 小工具 ----------------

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
