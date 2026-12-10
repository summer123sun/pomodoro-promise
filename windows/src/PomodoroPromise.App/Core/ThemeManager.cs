using System.IO;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Windows;
using Microsoft.Win32;

namespace PomodoroPromise.App.Core;

/// <summary>主题选项（SPEC §15.3）。</summary>
public enum AppTheme
{
    /// <summary>跟随系统</summary>
    System,
    /// <summary>浅色</summary>
    Light,
    /// <summary>深色</summary>
    Dark
}

/// <summary>
/// 主题管理器（SPEC §15.3）：
/// 浅色 / 深色两套 ResourceDictionary，运行时**替换合并字典的 Source** 切换。
///
/// 关键约束：所有颜色 / 画刷引用必须用 **DynamicResource**——StaticResource 在
/// 资源字典被替换时不会刷新已创建的元素，运行时切主题就会「只换一半」。
/// </summary>
public static class ThemeManager
{
    private const string FileName = "theme.json";
    private const string Key = "pp_theme";

    /// <summary>当前主题选项</summary>
    public static AppTheme Current { get; private set; } = AppTheme.System;

    /// <summary>主题切换时的回调（界面可据此刷新）</summary>
    public static event Action? ThemeChanged;

    private static string SettingsPath => Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
        "PomodoroPromise",
        FileName);

    /// <summary>启动时调用：读取设置并应用。</summary>
    public static void Initialize()
    {
        Current = Load();
        Apply();
    }

    /// <summary>切换主题并持久化。</summary>
    public static void Set(AppTheme theme)
    {
        Current = theme;
        Save(theme);
        Apply();
        ThemeChanged?.Invoke();
    }

    /// <summary>当前是否应当使用深色外观。</summary>
    public static bool IsDark()
    {
        if (Current == AppTheme.Dark) return true;
        if (Current == AppTheme.Light) return false;
        return !SystemIsLight();
    }

    /// <summary>Windows 系统当前是否使用浅色外观（AppsUseLightTheme）。</summary>
    private static bool SystemIsLight()
    {
        try
        {
            using RegistryKey? key = Registry.CurrentUser.OpenSubKey(
                @"Software\Microsoft\Windows\CurrentVersion\Themes\Personalize");
            if (key?.GetValue("AppsUseLightTheme") is int value) return value != 0;
        }
        catch (Exception)
        {
            // 读不到就按浅色处理，不影响功能
        }
        return true;
    }

    /// <summary>把应用资源里的主题字典替换为当前主题（浅色 / 深色）。</summary>
    private static void Apply()
    {
        Application? app = Application.Current;
        if (app is null) return;

        ResourceDictionary? target = null;
        foreach (ResourceDictionary dict in app.Resources.MergedDictionaries)
        {
            string src = dict.Source?.OriginalString ?? "";
            if (src.EndsWith("Colors.xaml", StringComparison.OrdinalIgnoreCase)
                || src.EndsWith("Colors.Dark.xaml", StringComparison.OrdinalIgnoreCase))
            {
                target = dict;
                break;
            }
        }
        if (target is null) return;

        string file = IsDark() ? "Theme/Colors.Dark.xaml" : "Theme/Colors.xaml";
        if (string.Equals(target.Source?.OriginalString, file, StringComparison.OrdinalIgnoreCase)) return;
        target.Source = new Uri(file, UriKind.Relative);
    }

    private static AppTheme Load()
    {
        try
        {
            if (!File.Exists(SettingsPath)) return AppTheme.System;
            JsonNode? root = JsonNode.Parse(File.ReadAllText(SettingsPath));
            string? value = root?[Key]?.GetValue<string>();
            return value switch
            {
                "light" => AppTheme.Light,
                "dark" => AppTheme.Dark,
                _ => AppTheme.System
            };
        }
        catch (Exception)
        {
            return AppTheme.System;
        }
    }

    private static void Save(AppTheme theme)
    {
        try
        {
            string dir = Path.GetDirectoryName(SettingsPath) ?? ".";
            Directory.CreateDirectory(dir);
            var root = new JsonObject
            {
                [Key] = theme switch
                {
                    AppTheme.Light => "light",
                    AppTheme.Dark => "dark",
                    _ => "system"
                }
            };
            File.WriteAllText(SettingsPath, root.ToJsonString(), new System.Text.UTF8Encoding(false));
        }
        catch (Exception)
        {
            // 持久化失败不影响本次运行
        }
    }
}
