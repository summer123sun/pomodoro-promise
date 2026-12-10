using System;
using System.IO;
using System.Linq;
using System.Text.Json;
using System.Windows;
using System.Windows.Media;
using PomodoroPromise.App.Core;
using PomodoroPromise.App.Sticky;
using PomodoroPromise.Domain;
using Xunit;

namespace PomodoroPromise.App.Tests;

/// <summary>
/// 悬浮便签胶囊 / 悬停预览卡的几何与领域往返测试（SPEC §17）。
///
/// 覆盖：
/// 1) 胶囊贴边矩形计算（左 / 右 / 上 / 下四向）；
/// 2) 预览卡在屏幕边缘的夹取（不出屏）；
/// 3) 胶囊尺寸按 DPI 缩放；
/// 4) 预览卡的「画 X」走**领域服务** TodaySlot 后的状态变化。
/// </summary>
public sealed class CapsuleGeometryTests : IDisposable
{
    private readonly string _dir = Path.Combine(
        Path.GetTempPath(), "pp-capsule-" + Guid.NewGuid().ToString("N"));

    public CapsuleGeometryTests() => Directory.CreateDirectory(_dir);

    public void Dispose()
    {
        try { Directory.Delete(_dir, true); } catch (Exception) { /* 清理失败不影响断言 */ }
    }

    private static Rect WorkArea => new Rect(0, 0, 1920, 1040);

    // ---------------- 1. 四向贴边 ----------------

    [Fact]
    public void DockPoint_Left_VisibleCapsuleFlushToLeftEdge()
    {
        Size win = DockGeometry.CapsuleWindowSize(1.0);
        Point p = DockGeometry.DockPoint(WorkArea, win, DockEdge.Left, 300, 200);

        // 可见胶囊左边缘 = 工作区左边缘（窗口再往左留出阴影留白）
        Assert.Equal(WorkArea.Left, p.X + DockGeometry.ShadowMargin, 3);
        // 垂直方向保留原位置
        Assert.Equal(200, p.Y, 3);
    }

    [Fact]
    public void DockPoint_Right_VisibleCapsuleFlushToRightEdge()
    {
        Size win = DockGeometry.CapsuleWindowSize(1.0);
        Point p = DockGeometry.DockPoint(WorkArea, win, DockEdge.Right, 300, 200);

        double visibleRight = p.X + DockGeometry.ShadowMargin + DockGeometry.CapsuleSize(1.0).Width;
        Assert.Equal(WorkArea.Right, visibleRight, 3);
        Assert.Equal(200, p.Y, 3);
    }

    [Fact]
    public void DockPoint_Top_VisibleCapsuleFlushToTopEdge()
    {
        Size win = DockGeometry.CapsuleWindowSize(1.0);
        Point p = DockGeometry.DockPoint(WorkArea, win, DockEdge.Top, 400, 200);

        Assert.Equal(WorkArea.Top, p.Y + DockGeometry.ShadowMargin, 3);
        Assert.Equal(400, p.X, 3);
    }

    [Fact]
    public void DockPoint_Bottom_VisibleCapsuleFlushToBottomEdge()
    {
        Size win = DockGeometry.CapsuleWindowSize(1.0);
        Point p = DockGeometry.DockPoint(WorkArea, win, DockEdge.Bottom, 400, 200);

        double visibleBottom = p.Y + DockGeometry.ShadowMargin + DockGeometry.CapsuleSize(1.0).Height;
        Assert.Equal(WorkArea.Bottom, visibleBottom, 3);
        Assert.Equal(400, p.X, 3);
    }

    [Fact]
    public void DockPoint_StaysInsideWorkAreaOnSmallScreen()
    {
        Rect small = new Rect(0, 0, 320, 200);
        Size win = DockGeometry.CapsuleWindowSize(1.0);
        Point p = DockGeometry.DockPoint(small, win, DockEdge.Right, 0, 0);

        // 可见胶囊不能超出工作区右边界
        double visibleRight = p.X + DockGeometry.ShadowMargin + DockGeometry.CapsuleSize(1.0).Width;
        Assert.True(visibleRight <= small.Right + 0.5, "capsule overflows right edge: " + visibleRight);
    }

    [Fact]
    public void CapsuleGeometry_FlatSideSitsOnDockEdge()
    {
        Rect bounds = new Rect(0, 0, 210, 46);

        var left = (PathGeometry)DockGeometry.CapsuleGeometry(bounds, DockEdge.Left, 23);
        var leftFigure = Assert.Single(left.Figures);
        Assert.Equal(bounds.Left, leftFigure.StartPoint.X, 3);

        var right = (PathGeometry)DockGeometry.CapsuleGeometry(bounds, DockEdge.Right, 23);
        var rightFigure = Assert.Single(right.Figures);
        Assert.Equal(bounds.Right, rightFigure.StartPoint.X, 3);

        // 两端各两个圆弧（一侧全圆）
        Assert.Equal(5, leftFigure.Segments.Count);
        Assert.Equal(2, leftFigure.Segments.Count(s => s is ArcSegment));
    }

    // ---------------- 2. 预览卡夹取 ----------------

