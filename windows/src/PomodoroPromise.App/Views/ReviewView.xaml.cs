using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using PomodoroPromise.App.Core;
using PomodoroPromise.Domain;

namespace PomodoroPromise.App.Views;

/// <summary>
/// 回顾视图：记录表四列 + 统计 + 鼓-缓冲区-绳子 + 每日回顾四阶段 + 今日笔记（Markdown，AvalonEdit）。
/// 交互语义 1:1 对齐 public/js/views/review.js。
/// </summary>
public partial class ReviewView : UserControl
{
    private static readonly (string Key, string Label, string Desc)[] Stages =
    {
        ("tracked", "① 跟踪", "今天实际发生了什么：完成几个番茄钟、中断几次。"),
        ("recorded", "② 记录", "把原始数据抄进记录表格。"),
        ("processed", "③ 处理", "把抽象数据变成结论：平均几个番茄钟、平均滞留几天。"),
        ("visualized", "④ 可视化", "组织信息，找出改进点，形成自己的流程。")
    };

    private readonly AppController _controller;
    private bool _notesDirty;

    public ReviewView(AppController controller)
    {
        _controller = controller;
        InitializeComponent();
        _controller.StateChanged += (_, _) => Render();
        Loaded += (_, _) => Render();
        NotesEditor.TextChanged += (_, _) => _notesDirty = true;
        NotesEditor.LostKeyboardFocus += (_, _) => SaveNotes(silent: true);
        Render();
    }

    private static Brush Muted => (Brush)Application.Current.Resources["MutedBrush"];
    private static Brush Ok => (Brush)Application.Current.Resources["OkBrush"];
    private static Brush Warn => (Brush)Application.Current.Resources["WarnBrush"];

    public void Render()
    {
        if (!IsLoaded) return;
        AppState state = _controller.State;
        StatsResult stats = _controller.CurrentStats;

        RenderRecords(state);
        RenderStats(stats);
        RenderRope(stats);
        RenderStages(state);
        SyncNotes(state);
    }

    private void RenderRecords(AppState state)
    {
        RecordsPanel.Children.Clear();

        var rows = state.Records
            .OrderByDescending(r => r.Date, StringComparer.Ordinal)
            .Select(r => new object[] { r.Date, r.Pomodoros, r.EstimateError, r.Reestimates, r.Reviewed, false })
            .ToList();
        rows.Insert(0, new object[]
        {
            state.Today.Date, state.Today.PomodorosCompleted,
            Rules.ComputeEstimateError(state.Today.Committed),
            Rules.CountReestimates(state.Today.Committed),
            state.Records.Any(r => r.Date == state.Today.Date && r.Reviewed),
            true
        });

        RecordsPanel.Children.Add(RecordRow("日期", "番茄钟数", "预估误差", "重估次数", true));
        foreach (object[] row in rows)
        {
            RecordsPanel.Children.Add(RecordRow(
                (string)row[0], row[1].ToString() ?? "", FormatError((int)row[2]), row[3].ToString() ?? "", false));
        }
    }

    private static string FormatError(int error)
    {
        return (error > 0 ? "+" : "") + error;
    }

