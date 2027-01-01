using System.Windows;
using System.Windows.Media;

namespace PomodoroPromise.App.Core;

/// <summary>
/// 自绘控件的画刷解析：优先用绑定值，其次回落应用资源里的同名画刷，最后用兜底色。
/// 原先 SlotView 与 TimerRing 各抄了一份，现统一到此处。
/// </summary>
public static class UiBrush
{
    /// <summary>取绑定的画刷；没绑定就回落到应用资源里的同名画刷；再没有就用兜底色。</summary>
    public static Brush Resolve(Brush? bound, string resourceKey, Color fallback)
    {
        if (bound is not null) return bound;
        if (Application.Current?.TryFindResource(resourceKey) is Brush found) return found;
        return new SolidColorBrush(fallback);
    }
}
