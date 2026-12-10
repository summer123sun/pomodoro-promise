using System;
using System.Text.Json;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Threading;
using PomodoroPromise.App.Controls;
using PomodoroPromise.App.Core;
using PomodoroPromise.Domain;

namespace PomodoroPromise.App.Sticky;

/// <summary>
/// 悬停预览卡（PaperTodo 的 Hover Preview Card 形态，clean-room 独立实现）：
/// 独立无边框浮窗、不抢焦点、可交互；内容 = 小计时环 + 今日待办清单 + 计时操作。
///
/// 规则口径：**不在 UI 层重算任何规则**（SPEC §12.1 / §13.1），
/// 勾选走领域服务（TodayFinish / TodayUndoFinish），画 X 走领域服务（TodaySlot）。
/// </summary>
public partial class CapsulePreviewWindow : Window
{
    private readonly AppController _controller;
    private bool _rendering;
    private Point _anchorPx;

    /// <summary>点击卡片标题区 → 请求打开主窗口（今日视图）。</summary>
    public event Action? OpenMainWindowRequested;

    public CapsulePreviewWindow(AppController controller)
    {
        _controller = controller;
        InitializeComponent();
        _controller.StateChanged += (_, _) => Render();
        _controller.Ticked += (_, _) => RenderClock();
        TitleText.MouseLeftButtonUp += (_, _) => OpenMainWindowRequested?.Invoke();
        SizeChanged += (_, _) => Position(_anchorPx);
        Loaded += (_, _) => Render();
    }

    /// <summary>在指针附近弹出预览卡（位置夹在指针所在显示器的工作区内）。</summary>
    public void ShowAt(Point pointerPx)
    {
        _anchorPx = pointerPx;
        if (!IsVisible)
        {
            // 先 Show()：Loaded 之后 IsLoaded 才为 true，Render 的守卫才放行
            Show();
            Dispatcher.BeginInvoke(DispatcherPriority.Loaded, new Action(() => Position(pointerPx)));
        }
        Render();
        Position(pointerPx);
    }

    /// <summary>收起预览卡。</summary>
    public void HideCard()
    {
        if (IsVisible) Hide();
    }

    /// <summary>按真实尺寸把卡片夹进指针所在显示器的工作区。</summary>
    private void Position(Point pointerPx)
    {
        if (!IsVisible) return;

        double scale = VisualTreeHelper.GetDpi(this).DpiScaleX;
        if (scale <= 0) scale = 1.0;

        MonitorInfo monitor = MonitorInfo.FromPoint(pointerPx);
        Rect work = monitor.WorkAreaPx;
        Rect workDip = new Rect(work.X / scale, work.Y / scale, work.Width / scale, work.Height / scale);

        Size size = new Size(
            ActualWidth > 0 ? ActualWidth : DockGeometry.PreviewCardWidth + DockGeometry.ShadowMargin * 2,
            ActualHeight > 0 ? ActualHeight : 240);

        Point desired = new Point(pointerPx.X / scale + 18, pointerPx.Y / scale + 18);
        Point pos = DockGeometry.ClampCardPosition(size, desired, workDip);
        Left = pos.X;
        Top = pos.Y;
    }

    // ---------------- 渲染 ----------------

    public void Render()
    {
        if (!IsLoaded) return;
        AppState state = _controller.State;

        CommittedEntry? entry = state.Today.Committed.FirstOrDefault(e => e.ActivityId == state.Today.CurrentActivityId);
        TitleText.Text = entry?.Title ?? "还没有当前活动";
        RenderClock();
        RenderTodo();
        RenderActions();
    }

    private void RenderClock()
    {
        if (!IsLoaded) return;
        AppState state = _controller.State;
        int total = Math.Max(1, state.Timer.Minutes) * 60;
        int left = _controller.RemainingSeconds;

        Ring.Ratio = Math.Clamp((double)left / total, 0d, 1d);
        Ring.ClockText = FormatClock(left);
        Ring.KindText = KindLabel(state.Timer.Kind);
        Ring.Active = state.Timer.Status is "running" or "paused";

        ClockText.Text = FormatClock(left);
        StatusText.Text = state.Timer.Status switch
        {
            "running" => "进行中 · " + KindLabel(state.Timer.Kind),
            "paused" => "已暂停 · " + KindLabel(state.Timer.Kind),
            _ => "空闲"
        };
    }

