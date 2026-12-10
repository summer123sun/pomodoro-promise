using System.Windows;
using System.Windows.Automation;
using System.Windows.Automation.Peers;
using System.Windows.Controls;

namespace PomodoroPromise.App.Sticky;

/// <summary>
/// 预览卡表面（Border 派生）。
///
/// 之所以自定义：UI 自动化按 **ControlType** 定位控件，原来的悬停预览是 ToolTip，
/// 改成独立浮窗后自动化树里就没有 ToolTip 节点了。这里把自动化类型显式声明为
/// <see cref="AutomationControlType.ToolTip"/>，让「悬停预览」在自动化层面仍是
/// 一个 ToolTip 节点（不改任何既有 AutomationId）。
/// </summary>
public sealed class PreviewCardSurface : Border
{
    protected override AutomationPeer OnCreateAutomationPeer() => new PreviewCardSurfacePeer(this);
}

/// <summary>预览卡表面的自动化 peer：ControlType 固定为 ToolTip。</summary>
public sealed class PreviewCardSurfacePeer : FrameworkElementAutomationPeer
{
    public PreviewCardSurfacePeer(PreviewCardSurface owner) : base(owner)
    {
    }

    protected override AutomationControlType GetAutomationControlTypeCore() => AutomationControlType.ToolTip;

    protected override string GetClassNameCore() => nameof(PreviewCardSurface);
}
