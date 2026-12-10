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
/// 交互语义 1:1 对齐 public/js/views/settings.js。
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
        ApplyThemeSelection();
        _controller.StateChanged += (_, _) => Render();
        if (_sync is not null) _sync.StatusChanged += (_, _) => Render();
        Loaded += (_, _) => Render();
        Render();
    }

    /// <summary>把当前主题回填到三个单选按钮。</summary>
    private void ApplyThemeSelection()
    {
        ThemeSystemRadio.IsChecked = ThemeManager.Current == AppTheme.System;
        ThemeLightRadio.IsChecked = ThemeManager.Current == AppTheme.Light;
        ThemeDarkRadio.IsChecked = ThemeManager.Current == AppTheme.Dark;
    }

    /// <summary>主题切换（浅色 / 深色 / 跟随系统）。运行时立即生效（DynamicResource）。</summary>
    private void OnThemeChanged(object sender, RoutedEventArgs e)
    {
        if (!IsLoaded) return;
        AppTheme theme = ThemeSystemRadio.IsChecked == true
            ? AppTheme.System
            : (ThemeLightRadio.IsChecked == true ? AppTheme.Light : AppTheme.Dark);
        if (theme == ThemeManager.Current) return;
        ThemeManager.Set(theme);
        _controller.SetStatus("主题已切换：" + (theme == AppTheme.System ? "跟随系统" : theme == AppTheme.Light ? "浅色" : "深色"));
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

    /// <summary>渲染同步卡片（配置 + 状态）。</summary>
    private void RenderSync()
    {
        if (_sync is null) return;
        SyncConfig config = _sync.Config;
        if (!SyncServerInput.IsKeyboardFocusWithin) SyncServerInput.Text = config.Server;
        if (!SyncTokenInput.IsKeyboardFocusWithin) SyncTokenInput.Text = config.Token;
        if (!SyncIntervalInput.IsKeyboardFocusWithin) SyncIntervalInput.Text = config.IntervalSeconds.ToString();
        SyncAutoCheck.IsChecked = config.AutoSync;
        SyncStatusText.Text = "同步状态：" + _sync.Status
            + "　｜　已同步 rev=" + _sync.LastRev
            + "　｜　待推送 " + _sync.PendingCount + " 条"
            + "　｜　上次同步 " + (_sync.LastSyncAt.Length > 0 ? _sync.LastSyncAt : "（尚未同步）");
    }

    private void OnSaveSync(object sender, RoutedEventArgs e)
    {
        if (_sync is null) return;
        var config = new SyncConfig
        {
            Server = SyncServerInput.Text,
            Token = SyncTokenInput.Text,
            AutoSync = SyncAutoCheck.IsChecked == true,
            IntervalSeconds = int.TryParse(SyncIntervalInput.Text, out int seconds) && seconds >= 2 ? seconds : 10,
            LastRev = _sync.Config.LastRev,
            LastSyncAt = _sync.Config.LastSyncAt,
            Meta = _sync.Config.Meta,
            Pending = _sync.Config.Pending
        };
        _sync.SaveConfig(config);
        _controller.SetStatus("同步设置已保存");
    }

    private async void OnSyncNow(object sender, RoutedEventArgs e)
    {
        if (_sync is null) return;
        _controller.SetStatus("正在同步…");
        await _sync.SyncAsync();
        RenderSync();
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
        var payload = JsonDocument.Parse(body.ToJsonString()).RootElement.Clone();

        _controller.MutateVoid((svc, st) => svc.SettingsUpdate(st, JsonSerializer.Deserialize<SettingsInput>(payload.GetRawText(), StateJson.Options)));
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
            var payload = JsonDocument.Parse(JsonSerializer.Serialize(incoming)).RootElement.Clone();
            var wrapper = JsonDocument.Parse("{\"state\":" + payload.GetRawText() + "}").RootElement.Clone();
            _controller.MutateVoid((svc, st) => svc.SettingsImport(st, JsonSerializer.Deserialize<ImportInput>(wrapper.GetRawText(), StateJson.Options)));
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