    private void RenderTodo()
    {
        AppState state = _controller.State;
        TodoPanel.Children.Clear();

        _rendering = true;
        try
        {
            if (state.Today.Committed.Count == 0)
            {
                TodoPanel.Children.Add(new TextBlock
                {
                    Text = "今日待办是空的 —— 到「清单」挑几项承诺给今天。",
                    Style = (Style)Application.Current.Resources["MutedText"]
                });
                return;
            }

            foreach (CommittedEntry entry in state.Today.Committed)
            {
                bool isCurrent = entry.ActivityId == state.Today.CurrentActivityId;

                var row = new Grid { Margin = new Thickness(0, 2, 0, 2) };
                row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
                row.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
                row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

                var check = new CheckBox
                {
                    IsChecked = entry.Completed,
                    VerticalAlignment = VerticalAlignment.Center,
                    MinHeight = 22,
                    Margin = new Thickness(0, 0, 6, 0)
                };
                System.Windows.Automation.AutomationProperties.SetAutomationId(check, "PreviewChk_" + entry.ActivityId);
                System.Windows.Automation.AutomationProperties.SetName(check, "完成 " + entry.Title);
                check.Checked += (_, _) => OnToggleDone(entry, true);
                check.Unchecked += (_, _) => OnToggleDone(entry, false);
                row.Children.Add(check);

                var main = new StackPanel { Orientation = Orientation.Vertical };
                var titleRow = new StackPanel { Orientation = Orientation.Horizontal };
                titleRow.Children.Add(new TextBlock
                {
                    Text = entry.Title,
                    FontSize = 12.5,
                    TextTrimming = TextTrimming.CharacterEllipsis,
                    MaxWidth = 170,
                    TextDecorations = entry.Completed ? TextDecorations.Strikethrough : null,
                    FontWeight = isCurrent ? FontWeights.SemiBold : FontWeights.Normal
                });
                if (isCurrent)
                {
                    titleRow.Children.Add(new TextBlock
                    {
                        Text = "●",
                        FontSize = 10,
                        Foreground = (Brush)Application.Current.Resources["TomatoBrush"],
                        Margin = new Thickness(4, 0, 0, 0),
                        VerticalAlignment = VerticalAlignment.Center
                    });
                }
                main.Children.Add(titleRow);
                main.Children.Add(new SlotView { Slots = entry.Slots, Margin = new Thickness(0, 2, 0, 0) });
                Grid.SetColumn(main, 1);
                row.Children.Add(main);

                var draw = SmallButton("画 X", "PreviewSlot_" + entry.ActivityId, () =>
                    _controller.MutateVoid((svc, st) => svc.TodaySlot(st, new SlotInput
                    {
                        ActivityId = JsonString(entry.ActivityId)
                    })));
                draw.IsEnabled = !entry.Completed;
                draw.ToolTip = "给下一个空预估格画 X（消耗一个番茄钟）";
                Grid.SetColumn(draw, 2);
                row.Children.Add(draw);

                TodoPanel.Children.Add(row);

                if (entry.NeedsSplit || entry.PendingReestimate is not null)
                {
                    TodoPanel.Children.Add(new TextBlock
                    {
                        Text = "「" + entry.Title + "」需要重新预估（请在今日视图处理）",
                        Style = (Style)Application.Current.Resources["MutedText"],
                        Margin = new Thickness(22, 0, 0, 2)
                    });
                }
            }
        }
        finally
        {
            _rendering = false;
        }
    }

    private void RenderActions()
    {
        AppState state = _controller.State;
        Actions.Children.Clear();

        if (state.Timer.Status is not ("running" or "paused"))
        {
            Actions.Children.Add(SmallButton("开始", "PreviewStart", OnStart));
        }
        else if (state.Timer.Status == "running")
        {
            Actions.Children.Add(SmallButton("暂停", "PreviewPause", () =>
                _controller.MutateVoid((svc, st) => svc.TimerPause(st))));
            Actions.Children.Add(SmallButton("放弃", "PreviewStop", () =>
            {
                _controller.MutateVoid((svc, st) => svc.TimerStop(st));
                SoundService.Thunk();
            }));
        }
        else
        {
            Actions.Children.Add(SmallButton("继续", "PreviewResume", () =>
                _controller.MutateVoid((svc, st) => svc.TimerResume(st))));
        }
    }

    // ---------------- 交互（全部走领域服务） ----------------

    private void OnToggleDone(CommittedEntry entry, bool done)
    {
        if (_rendering) return;
        if (done)
        {
            _controller.MutateVoid((svc, st) => svc.TodayFinish(st, new ActivityIdInput
            {
                ActivityId = JsonString(entry.ActivityId)
            }));
        }
        else
        {
            _controller.MutateVoid((svc, st) => svc.TodayUndoFinish(st, new ActivityIdInput
            {
                ActivityId = JsonString(entry.ActivityId)
            }));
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

    // ---------------- 小工具 ----------------

    private static Button SmallButton(string label, string automationId, Action onClick)
    {
        var button = new Button
        {
            Content = label,
            FontSize = 12,
            Padding = new Thickness(10, 3, 10, 3),
            MinHeight = 26,
            Margin = new Thickness(0, 0, 6, 0)
        };
        System.Windows.Automation.AutomationProperties.SetAutomationId(button, automationId);
        button.Click += (_, _) => onClick();
        return button;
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

    private static JsonElement JsonString(string value) =>
        JsonDocument.Parse("\"" + value.Replace("\"", "\\") + "\"").RootElement.Clone();
}
