using System.Text.Json;
using System.Text.Json.Nodes;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using PomodoroPromise.App.Core;
using PomodoroPromise.Domain;

namespace PomodoroPromise.App.Views;

/// <summary>
/// 清单视图：活动清单（新增/编辑/删除）+ 勾选提交今日承诺。
/// 交互语义 1:1 对齐 public/js/views/list.js。
/// </summary>
public partial class ListView : UserControl
{
    private readonly AppController _controller;
    private readonly HashSet<string> _selected = new();
    private string? _editingId;

    public ListView(AppController controller)
    {
        _controller = controller;
        InitializeComponent();
        _controller.StateChanged += (_, _) => Render();
        Loaded += (_, _) => Render();
        Render();
    }

    private static Brush Muted => (Brush)Application.Current.Resources["MutedBrush"];
    private static Brush Tomato => (Brush)Application.Current.Resources["TomatoBrush"];
    private static Brush Warn => (Brush)Application.Current.Resources["WarnBrush"];

    public void Render()
    {
        if (!IsLoaded) return;
        AppState state = _controller.State;

        // 清理已不存在的选择
        var ids = state.ActivityList.Where(a => !a.Done).Select(a => a.Id).ToHashSet();
        _selected.RemoveWhere(id => !ids.Contains(id));

        TablePanel.Children.Clear();
        var items = state.ActivityList.Where(a => !a.Done).ToList();

        if (items.Count == 0)
        {
            TablePanel.Children.Add(new TextBlock { Text = "活动清单是空的。", Foreground = Muted, Margin = new Thickness(0, 4, 0, 3) });
            TablePanel.Children.Add(new TextBlock
            {
                Text = "先在上面加一条。清单是「可能要做」的表，没有承诺感。",
                Style = (Style)Application.Current.Resources["MutedText"]
            });
        }
        else
        {
            TablePanel.Children.Add(HeaderRow());
            foreach (ActivityItem activity in items)
            {
                TablePanel.Children.Add(ActivityRow(activity));
            }
        }

        RenderCommitPanel(items);
    }

    private Grid HeaderRow()
    {
        var grid = NewGrid();
        grid.Children.Add(Cell("选", 40, bold: true));
        grid.Children.Add(Cell("活动", 260, bold: true));
        grid.Children.Add(Cell("预估", 60, bold: true));
        grid.Children.Add(Cell("最后期限", 160, bold: true));
        grid.Children.Add(Cell("", 170, bold: true));
        return grid;
    }

    private Grid ActivityRow(ActivityItem activity)
    {
        var grid = NewGrid();
        grid.Margin = new Thickness(0, 3, 0, 3);

        var check = new CheckBox { IsChecked = _selected.Contains(activity.Id), VerticalAlignment = VerticalAlignment.Center };
        System.Windows.Automation.AutomationProperties.SetAutomationId(check, "ChkSelect_" + activity.Id);
        check.Checked += (_, _) => _selected.Add(activity.Id);
        check.Unchecked += (_, _) => _selected.Remove(activity.Id);
        grid.Children.Add(check);

        var nameBox = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
        if (activity.Unplanned)
        {
            nameBox.Children.Add(new TextBlock { Text = "U", FontWeight = FontWeights.Bold, Foreground = Tomato, Margin = new Thickness(0, 0, 4, 0) });
        }
        nameBox.Children.Add(new TextBlock { Text = activity.Title });
        if (activity.Estimate > 7)
        {
            nameBox.Children.Add(new TextBlock { Text = "建议拆分", Foreground = Warn, Margin = new Thickness(8, 0, 0, 0) });
        }
        grid.Children.Add(nameBox);

        grid.Children.Add(new TextBlock { Text = activity.Estimate.ToString(), VerticalAlignment = VerticalAlignment.Center });
        grid.Children.Add(new TextBlock { Text = activity.Deadline ?? "", VerticalAlignment = VerticalAlignment.Center });

        var actions = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
        var edit = SmallButton("编辑", "BtnEdit_" + activity.Id, () => StartEdit(activity));
        var del = SmallButton("删除", "BtnDelete_" + activity.Id, () => ConfirmDelete(activity));
        actions.Children.Add(edit);
        actions.Children.Add(del);
        grid.Children.Add(actions);

        return grid;
    }

