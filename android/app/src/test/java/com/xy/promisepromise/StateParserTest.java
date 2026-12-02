package com.xy.promisepromise;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.model.ActivityItem;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.CommittedEntry;
import com.xy.promisepromise.model.J;
import com.xy.promisepromise.model.RecordRow;
import com.xy.promisepromise.model.Stats;
import com.xy.promisepromise.model.TimerState;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Map;

/** 完整 state 的解析（GET /api/state 的 state 字段 / 写操作返回的 state 字段）。 */
public class StateParserTest {

    private static Map<String, Object> fixture() {
        InputStream in = StateParserTest.class.getResourceAsStream("/state-fixture.json");
        assertNotNull("找不到测试夹具 state-fixture.json", in);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            in.close();
            return Json.parseObject(new String(out.toByteArray(), "UTF-8"));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    public void 解析设置() {
        AppState state = AppState.fromJson(fixture());
        assertEquals("summer", state.settings.userName);
        assertEquals(25, state.settings.pomodoroMinutes);
        assertEquals(5, state.settings.shortBreakMinutes);
        assertEquals(20, state.settings.longBreakMinutes);
        assertEquals(4, state.settings.longBreakEvery);
        assertEquals(10, state.settings.bufferDays);
        assertTrue(state.settings.soundEnabled);
    }

    @Test
    public void 解析活动清单() {
        AppState state = AppState.fromJson(fixture());
        assertEquals(2, state.activityList.size());
        ActivityItem a1 = state.activityList.get(0);
        assertEquals("a_1", a1.id);
        assertEquals("客厅整洁", a1.title);
        assertEquals(3, a1.estimate);
        assertNull(a1.deadline);
        assertFalse(a1.unplanned);
        assertFalse(a1.done);
        assertEquals("2026-12-02", a1.committedOn);
        ActivityItem a2 = state.activityList.get(1);
        assertTrue(a2.unplanned);
        assertEquals("2026-12-05", a2.deadline);
        assertEquals(2, state.openActivities().size());
    }

    @Test
    public void 解析今日待办与预估格() {
        AppState state = AppState.fromJson(fixture());
        assertEquals("2026-12-02", state.today.date);
        assertEquals("a_1", state.today.currentActivityId);
        assertEquals(2, state.today.pomodorosCompleted);
        assertEquals(Integer.valueOf(2), state.today.pomodorosByMinutes.get("25"));
        assertEquals(Integer.valueOf(1), state.today.pomodorosByMinutes.get("40"));

        assertEquals(1, state.today.committed.size());
        CommittedEntry entry = state.today.committed.get(0);
        assertEquals("a_1", entry.activityId);
        assertEquals("客厅整洁", entry.title);
        assertFalse(entry.completed);
        assertEquals(4, entry.slots.size());
        assertEquals(3, entry.reservedBoxes());
        assertEquals(2, entry.usedSlots());
        assertEquals(1, entry.internalMarks.size());
        assertEquals("想喝水", entry.internalMarks.get(0).title);
        assertEquals(1, entry.externalMarks.size());
        assertEquals("电话比娜", entry.externalMarks.get(0).title);
        assertEquals(1, entry.reestimateLevel);
        assertEquals("circle", entry.pendingReestimate);
        assertFalse(entry.needsSplit);

        assertNotNull(state.today.currentEntry());
        assertEquals("客厅整洁", state.today.currentEntry().title);
        assertEquals(3, state.today.totalReserved());
    }

    @Test
    public void 解析计划外紧急区() {
        AppState state = AppState.fromJson(fixture());
        assertEquals(1, state.today.unplannedUrgent.size());
        assertEquals("打电话订票", state.today.unplannedUrgent.get(0).title);
        assertEquals("internal", state.today.unplannedUrgent.get(0).from);
        assertFalse(state.today.unplannedUrgent.get(0).done);
    }

    @Test
    public void 解析记录表() {
        AppState state = AppState.fromJson(fixture());
        assertEquals(1, state.records.size());
        RecordRow row = state.records.get(0);
        assertEquals("2026-12-01", row.date);
        assertEquals(7, row.pomodoros);
        assertEquals(-2, row.estimateError);
        assertEquals(1, row.reestimates);
        assertTrue(row.reviewed);
    }

    @Test
    public void 解析计时器状态() {
        AppState state = AppState.fromJson(fixture());
        TimerState timer = state.timer;
        assertEquals("running", timer.status);
        assertTrue(timer.isRunning());
        assertFalse(timer.isIdle());
        assertEquals("focus", timer.kind);
        assertEquals(25, timer.minutes);
        assertEquals("a_1", timer.activityId);
        assertEquals("2026-12-02T10:00:00Z", timer.startedAt);
        assertEquals("2026-12-02T10:25:00Z", timer.endsAt);
        assertEquals(900, timer.remainingSeconds);
        assertEquals(1, timer.voidedCount);
        assertFalse(timer.ringing);
        assertFalse(timer.settled);
        assertEquals(1500, timer.totalSeconds());
    }

    @Test
    public void 解析鼓缓冲区绳子() {
        Stats stats = Stats.fromJson(J.of(Json.parseObject(
                "{\"avgDailyPomodoros\":3.5,\"avgPomodorosPerActivity\":2.25,\"avgLeadTimeDays\":1.5,"
                        + "\"drumBufferRope\":{\"drum\":3.5,\"buffer\":40,\"target\":35.0,"
                        + "\"bufferDays\":10,\"status\":\"surplus\",\"todayPomodoros\":4,\"hasHistory\":true}}")));
        assertEquals(3.5d, stats.drumBufferRope.drum, 0.0001d);
        assertEquals(40, stats.drumBufferRope.buffer);
        assertEquals(35.0d, stats.drumBufferRope.target, 0.0001d);
        assertEquals(10, stats.drumBufferRope.bufferDays);
        assertEquals("surplus", stats.drumBufferRope.status);
        assertEquals("过剩", stats.drumBufferRope.statusLabel());
        assertEquals(4, stats.drumBufferRope.todayPomodoros);
        assertEquals(3.5d, stats.avgDailyPomodoros, 0.0001d);
        assertEquals(2.25d, stats.avgPomodorosPerActivity, 0.0001d);
        assertEquals(1.5d, stats.avgLeadTimeDays, 0.0001d);
    }

    @Test
    public void 字段缺失时不崩溃() {
        AppState state = AppState.fromJson(J.of(Json.parseObject("{}")));
        assertNotNull(state.settings);
        assertEquals(25, state.settings.pomodoroMinutes);
        assertEquals(0, state.activityList.size());
        assertEquals(0, state.today.committed.size());
        assertEquals("idle", state.timer.status);
        assertEquals(0, state.records.size());
    }
}
