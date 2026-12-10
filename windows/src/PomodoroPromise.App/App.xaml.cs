using System.Windows;
using System.Windows.Threading;
using PomodoroPromise.App.Core;
using PomodoroPromise.App.Shell;
using PomodoroPromise.App.Sticky;
using PomodoroPromise.App.Tray;
using PomodoroPromise.Domain;

namespace PomodoroPromise.App;

/// <summary>应用入口：单实例锁 → 加载状态 → 主面板 + 悬浮便签 + 托盘常驻。</summary>
public partial class App : Application
{
    private SingleInstanceGuard? _guard;
    private DispatcherTimer? _timer;

    public AppController? Controller { get; private set; }
    public MainWindow? Shell { get; private set; }
    public StickyWindow? Sticky { get; private set; }
    private TrayIconService? _tray;

    /// <summary>同步协调器（未配置服务端地址时是纯离线的旁路模块，不影响现有行为）。</summary>
    public SyncCoordinator? Sync { get; private set; }

    protected override void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e);

        _guard = new SingleInstanceGuard();
        if (!_guard.IsPrimary)
        {
            _guard.Dispose();
            Shutdown();
            return;
        }

        // 主题必须在创建窗口之前应用（SPEC §15.3）
        ThemeManager.Initialize();

        DispatcherUnhandledException += OnDispatcherUnhandledException;

        try
        {
            Controller = new AppController();
            Sync = new SyncCoordinator(Controller);
            Controller.Sync = Sync;
            Controller.SyncCaptureEnabled = Sync.Configured;
            Controller.LocalChanged += (_, e) => Sync.RecordLocalChanges(e.BeforeJson, e.AfterJson);
            Sync.ApplyTimer();
            Shell = new MainWindow(Controller, Sync);
            Sticky = new StickyWindow(Controller);
            _tray = new TrayIconService(Controller, Shell, Sticky);

            ThemeManager.ThemeChanged += () => Shell?.RefreshTheme();
            Shell.Show();
            Sticky.Show();
        }
        catch (Exception ex)
        {
            LogCrash("startup", ex);
            MessageBox.Show("启动失败：" + ex.Message + "\n\n详情见 " + CrashLogPath(), "番茄承诺", MessageBoxButton.OK, MessageBoxImage.Error);
            Shutdown(1);
            return;
        }

        _timer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(1) };
        _timer.Tick += (_, _) => Controller.Tick();
        _timer.Start();
    }

    /// <summary>崩溃日志路径（与数据文件同目录，便于排查）。</summary>
    public static string CrashLogPath()
    {
        string? dataFile = Environment.GetEnvironmentVariable("PP_DATA_FILE");
        string dir = string.IsNullOrWhiteSpace(dataFile)
            ? System.IO.Path.GetDirectoryName(StateStore.DefaultDataFile()) ?? "."
            : System.IO.Path.GetDirectoryName(System.IO.Path.GetFullPath(dataFile)) ?? ".";
        return System.IO.Path.Combine(dir, "startup-error.log");
    }

    private static void LogCrash(string stage, Exception ex)
    {
        try
        {
            string text = $"[{DateTime.Now:yyyy-MM-dd HH:mm:ss}] {stage}\n{ex}\n\n";
            System.IO.File.AppendAllText(CrashLogPath(), text, new System.Text.UTF8Encoding(false));
        }
        catch (Exception)
        {
            // 日志失败不阻断
        }
    }

    private void OnDispatcherUnhandledException(object sender, DispatcherUnhandledExceptionEventArgs e)
    {
        LogCrash("dispatcher", e.Exception);
        e.Handled = true;
        Controller?.SetStatus("发生未处理的错误：" + e.Exception.Message);
        MessageBox.Show("发生未处理的错误：" + e.Exception.Message + "\n\n详情见 " + CrashLogPath(), "番茄承诺", MessageBoxButton.OK, MessageBoxImage.Error);
    }

    protected override void OnExit(ExitEventArgs e)
    {
        _timer?.Stop();
        Sync?.Dispose();
        _tray?.Dispose();
        _guard?.Dispose();
        base.OnExit(e);
    }
}
