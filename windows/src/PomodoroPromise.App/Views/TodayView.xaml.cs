using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using PomodoroPromise.App.Controls;
using PomodoroPromise.App.Core;
using PomodoroPromise.Domain;

namespace PomodoroPromise.App.Views;

/// <summary>
/// 今日视图：番茄钟 + 当前活动 + 今日待办 + 计划外紧急。
/// 交互语义 1:1 对齐 public/js/views/today.js。
/// </summary>
public partial class TodayView : UserControl
{
    private readonly AppController _controller;

    public TodayView(AppController controller)
    {
        _controller = controller;
        InitializeComponent();
        _controller.StateChanged += (_, _) => Render();
        Loaded += (_, _) => Render();
        _controller.Ticked += (_, _) => RenderClock();
        Render();
    }

    private AppState State => _controller.State;

    private static Brush Tomato => (Brush)Application.Current.Resources["TomatoBrush"];
    private static Brush Muted => (Brush)Application.Current.Resources["MutedBrush"];
    private static Brush Ok => (Brush)Application.Current.Resources["OkBrush"];
    private static Brush Danger => (Brush)Application.Current.Resources["DangerBrush"];

    public void Render()
    {
        if (!IsLoaded) return;
        AppState state = State;

        TitleBlock.Text = "今日 · " + state.Today.Date;
        RenderClock();
        RenderChips();
        RenderTimerActions();
        RenderCurrent();
        RenderTodo();
        RenderUrgent();
    }

    private void RenderClock()
    {
        AppState state = State;
        TimerState timer = state.Timer;
        int total = Math.Max(1, timer.Minutes) * 60;
        int left = _controller.RemainingSeconds;
        Ring.Ratio = Math.Clamp((double)left / total, 0d, 1d);
        Ring.ClockText = FormatClock(left);
        Ring.KindText = KindLabel(timer.Kind);
        Ring.Active = timer.Status is "running" or "paused";

        StatusText.Text = timer.Status switch
        {
            "running" => "进行中 · " + KindLabel(timer.Kind),
            "paused" => "已暂停 · " + KindLabel(timer.Kind),
            _ => "空闲"
        };
    }

    private void RenderChips()
    {
        AppState state = State;
        ChipsPanel.Children.Clear();
        ChipsPanel.Children.Add(Chip("今日番茄 " + state.Today.PomodorosCompleted));
        ChipsPanel.Children.Add(Chip("作废 " + state.Timer.VoidedCount));
        ChipsPanel.Children.Add(Chip("未完成预估 " + TotalReserved(state)));
    }

    private void RenderTimerActions()
    {
        AppState state = State;
        TimerActions.Children.Clear();

        if (state.Timer.Status is not ("running" or "paused"))
        {
            TimerActions.Children.Add(Button("开始番茄钟", "PrimaryButton", "BtnStartTimer", OnStartTimer));
            TimerActions.Children.Add(Button("事务钟 40 分钟", null, "BtnStartTransaction", OnStartTransaction));
        }
        else if (state.Timer.Status == "running")
        {
            TimerActions.Children.Add(Button("暂停", null, "BtnPauseTimer", () =>
                _controller.MutateVoid((svc, st) => svc.TimerPause(st))));
            TimerActions.Children.Add(Button("放弃（作废）", "DangerButton", "BtnStopTimer", OnStopTimer));
        }
        else
        {
            TimerActions.Children.Add(Button("继续", "PrimaryButton", "BtnResumeTimer", () =>
                _controller.MutateVoid((svc, st) => svc.TimerResume(st))));
        }
    }