    [Fact]
    public void ClampCardPosition_PushesCardBackInsideWorkArea()
    {
        Size card = new Size(300, 260);

        // 右下角：两个方向都要被夹回
        Point p = DockGeometry.ClampCardPosition(card, new Point(1900, 1030), WorkArea);
        Assert.Equal(WorkArea.Right - card.Width, p.X, 3);
        Assert.Equal(WorkArea.Bottom - card.Height, p.Y, 3);

        // 左上角：保持不动
        Point q = DockGeometry.ClampCardPosition(card, new Point(10, 20), WorkArea);
        Assert.Equal(10, q.X, 3);
        Assert.Equal(20, q.Y, 3);
    }

    [Fact]
    public void ClampCardPosition_UsesGivenMonitorWorkArea()
    {
        // 第二块显示器（左侧）的工作区
        Rect second = new Rect(-1920, 0, 1920, 1040);
        Size card = new Size(300, 260);
        // 指针落在第二块显示器的**右侧之外** → X 被夹回工作区内
        Point p = DockGeometry.ClampCardPosition(card, new Point(-100, 1000), second);

        Assert.Equal(second.Right - card.Width, p.X, 3);
        Assert.Equal(second.Bottom - card.Height, p.Y, 3);
        Assert.True(p.X >= second.Left);
    }

    // ---------------- 3. DPI 缩放 ----------------

    [Fact]
    public void CapsuleSize_ScalesWithDpi()
    {
        Size normal = DockGeometry.CapsuleSize(1.0);
        Assert.Equal(DockGeometry.CapsuleBaseWidth, normal.Width, 3);
        Assert.Equal(DockGeometry.CapsuleBaseHeight, normal.Height, 3);

        Size scaled = DockGeometry.CapsuleSize(1.5);
        Assert.Equal(DockGeometry.CapsuleBaseWidth * 1.5, scaled.Width, 3);
        Assert.Equal(DockGeometry.CapsuleBaseHeight * 1.5, scaled.Height, 3);

        // 窗口尺寸 = 可见胶囊 + 两侧阴影留白
        Size win = DockGeometry.CapsuleWindowSize(1.5);
        Assert.Equal(scaled.Width + DockGeometry.ShadowMargin * 2, win.Width, 3);
        Assert.Equal(scaled.Height + DockGeometry.ShadowMargin * 2, win.Height, 3);

        // 非法缩放系数回落到 1
        Assert.Equal(DockGeometry.CapsuleBaseWidth, DockGeometry.CapsuleSize(0).Width, 3);
    }

    // ---------------- 4. 领域往返：预览卡「画 X」 ----------------

    [Fact]
    public void PreviewSlotDraw_GoesThroughDomainService()
    {
        var controller = new AppController(Path.Combine(_dir, "state.json"));

        controller.MutateVoid((svc, st) => svc.ActivitiesCreate(st, new ActivityInput
        {
            Title = JsonString("写测试"),
            Estimate = JsonNumber(3)
        }));
        string id = controller.State.ActivityList[0].Id;

        controller.MutateVoid((svc, st) => svc.TodayCommit(st, new CommitInput
        {
            ActivityIds = JsonArray(id)
        }));

        CommittedEntry entry = Assert.Single(controller.State.Today.Committed);
        Assert.Equal(3, entry.Slots.Count);
        Assert.All(entry.Slots, s => Assert.False(s.Filled));
        Assert.Equal(0, entry.Used);

        // 预览卡的「画 X」：与 TodayView.xaml.cs 相同的参数构造，走领域服务 TodaySlot
        controller.MutateVoid((svc, st) => svc.TodaySlot(st, new SlotInput
        {
            ActivityId = JsonString(id)
        }));

        entry = Assert.Single(controller.State.Today.Committed);
        Assert.Equal(1, entry.Slots.Count(s => s.Filled));
        Assert.Equal(1, entry.Used);
        Assert.True(entry.Slots[0].Filled);
    }

    [Fact]
    public void PreviewCheck_UncheckGoesThroughDomainService()
    {
        var controller = new AppController(Path.Combine(_dir, "state2.json"));

        controller.MutateVoid((svc, st) => svc.ActivitiesCreate(st, new ActivityInput
        {
            Title = JsonString("可勾选"),
            Estimate = JsonNumber(2)
        }));
        string id = controller.State.ActivityList[0].Id;
        controller.MutateVoid((svc, st) => svc.TodayCommit(st, new CommitInput { ActivityIds = JsonArray(id) }));

        // 勾选 = 完成（TodayFinish）
        controller.MutateVoid((svc, st) => svc.TodayFinish(st, new ActivityIdInput { ActivityId = JsonString(id) }));
        Assert.True(Assert.Single(controller.State.Today.Committed).Completed);

        // 取消勾选 = 撤销完成（TodayUndoFinish）
        controller.MutateVoid((svc, st) => svc.TodayUndoFinish(st, new ActivityIdInput { ActivityId = JsonString(id) }));
        Assert.False(Assert.Single(controller.State.Today.Committed).Completed);
    }

    // ---------------- 工具 ----------------

    private static JsonElement JsonString(string value) =>
        JsonDocument.Parse("\"" + value.Replace("\"", "\\") + "\"").RootElement.Clone();

    private static JsonElement JsonNumber(int value) =>
        JsonDocument.Parse(value.ToString()).RootElement.Clone();

    private static JsonElement JsonArray(params string[] values) =>
        JsonDocument.Parse("[" + string.Join(",", values.Select(v => "\"" + v + "\"")) + "]").RootElement.Clone();
}