    private static Grid RecordRow(string c0, string c1, string c2, string c3, bool header)
    {
        var grid = new Grid();
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(140) });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(100) });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(100) });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(100) });
        for (int i = 0; i < 4; i++)
        {
            string text = i switch { 0 => c0, 1 => c1, 2 => c2, _ => c3 };
            var tb = new TextBlock
            {
                Text = text,
                FontWeight = header ? FontWeights.Bold : FontWeights.Normal,
                VerticalAlignment = VerticalAlignment.Center
            };
            Grid.SetColumn(tb, i);
            grid.Children.Add(tb);
        }
        return grid;
    }

    private void RenderStats(StatsResult stats)
    {
        StatsPanel.Children.Clear();
        StatsPanel.Children.Add(StatRow("日均番茄数", stats.AvgDailyPomodoros.ToString("0.0"), "最近 6 个已完成自然日的标准长度番茄钟日均（不含当日）"));
        StatsPanel.Children.Add(StatRow("平均每活动番茄数", stats.AvgPomodorosPerActivity.ToString("0.0"), "累计完成番茄钟数 ÷ 已完成活动数"));
        StatsPanel.Children.Add(StatRow("平均滞留天数", stats.AvgLeadTimeDays.ToString("0.0"), "从写下到完成的天数"));
    }

    private void RenderRope(StatsResult stats)
    {
        RopePanel.Children.Clear();
        RopeStats rope = stats.DrumBufferRope;
        RopePanel.Children.Add(StatRow("鼓（近 6 个已完成自然日日均）", rope.Drum.ToString("0.0"), "每天完成的番茄钟数"));
        RopePanel.Children.Add(StatRow("缓冲区（清单预估）", rope.Buffer.ToString(), "未完成活动的预估总和"));
        RopePanel.Children.Add(StatRow("目标缓冲区", Math.Round(rope.Target).ToString(), "鼓 × " + rope.BufferDays + " 天"));

        string msg = rope.Status switch
        {
            "surplus" => "缓冲区过剩：清单里选项太多，容易挑花眼。该做取舍了。",
            "scarce" => "缓冲区萧条：清单太空，拽不出新活动了。可以再补充一些。",
            _ => "缓冲区与目标相当，节奏健康。"
        };
        RopePanel.Children.Add(new TextBlock { Text = msg, Foreground = rope.Status == "balanced" ? Ok : Warn, Margin = new Thickness(0, 10, 0, 0) });
        RopePanel.Children.Add(new TextBlock
        {
            Text = "今日已完成 " + rope.TodayPomodoros + " 个番茄钟（当日数仅供参考，判定只用日均鼓）。",
            Style = (Style)Application.Current.Resources["MutedText"]
        });
    }

    private void RenderStages(AppState state)
    {
        StagePanel.Children.Clear();
        RecordRow? record = Rules.RecordFor(state, state.Today.Date);
        ReviewStages stages = record?.Stages ?? new ReviewStages();

        foreach ((string key, string label, string desc) in Stages)
        {
            bool done = key switch
            {
                "tracked" => stages.Tracked,
                "recorded" => stages.Recorded,
                "processed" => stages.Processed,
                _ => stages.Visualized
            };

            var row = new StackPanel { Margin = new Thickness(0, 4, 0, 4) };
            var btn = new Button
            {
                Content = label + (done ? " ✓" : ""),
                Style = (Style)Application.Current.Resources[done ? "OkButton" : "PrimaryButton"],
                HorizontalAlignment = HorizontalAlignment.Left
            };
            System.Windows.Automation.AutomationProperties.SetAutomationId(btn, "BtnReview" + char.ToUpperInvariant(key[0]) + key[1..]);
            string stageKey = key;
            btn.Click += (_, _) => _controller.MutateVoid((svc, st) => svc.Review(st, new ReviewInput
            {
                Date = JsonString(state.Today.Date),
                Stage = JsonString(stageKey)
            }));
            row.Children.Add(btn);
            row.Children.Add(new TextBlock { Text = desc, Style = (Style)Application.Current.Resources["MutedText"] });
            StagePanel.Children.Add(row);
        }

        bool reviewed = record?.Reviewed ?? false;
        ReviewedText.Text = reviewed ? "今日回顾已完成（reviewed = true）" : "走完第 ④ 步即标记 reviewed";
        ReviewedText.Foreground = reviewed ? Ok : Muted;
    }

    private void SyncNotes(AppState state)
    {
        string notes = state.Today.Notes ?? "";
        if (!_notesDirty && !string.Equals(NotesEditor.Text, notes, StringComparison.Ordinal))
        {
            NotesEditor.Text = notes;
        }
        else if (_notesDirty && string.Equals(NotesEditor.Text, notes, StringComparison.Ordinal))
        {
            _notesDirty = false;
        }
    }

    private void OnSaveNotes(object sender, RoutedEventArgs e) => SaveNotes(silent: false);

    private void SaveNotes(bool silent)
    {
        if (!_notesDirty) return;
        string text = NotesEditor.Text;
        _notesDirty = false;
        _controller.MutateVoid((svc, st) => st.Today.Notes = text);
        if (!silent) _controller.SetStatus("笔记已保存");
    }

    private static Grid StatRow(string label, string value, string hint)
    {
        var grid = new Grid { Margin = new Thickness(0, 4, 0, 4) };
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(180) });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(90) });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(260) });

        var l = new TextBlock { Text = label, VerticalAlignment = VerticalAlignment.Center };
        var v = new TextBlock { Text = value, FontSize = 17, FontWeight = FontWeights.SemiBold, VerticalAlignment = VerticalAlignment.Center };
        var h = new TextBlock { Text = hint, Style = (Style)Application.Current.Resources["MutedText"], VerticalAlignment = VerticalAlignment.Center };
        Grid.SetColumn(v, 1);
        Grid.SetColumn(h, 2);
        grid.Children.Add(l);
        grid.Children.Add(v);
        grid.Children.Add(h);
        return grid;
    }

    private static System.Text.Json.JsonElement JsonString(string value)
    {
        return System.Text.Json.JsonDocument.Parse("\"" + value.Replace("\"", "\\") + "\"").RootElement.Clone();
    }
}