    private void RenderCurrent()
    {
        AppState state = State;
        CurrentPanel.Children.Clear();

        CommittedEntry? entry = state.Today.Committed.FirstOrDefault(e => e.ActivityId == state.Today.CurrentActivityId);
        if (entry is null)
        {
            CurrentPanel.Children.Add(new TextBlock
            {
                Text = "还没有当前活动。",
                Foreground = Muted,
                Margin = new Thickness(0, 2, 0, 4)
            });
            CurrentPanel.Children.Add(new TextBlock
            {
                Text = "到「清单」勾选活动，提交为今日承诺，再点一条设为当前活动。",
                Style = (Style)Application.Current.Resources["MutedText"]
            });
            return;
        }

        var titleRow = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, 0, 0, 6) };
        titleRow.Children.Add(new TextBlock
        {
            Text = entry.Title,
            FontSize = 16,
            FontWeight = FontWeights.SemiBold,
            TextWrapping = TextWrapping.Wrap
        });
        titleRow.Children.Add(MarksRow(entry));
        CurrentPanel.Children.Add(titleRow);

        CurrentPanel.Children.Add(new SlotView { Slots = entry.Slots, Margin = new Thickness(0, 0, 0, 8) });

        // R6 重估提示（内联输入，不用模态弹窗）
        if (entry.NeedsSplit)
        {
            CurrentPanel.Children.Add(Notice(
                "建议拆分活动：三次预估仍不够，说明这项活动太复杂。停下来分析原因，拆成更小的活动。",
                Brushes.White));
        }
        else if (entry.PendingReestimate is not null)
        {
            bool isCircle = entry.PendingReestimate.Next == "circle";
            var box = new StackPanel { Margin = new Thickness(0, 6, 0, 6) };
            box.Children.Add(new TextBlock
            {
                Text = isCircle ? "方格用完了 —— 二次预估：" : "圆圈用完了 —— 三次预估：",
                FontWeight = FontWeights.SemiBold
            });
            box.Children.Add(new TextBlock { Text = "这项活动还需要几个番茄钟？" });

            var row = new WrapPanel { Margin = new Thickness(0, 6, 0, 0) };
            var input = new TextBox { Text = "1", Width = 60, VerticalAlignment = VerticalAlignment.Center };
            System.Windows.Automation.AutomationProperties.SetAutomationId(input, "InputReestimateCount");
            row.Children.Add(input);
            row.Children.Add(Button("追加", "PrimaryButton", "BtnApplyReestimate", () =>
            {
                int n = int.TryParse(input.Text, out int v) ? v : 0;
                if (n < 1)
                {
                    _controller.SetStatus("请输入 >= 1 的整数");
                    return;
                }
                _controller.MutateVoid((svc, st) => svc.TodaySlot(st, new SlotInput
                {
                    ActivityId = JsonString(entry.ActivityId),
                    ReestimateCount = JsonNumber(n)
                }));
            }));
            box.Children.Add(row);
            CurrentPanel.Children.Add(box);
        }

        var actions = new WrapPanel { Margin = new Thickness(0, 8, 0, 0) };
        actions.Children.Add(Button("完成活动", "PrimaryButton", "BtnFinishActivity", () =>
            _controller.MutateVoid((svc, st) => svc.TodayFinish(st, new ActivityIdInput { ActivityId = JsonString(entry.ActivityId) }))));
        actions.Children.Add(Button("撤销完成", null, "BtnUndoFinish", () =>
            _controller.MutateVoid((svc, st) => svc.TodayUndoFinish(st, new ActivityIdInput { ActivityId = JsonString(entry.ActivityId) }))));
        CurrentPanel.Children.Add(actions);

        // R7/R8/R9 中断标记：内联输入 + 两个按钮
        var markBox = new StackPanel { Margin = new Thickness(0, 6, 0, 0) };
        var markRow = new WrapPanel();
        var markInput = new TextBox { Width = 220, VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(0, 0, 8, 6) };
        System.Windows.Automation.AutomationProperties.SetAutomationId(markInput, "InputMarkTitle");
        markRow.Children.Add(markInput);
        markRow.Children.Add(Button("内部中断（'）", null, "BtnMarkInternal", () => DoMark(entry, "internal")));
        markRow.Children.Add(Button("外部中断（-）", null, "BtnMarkExternal", () => DoMark(entry, "external")));
        markBox.Children.Add(markRow);
        CurrentPanel.Children.Add(markBox);
    }

    private void DoMark(CommittedEntry entry, string type)
    {
        var input = CurrentPanel.FindName("InputMarkTitle") as TextBox;
        string title = input?.Text.Trim() ?? "";
        if (title.Length == 0)
        {
            _controller.SetStatus("中断事项标题不能为空");
            return;
        }
        _controller.MutateVoid((svc, st) => svc.TodayMark(st, new MarkInput
        {
            Type = JsonString(type),
            Title = JsonString(title),
            Place = JsonString("today")
        }));
        if (input is not null) input.Text = "";
    }

    private void RenderTodo()
    {
        AppState state = State;
        TodoPanel.Children.Clear();

        // R2：一个番茄钟内不切换当前活动（SPEC §7 R2 / §16.1 R2-AC3）
        string timerStatus = state.Timer?.Status ?? "idle";
        bool timerBusy = timerStatus is "running" or "paused";
        TodoLockNotice.Visibility = timerBusy ? Visibility.Visible : Visibility.Collapsed;

        if (state.Today.Committed.Count == 0)
        {
            TodoPanel.Children.Add(new TextBlock { Text = "今日待办是空的。", Foreground = Muted, Margin = new Thickness(0, 2, 0, 4) });
            TodoPanel.Children.Add(new TextBlock
            {
                Text = "早晨从活动清单挑几项填进来 —— 挑中即代表拒绝了没选的，这就是专注力的来源。",
                Style = (Style)Application.Current.Resources["MutedText"]
            });
            return;
        }

        foreach (CommittedEntry entry in state.Today.Committed)
        {
            bool isCurrent = entry.ActivityId == state.Today.CurrentActivityId;
            var row = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, 4, 0, 8) };

            var pick = Button(isCurrent ? "●" : "○", isCurrent ? "PrimaryButton" : null, "BtnPick_" + entry.ActivityId, () =>
                _controller.MutateVoid((svc, st) => svc.TodayPick(st, new ActivityIdInput { ActivityId = JsonString(entry.ActivityId) })));
            pick.Width = 32;
            pick.Margin = new Thickness(0, 0, 10, 0);
            pick.Padding = new Thickness(0);
            pick.IsEnabled = !timerBusy;
            pick.ToolTip = timerBusy
                ? "番茄钟进行中，不能切换当前活动（等响铃后再切换）"
                : "设为当前活动（任一时刻只有一个）";
            row.Children.Add(pick);

            var main = new StackPanel();
            var titleRow = new StackPanel { Orientation = Orientation.Horizontal };
            titleRow.Children.Add(new TextBlock
            {
                Text = entry.Title,
                TextDecorations = entry.Completed ? TextDecorations.Strikethrough : null,
                FontWeight = isCurrent ? FontWeights.SemiBold : FontWeights.Normal
            });
            titleRow.Children.Add(MarksRow(entry));
            if (entry.Completed)
            {
                titleRow.Children.Add(new TextBlock
                {
                    Text = "已完成",
                    Foreground = Ok,
                    Margin = new Thickness(8, 0, 0, 0)
                });
            }
            main.Children.Add(titleRow);
            main.Children.Add(new SlotView { Slots = entry.Slots, Margin = new Thickness(0, 2, 0, 0) });
            row.Children.Add(main);

            TodoPanel.Children.Add(row);
        }
    }

    private void RenderUrgent()
    {
        AppState state = State;
        UrgentPanel.Children.Clear();

        if (state.Today.UnplannedUrgent.Count == 0)
        {
            UrgentPanel.Children.Add(new TextBlock
            {
                Text = "计划外紧急区是空的。中断时把事情记在这里，就不用记在脑子里。",
                Style = (Style)Application.Current.Resources["MutedText"]
            });
            return;
        }

        foreach (UnplannedUrgent item in state.Today.UnplannedUrgent)
        {
            var row = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, 3, 0, 3) };
            row.Children.Add(new TextBlock
            {
                Text = item.From == "internal" ? "'" : "-",
                FontWeight = FontWeights.Bold,
                Foreground = item.From == "internal" ? Tomato : Danger,
                Width = 18
            });
            row.Children.Add(new TextBlock { Text = item.Title, TextDecorations = item.Done ? TextDecorations.Strikethrough : null });
            UrgentPanel.Children.Add(row);
        }
    }

    // ---------------- 交互 ----------------

    private void OnStartTimer()
    {
        AppState state = State;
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

    private void OnStartTransaction()
    {
        _controller.MutateVoid((svc, st) => svc.TimerStart(st, new TimerInput { Kind = "transaction", Minutes = 40 }));
    }

    private void OnStopTimer()
    {
        _controller.MutateVoid((svc, st) => svc.TimerStop(st));
        SoundService.Thunk();
    }

    // ---------------- 小工具 ----------------

    private static int TotalReserved(AppState state)
    {
        return state.Today.Committed.Sum(e => e.Slots.Count(s => s.Kind == SlotKind.Box));
    }

    private static string KindLabel(string kind) => kind switch
    {
        "shortBreak" => "短休息",
        "longBreak" => "长休息",
        "transaction" => "事务番茄钟",
        _ => "专注"
    };

    private static string FormatClock(int totalSeconds)
    {
        int s = Math.Max(0, totalSeconds);
        int m = Math.Min(99, s / 60);
        return m.ToString("00") + ":" + (s % 60).ToString("00");
    }

    private static StackPanel MarksRow(CommittedEntry entry)
    {
        var panel = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(6, 0, 0, 0) };
        foreach (Mark _ in entry.InternalMarks)
        {
            panel.Children.Add(new TextBlock { Text = "'", FontWeight = FontWeights.Bold, Foreground = Tomato });
        }
        foreach (Mark _ in entry.ExternalMarks)
        {
            panel.Children.Add(new TextBlock { Text = "-", FontWeight = FontWeights.Bold, Foreground = Danger });
        }
        return panel;
    }

    private static TextBlock Chip(string text)
    {
        return new TextBlock
        {
            Text = text,
            Margin = new Thickness(0, 0, 10, 0),
            Foreground = Muted
        };
    }

    private static Border Notice(string text, Brush background)
    {
        return new Border
        {
            Background = background,
            BorderBrush = (Brush)Application.Current.Resources["LineBrush"],
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(6),
            Padding = new Thickness(10, 6, 10, 6),
            Margin = new Thickness(0, 6, 0, 6),
            Child = new TextBlock { Text = text }
        };
    }

    private static Button Button(string label, string? styleKey, string automationId, Action onClick)
    {
        var button = new Button { Content = label };
        if (styleKey is not null && Application.Current.Resources[styleKey] is Style style)
        {
            button.Style = style;
        }
        System.Windows.Automation.AutomationProperties.SetAutomationId(button, automationId);
        button.Click += (_, _) => onClick();
        return button;
    }

    private static System.Text.Json.JsonElement JsonString(string value)
    {
        return System.Text.Json.JsonDocument.Parse("\"" + value.Replace("\"", "\\") + "\"").RootElement.Clone();
    }

    private static System.Text.Json.JsonElement JsonNumber(int value)
    {
        return System.Text.Json.JsonDocument.Parse(value.ToString()).RootElement.Clone();
    }
}
