using System.IO;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Windows;
using System.Windows.Controls;
using Microsoft.Win32;
using PomodoroPromise.App.Core;
using PomodoroPromise.Domain;

namespace PomodoroPromise.App.Views;

/// <summary>
/// 设置视图：时长、间隔、缓冲区天数、音效开关 + 导出/导入。
/// 设置页交互语义（历史 Web 参考实现已随阶段4移除，当前为唯一实现）。
/// </summary>
public partial class SettingsView : UserControl
{
    private readonly AppController _controller;
    private readonly SyncCoordinator? _sync;
    private bool _importArmed;

    public SettingsView(AppController controller, SyncCoordinator? sync = null)
    {
        _controller = controller;
        _sync = sync;
        InitializeComponent();
        _controller.StateChanged += (_, _) => Render();
        if (_sync is not null) _sync.StatusChanged += (_, _) => Render();
        Loaded += (_, _) => Render();
        Render();
    }

    public void Render()
    {
        if (!IsLoaded) return;
        Settings s = _controller.State.Settings;
        if (!UserNameInput.IsKeyboardFocusWithin) UserNameInput.Text = s.UserName;
        if (!PomoInput.IsKeyboardFocusWithin) PomoInput.Text = s.PomodoroMinutes.ToString();
        if (!ShortBreakInput.IsKeyboardFocusWithin) ShortBreakInput.Text = s.ShortBreakMinutes.ToString();
        if (!LongBreakInput.IsKeyboardFocusWithin) LongBreakInput.Text = s.LongBreakMinutes.ToString();
        if (!EveryInput.IsKeyboardFocusWithin) EveryInput.Text = s.LongBreakEvery.ToString();
        if (!BufferDaysInput.IsKeyboardFocusWithin) BufferDaysInput.Text = s.BufferDays.ToString();
        SoundCheck.IsChecked = s.SoundEnabled;
        DataFileText.Text = "数据文件：" + _controller.DataFile;
        RenderSync();
    }

    /// <summary>渲染局域网同步卡片（监听地址 + 配置 + 状态）。</summary>
    private void RenderSync()
    {
        if (_sync is null) return;
        if (!SyncPortInput.IsKeyboardFocusWithin) SyncPortInput.Text = _sync.Port.ToString();
        if (!SyncTokenInput.IsKeyboardFocusWithin) SyncTokenInput.Text = _sync.Token;
        SyncListenCheck.IsChecked = _sync.Enabled;
        SyncAddressText.Text = _sync.AddressSummary();
        SyncStatusText.Text = "同步状态：" + _sync.Status
            + "　｜　上次同步 " + (_sync.LastSyncAt.Length > 0 ? _sync.LastSyncAt : "（尚未同步）");
    }

    private void OnSaveSync(object sender, RoutedEventArgs e)
    {
        if (_sync is null) return;
        int port = int.TryParse(SyncPortInput.Text, out int parsed) ? parsed : _sync.Port;
        _sync.ApplyConfig(port, SyncTokenInput.Text, SyncListenCheck.IsChecked == true);
        _controller.SetStatus(_sync.Enabled && !_sync.Listening ? _sync.Status : "同步设置已保存");
    }

    private void OnSave(object sender, RoutedEventArgs e)
    {
        var body = new JsonObject
        {
            ["userName"] = UserNameInput.Text,
            ["pomodoroMinutes"] = ParseNumber(PomoInput.Text, s => s.PomodoroMinutes),
            ["shortBreakMinutes"] = ParseNumber(ShortBreakInput.Text, s => s.ShortBreakMinutes),
            ["longBreakMinutes"] = ParseNumber(LongBreakInput.Text, s => s.LongBreakMinutes),
            ["longBreakEvery"] = ParseNumber(EveryInput.Text, s => s.LongBreakEvery),
            ["bufferDays"] = ParseNumber(BufferDaysInput.Text, s => s.BufferDays),
            ["soundEnabled"] = SoundCheck.IsChecked == true
        };
        _controller.MutateVoid((svc, st) => svc.SettingsUpdate(st, body.Deserialize<SettingsInput>(StateJson.Options)));
        _controller.SetStatus("设置已保存");
    }

    private static int ParseNumber(string text, Func<Settings, int> fallback)
    {
        return int.TryParse(text, out int value) ? value : fallback(new Settings());
    }

    private void OnExport(object sender, RoutedEventArgs e)
    {
        var dialog = new SaveFileDialog
        {
            FileName = "pomodoro-promise-" + _controller.State.Today.Date + ".json",
            Filter = "JSON 文件 (*.json)|*.json"
        };
        if (dialog.ShowDialog() != true) return;
        try
        {
            File.WriteAllText(dialog.FileName, StateJson.Serialize(_controller.State), new System.Text.UTF8Encoding(false));
            _controller.SetStatus("已导出到 " + dialog.FileName);
        }
        catch (Exception ex)
        {
            _controller.SetStatus("导出失败：" + ex.Message);
        }
    }

    private void OnImport(object sender, RoutedEventArgs e)
    {
        if (!_importArmed)
        {
            _importArmed = true;
            ImportButton.Content = "确认覆盖当前数据？";
            _controller.SetStatus("导入会【覆盖】当前全部数据且无法撤销。再点一次确认。");
            return;
        }

        _importArmed = false;
        ImportButton.Content = "导入数据（覆盖当前）";

        var dialog = new OpenFileDialog { Filter = "JSON 文件 (*.json)|*.json" };
        if (dialog.ShowDialog() != true) return;

        try
        {
            string text = File.ReadAllText(dialog.FileName);
            AppState incoming = StateJson.Deserialize(text);
            // 载荷由领域层统一生成：必须用 StateJson.Options，否则 SlotKind 枚举会写成数字导致导入失败。
            JsonElement payload = AppService.ToImportPayload(incoming);
            _controller.MutateVoid((svc, st) => svc.SettingsImport(st, new ImportInput { State = payload }));
            _controller.SetStatus("导入完成");
        }
        catch (RuleError ex)
        {
            _controller.SetStatus(ex.Message);
        }
        catch (Exception ex)
        {
            _controller.SetStatus("导入失败：" + ex.Message);
        }
    }
}
