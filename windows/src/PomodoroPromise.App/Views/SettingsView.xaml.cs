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
    private bool _importArmed;

    public SettingsView(AppController controller)
    {
        _controller = controller;
        InitializeComponent();
        _controller.StateChanged += (_, _) => Render();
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
