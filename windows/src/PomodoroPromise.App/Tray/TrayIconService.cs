using System.Windows;
using System.Windows.Controls;
using Hardcodet.Wpf.TaskbarNotification;
using PomodoroPromise.App.Core;
using PomodoroPromise.App.Shell;
using PomodoroPromise.App.Sticky;

namespace PomodoroPromise.App.Tray;

/// <summary>
/// 托盘常驻（SPEC §13.5）：不占任务栏，右键菜单 = 显示主面板 / 显示-隐藏便签 / 退出。
/// </summary>
public sealed class TrayIconService : IDisposable
{
    private readonly TaskbarIcon _icon;

    public TrayIconService(AppController controller, MainWindow main, StickyWindow sticky)
    {
        var menu = new ContextMenu();
        menu.Items.Add(Item("显示主面板", () =>
        {
            main.Show();
            main.Activate();
        }));
        menu.Items.Add(Item("显示-隐藏便签", () =>
        {
            if (sticky.IsVisible) sticky.Hide();
            else sticky.Show();
        }));
        menu.Items.Add(new Separator());
        menu.Items.Add(Item("退出", () => Application.Current.Shutdown()));

        _icon = new TaskbarIcon
        {
            IconSource = IconFactory.Load(32),
            ToolTipText = "番茄承诺 · Pomodoro Promise",
            ContextMenu = menu
        };

        _icon.MouseLeftButtonUp += (_, _) =>
        {
            if (main.IsVisible) main.Hide();
            else
            {
                main.Show();
                main.Activate();
            }
        };

        _icon.DoubleClickCommand = new System.Windows.Input.RoutedCommand();
    }

    private static MenuItem Item(string header, Action onClick)
    {
        var item = new MenuItem { Header = header };
        item.Click += (_, _) => onClick();
        return item;
    }

    public void Dispose()
    {
        _icon.Dispose();
    }
}