    private void RenderCommitPanel(List<ActivityItem> items)
    {
        CommitPanel.Children.Clear();
        int chosen = _selected.Count(id => items.Any(a => a.Id == id));
        var btn = new Button
        {
            Content = chosen > 0 ? $"提交 {chosen} 项为今日承诺" : "勾选后提交为今日承诺",
            Style = (Style)Application.Current.Resources["PrimaryButton"]
        };
        System.Windows.Automation.AutomationProperties.SetAutomationId(btn, "BtnCommitToday");
        btn.Click += (_, _) => OnCommit();
        CommitPanel.Children.Add(btn);
    }

    private void OnCommit()
    {
        if (_selected.Count == 0)
        {
            _controller.SetStatus("请先勾选至少一个活动");
            return;
        }
        var ids = _selected.ToList();
        var payload = JsonDocument.Parse(JsonSerializer.Serialize(ids)).RootElement.Clone();
        _controller.MutateVoid((svc, st) => svc.TodayCommit(st, new CommitInput { ActivityIds = payload }));
        _selected.Clear();
        Render();
    }

    private void OnSubmit(object sender, RoutedEventArgs e)
    {
        string title = TitleInput.Text.Trim();
        if (title.Length == 0)
        {
            _controller.SetStatus("活动标题不能为空");
            return;
        }

        var body = new JsonObject
        {
            ["title"] = title,
            ["estimate"] = int.TryParse(EstimateInput.Text, out int est) ? est : 0,
            ["deadline"] = DeadlineInput.Text.Trim().Length == 0 ? null : DeadlineInput.Text.Trim(),
            ["unplanned"] = UnplannedCheck.IsChecked == true
        };
        var payload = JsonDocument.Parse(body.ToJsonString()).RootElement.Clone();

        if (_editingId is null)
        {
            _controller.MutateVoid((svc, st) => svc.ActivitiesCreate(st, JsonSerializer.Deserialize<ActivityInput>(payload.GetRawText(), StateJson.Options)));
        }
        else
        {
            string id = _editingId;
            _controller.MutateVoid((svc, st) => svc.ActivitiesUpdate(st, id, JsonSerializer.Deserialize<ActivityInput>(payload.GetRawText(), StateJson.Options)));
        }

        ClearForm();
    }

    private void StartEdit(ActivityItem activity)
    {
        _editingId = activity.Id;
        TitleInput.Text = activity.Title;
        EstimateInput.Text = activity.Estimate.ToString();
        DeadlineInput.Text = activity.Deadline ?? "";
        UnplannedCheck.IsChecked = activity.Unplanned;
        SubmitButton.Content = "保存修改";
        CancelButton.Visibility = Visibility.Visible;
        TitleInput.Focus();
    }

    private void OnCancelEdit(object sender, RoutedEventArgs e) => ClearForm();

    private void ClearForm()
    {
        _editingId = null;
        TitleInput.Text = "";
        EstimateInput.Text = "";
        DeadlineInput.Text = "";
        UnplannedCheck.IsChecked = false;
        SubmitButton.Content = "添加到活动清单";
        CancelButton.Visibility = Visibility.Collapsed;
    }

    private readonly Dictionary<string, bool> _pendingDelete = new();

    private void ConfirmDelete(ActivityItem activity)
    {
        if (!_pendingDelete.TryGetValue(activity.Id, out bool armed) || !armed)
        {
            _pendingDelete[activity.Id] = true;
            _controller.SetStatus("再点一次「删除」确认删除「" + activity.Title + "」");
            Render();
            return;
        }
        _pendingDelete.Remove(activity.Id);
        _controller.MutateVoid((svc, st) => svc.ActivitiesRemove(st, activity.Id));
        Render();
    }

    // ---------------- 小工具 ----------------

    private static Grid NewGrid()
    {
        var grid = new Grid();
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(40) });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(260) });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(60) });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(160) });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(170) });
        return grid;
    }

    private static TextBlock Cell(string text, double width, bool bold = false)
    {
        var tb = new TextBlock
        {
            Text = text,
            FontWeight = bold ? FontWeights.Bold : FontWeights.Normal,
            VerticalAlignment = VerticalAlignment.Center
        };
        Grid.SetColumn(tb, GetColumn(width));
        return tb;
    }

    private static int GetColumn(double width) => width switch
    {
        40 => 0,
        260 => 1,
        60 => 2,
        160 => 3,
        _ => 4
    };

    private static Button SmallButton(string label, string automationId, Action onClick)
    {
        var button = new Button { Content = label, Padding = new Thickness(8, 3, 8, 3), Margin = new Thickness(0, 0, 6, 0) };
        System.Windows.Automation.AutomationProperties.SetAutomationId(button, automationId);
        button.Click += (_, _) => onClick();
        return button;
    }
}
