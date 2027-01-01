using System.Windows;
using System.Windows.Controls;
using System.Windows.Media.Animation;
using PomodoroPromise.App.Core;
using PomodoroPromise.App.Sticky;
using PomodoroPromise.App.Views;

namespace PomodoroPromise.App.Shell;

/// <summary>主面板：左侧导航 + 内容区 + 顶栏 + 状态栏。</summary>
public partial class MainWindow : Window
{
    private readonly AppController _controller;
    private readonly Dictionary<string, UserControl> _views;

    public MainWindow(AppController controller, SyncCoordinator? sync = null)
    {
        _controller = controller;
        InitializeComponent();

        _views = new Dictionary<string, UserControl>
        {
            ["today"] = new TodayView(controller),
            ["list"] = new PomodoroPromise.App.Views.ListView(controller),
            ["review"] = new ReviewView(controller),
            ["settings"] = new SettingsView(controller, sync)
        };

        _controller.StateChanged += (_, _) => Render();
        Show("today");
        // 损坏提示必须在窗口显示前就位（Render() 在 IsLoaded 之前会直接返回）。
        ApplyCorruptNotice();
        Render();
    }

    /// <summary>切换到指定页面。</summary>
    public void Show(string key)
    {
        if (!_views.TryGetValue(key, out UserControl? view)) return;
        ContentHost.Content = view;
        // 页面切换淡入 120ms（SPEC §15.5）
        view.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(0.0, 1.0, TimeSpan.FromMilliseconds(120))
        {
            EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut },
            FillBehavior = FillBehavior.HoldEnd
        });
        foreach ((string k, UserControl v) in _views)
        {
            var button = FindNavButton(k);
            if (button is null) continue;
            button.Background = k == key
                ? (System.Windows.Media.Brush)Application.Current.Resources["TomatoSoftBrush"]
                : (System.Windows.Media.Brush)Application.Current.Resources["CardBrush"];
            button.Foreground = k == key
                ? (System.Windows.Media.Brush)Application.Current.Resources["TomatoBrush"]
                : (System.Windows.Media.Brush)Application.Current.Resources["InkBrush"];
        }
    }

    private Button? FindNavButton(string key)
    {
        return key switch
        {
            "today" => NavToday,
            "list" => NavList,
            "review" => NavReview,
            "settings" => NavSettings,
            _ => null
        };
    }

    public void Render()
    {
        ApplyCorruptNotice();
        if (!IsLoaded) return;
        var state = _controller.State;
        HeaderInfo.Text = $"{state.Today.Date}　·　今日番茄 {state.Today.PomodorosCompleted}　·　作废 {state.Timer.VoidedCount}";
        StatusText.Text = _controller.StatusMessage;
    }

    /// <summary>
    /// 状态文件损坏提示（SPEC §13.3 损坏恢复 → 界面明确提示）。
    /// 只有检测到损坏备份时才显示，提示驻留整个会话，不被后续写操作清掉。
    /// </summary>
    private void ApplyCorruptNotice()
    {
        string notice = _controller.CorruptNotice;
        CorruptNoticeText.Text = notice;
        CorruptNoticeBar.Visibility = string.IsNullOrEmpty(notice) ? Visibility.Collapsed : Visibility.Visible;
    }

    private void OnNavToday(object sender, RoutedEventArgs e) => Show("today");
    private void OnNavList(object sender, RoutedEventArgs e) => Show("list");
    private void OnNavReview(object sender, RoutedEventArgs e) => Show("review");
    private void OnNavSettings(object sender, RoutedEventArgs e) => Show("settings");

    private void OnToggleSticky(object sender, RoutedEventArgs e)
    {
        StickyWindow? sticky = ((App)Application.Current).Sticky;
        if (sticky is null) return;
        bool visible = sticky.IsVisible;
        if (visible)
        {
            sticky.Hide();
            StickyToggleButton.Content = "显示便签";
        }
        else
        {
            sticky.Show();
            StickyToggleButton.Content = "隐藏便签";
        }
    }
}
