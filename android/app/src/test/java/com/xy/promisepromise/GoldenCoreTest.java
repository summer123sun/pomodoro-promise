package com.xy.promisepromise;

import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.engine.Clock;
import com.xy.promisepromise.engine.FixedClock;
import com.xy.promisepromise.engine.RuleException;
import com.xy.promisepromise.engine.Rules;
import com.xy.promisepromise.engine.Stats;
import com.xy.promisepromise.engine.TimerEngine;
import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;
import com.xy.promisepromise.local.LocalEndpoints;
import com.xy.promisepromise.model.J;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Pattern;

/**
 * 共享 golden 夹具回放（阶段1）：Java 本地规则引擎与 fixtures/golden/core-expected.json 逐例比对。
 * 归一化规则与 fixtures/golden/README.md 一致（剥离合成的 notes/sync、ID 归一化、键排序）。
 */
public class GoldenCoreTest {

    private static final Object UNDEFINED = new Object();
    private static final Pattern ID_RE = Pattern.compile("^[amu]_[0-9a-z]+$");

    private static final class Ctx {
        final Clock clock;
        final Rules rules;
        final Stats stats;
        final TimerEngine timer;
        final LocalEndpoints endpoints;

        Ctx(long ms) {
            this.clock = new FixedClock(ms);
            this.endpoints = new LocalEndpoints(clock);
            this.rules = endpoints.rules();
            this.stats = endpoints.stats();
            this.timer = endpoints.timer();
        }
    }

    private static String readResource(String name) {
        InputStream in = GoldenCoreTest.class.getResourceAsStream(name);
        if (in == null) throw new AssertionError("找不到夹具资源：" + name);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            return new String(out.toByteArray(), "UTF-8");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static long parseIsoMs(String iso) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date d = f.parse(iso);
            return d.getTime();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    public void 核心用例与共享golden夹具逐字节一致() throws Exception {
        runGolden("/golden/core-cases.json", "/golden/core-expected.json");
    }

    /** 批次2b 新增：自动安排 / 按天归档 / 分类 / 展示排序 / TodayDay / 统计入口。 */
    @Test
    public void 自动安排与归档用例与共享golden夹具逐字节一致() throws Exception {
        runGolden("/golden/core-cases-autoarrange.json", "/golden/core-expected-autoarrange.json");
    }

    @SuppressWarnings("unchecked")
    private void runGolden(String casesResource, String expectedResource) {
        Map<String, Object> doc = Json.parseObject(readResource(casesResource));
        List<Object> expectedList = (List<Object>) Json.parse(readResource(expectedResource));
        Map<String, Object> expectedById = new HashMap<String, Object>();
        for (Object o : expectedList) {
            Map<String, Object> e = Values.asMap(o);
            expectedById.put(Values.str(e, "id", ""), e);
        }

        long clockMs = parseIsoMs(Values.str(doc, "clock", "2026-12-03T02:00:00.000Z"));
        Map<String, Object> states = Values.asMap(doc.get("states"));
        List<Object> cases = Values.asList(doc.get("cases"));
        Ctx ctx = new Ctx(clockMs);

        List<String> failures = new ArrayList<String>();
        int checked = 0;
        for (Object co : cases) {
            Map<String, Object> c = Values.asMap(co);
            String id = Values.str(c, "id", "");
            String stateName = Values.str(c, "state", "");
            Map<String, Object> state = Values.deepCopyMap(Values.asMap(states.get(stateName)));

            Map<String, Object> result = new LinkedHashMap<String, Object>();
            result.put("id", id);
            try {
                Object value = UNDEFINED;
                for (Object so : Values.asList(c.get("steps"))) {
                    Map<String, Object> step = Values.asMap(so);
                    String op = Values.str(step, "op", "");
                    Map<String, Object> args = Values.asMap(step.get("args"));
                    if (args == null) args = new LinkedHashMap<String, Object>();
                    value = dispatch(op, state, args, ctx);
                }
                result.put("ok", Boolean.TRUE);
                if (value != UNDEFINED) result.put("value", value);
            } catch (RuleException e) {
                result.put("ok", Boolean.FALSE);
                result.put("error", e.getMessage());
            }
            result.put("state", state);

            Object expected = expectedById.get(id);
            if (expected == null) {
                failures.add("[" + id + "] MISSING in core-expected.json");
                continue;
            }
            String actualCanon = canonical(result, "", new HashMap<String, String>(), new int[]{0});
            String expectedCanon = canonical(expected, "", new HashMap<String, String>(), new int[]{0});
            checked++;
            if (!actualCanon.equals(expectedCanon)) {
                int di = 0;
                int lim = Math.min(actualCanon.length(), expectedCanon.length());
                while (di < lim && actualCanon.charAt(di) == expectedCanon.charAt(di)) di++;
                int from = Math.max(0, di - 120);
                failures.add("[" + id + "] MISMATCH at " + di
                        + "\n  expected: " + expectedCanon.substring(from, Math.min(expectedCanon.length(), di + 260))
                        + "\n  actual  : " + actualCanon.substring(from, Math.min(actualCanon.length(), di + 260)));
            }
        }

        assertTrue("golden 夹具比对失败 " + failures.size() + "/" + checked + "：\n"
                + join(failures, "\n"), failures.isEmpty());
        assertTrue("用例数量不一致", checked == expectedById.size());
    }

    private static String join(List<String> items, String sep) {
        StringBuilder sb = new StringBuilder();
        for (String s : items) {
            if (sb.length() > 0) sb.append(sep);
            sb.append(s);
        }
        return sb.toString();
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    private static boolean isStrippedPath(String kp) {
        return "state.today.notes".equals(kp) || "state.sync".equals(kp) || kp.startsWith("state.sync.");
    }

    @SuppressWarnings("unchecked")
    private static String canonical(Object v, String path, Map<String, String> ids, int[] counter) {
        if (v == null) return "null";
        if (v instanceof String) {
            String s = (String) v;
            if (ID_RE.matcher(s).matches()) {
                String mapped = ids.get(s);
                if (mapped == null) {
                    mapped = "<ID#" + (++counter[0]) + ">";
                    ids.put(s, mapped);
                }
                s = mapped;
            }
            return JsonWriter.write(s);
        }
        if (v instanceof Boolean) return v.toString();
        if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) return "null";
            if (d == Math.rint(d) && Math.abs(d) < 1e21) return Long.toString((long) d);
            return Double.toString(d);
        }
        if (v instanceof List) {
            StringBuilder sb = new StringBuilder();
            sb.append('[');
            List<Object> list = (List<Object>) v;
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(canonical(list.get(i), path + "[" + i + "]", ids, counter));
            }
            sb.append(']');
            return sb.toString();
        }
        if (v instanceof Map) {
            Map<String, Object> m = (Map<String, Object>) v;
            List<String> keys = new ArrayList<String>();
            for (Object k : m.keySet()) keys.add(String.valueOf(k));
            Collections.sort(keys);
            StringBuilder sb = new StringBuilder();
            sb.append('{');
            boolean first = true;
            for (String k : keys) {
                String kp = path.isEmpty() ? k : path + "." + k;
                if (isStrippedPath(kp)) continue;
                if (!first) sb.append(',');
                first = false;
                sb.append(JsonWriter.write(k)).append(':').append(canonical(m.get(k), kp, ids, counter));
            }
            sb.append('}');
            return sb.toString();
        }
        return JsonWriter.write(String.valueOf(v));
    }

    private static List<String> toStringList(Object raw) {
        List<String> out = new ArrayList<String>();
        if (raw instanceof List) {
            for (Object o : (List<?>) raw) out.add(Values.jsString(o));
        }
        return out;
    }

    private static Object stripState(Object resp) {
        Map<String, Object> m = Values.asMap(resp);
        if (m == null) return resp;
        Map<String, Object> copy = new LinkedHashMap<String, Object>(m);
        copy.remove("state");
        return copy;
    }

    private static Map<String, Object> bodyOf(Map<String, Object> args) {
        Map<String, Object> b = Values.asMap(args.get("body"));
        return b == null ? new LinkedHashMap<String, Object>() : b;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> committedOf(Map<String, Object> state) {
        Map<String, Object> today = Values.asMap(state.get("today"));
        return today == null ? null : Values.asList(today.get("committed"));
    }

    private static Object dispatch(String op, Map<String, Object> state, Map<String, Object> args, Ctx ctx) {
        if ("test.forceElapsed".equals(op)) {
            Map<String, Object> t = Values.asMap(state.get("timer"));
            t.put("endsAt", Rules.isoFromMs(ctx.clock.nowMs() - 1000L));
            return UNDEFINED;
        }
        if ("rules.validateEstimate".equals(op)) return ctx.rules.validateEstimate(args.get("raw"));
        if ("rules.buildSlots".equals(op)) return ctx.rules.buildSlots(Values.lng(args, "estimate", 0));
        if ("rules.commitActivities".equals(op)) return ctx.rules.commitActivities(state, toStringList(args.get("activityIds")));
        if ("rules.pickActivity".equals(op)) return ctx.rules.pickActivity(state, Values.strOrNull(args, "activityId"));
        if ("rules.markInterruption".equals(op)) return ctx.rules.markInterruption(state, Values.asMap(args.get("payload")));
        if ("rules.finishActivity".equals(op)) {
            Map<String, Object> r = ctx.rules.finishActivity(state, Values.strOrNull(args, "activityId"));
            return r == null ? UNDEFINED : r;
        }
        if ("rules.undoFinish".equals(op)) {
            Map<String, Object> r = ctx.rules.undoFinish(state, Values.strOrNull(args, "activityId"));
            return r == null ? UNDEFINED : r;
        }
        if ("rules.drawX".equals(op)) return ctx.rules.drawX(state, Values.strOrNull(args, "activityId"));
        if ("rules.applyReestimate".equals(op)) {
            return ctx.rules.applyReestimate(state, Values.strOrNull(args, "activityId"), args.get("count"));
        }
        if ("rules.computeEstimateError".equals(op)) {
            return Values.L(Rules.computeEstimateError(committedOf(state)));
        }
        if ("rules.countReestimates".equals(op)) {
            return Values.L(Rules.countReestimates(committedOf(state)));
        }
        if ("rules.finalizeDay".equals(op)) return ctx.rules.finalizeDay(state);
        if ("rules.ensureCurrentDay".equals(op)) return Boolean.valueOf(ctx.rules.ensureCurrentDay(state));
        if ("rules.refreshTodayRecord".equals(op)) {
            Map<String, Object> r = ctx.rules.refreshTodayRecord(state);
            return r == null ? UNDEFINED : r;
        }
        if ("stats.avgDailyPomodoros".equals(op)) return ctx.stats.avgDailyPomodoros(state, args.get("days"));
        if ("stats.drumBufferRope".equals(op)) return ctx.stats.drumBufferRope(state);
        if ("stats.totalPomodoros".equals(op)) return ctx.stats.totalPomodoros(state);
        if ("stats.avgPomodorosPerActivity".equals(op)) return ctx.stats.avgPomodorosPerActivity(state);
        if ("stats.avgLeadTimeDays".equals(op)) return ctx.stats.avgLeadTimeDays(state);
        if ("stats.buildStats".equals(op)) return ctx.stats.buildStats(state);

        if ("timer.startTimer".equals(op)) return ctx.timer.startTimer(state, Values.asMap(args.get("payload")));
        if ("timer.pauseTimer".equals(op)) return ctx.timer.pauseTimer(state);
        if ("timer.resumeTimer".equals(op)) return ctx.timer.resumeTimer(state);
        if ("timer.stopTimer".equals(op)) return ctx.timer.stopTimer(state);
        if ("timer.remainingSeconds".equals(op)) return Values.L(ctx.timer.remainingSeconds(state));
        if ("timer.settleIfDue".equals(op)) return Boolean.valueOf(ctx.timer.settleIfDue(state));
        if ("timer.settle".equals(op)) return ctx.timer.settle(state);
        if ("timer.ackTimer".equals(op)) return ctx.timer.ackTimer(state);
        if ("timer.timerState".equals(op)) return ctx.timer.timerState(state);

        if ("api.activitiesList".equals(op)) return stripState(ctx.endpoints.activitiesList(state));
        if ("api.activitiesCreate".equals(op)) return stripState(ctx.endpoints.activitiesCreate(state, bodyOf(args)));
        if ("api.activitiesUpdate".equals(op)) {
            return stripState(ctx.endpoints.activitiesUpdate(state, Values.strOrNull(args, "id"), bodyOf(args)));
        }
        if ("api.activitiesRemove".equals(op)) return stripState(ctx.endpoints.activitiesRemove(state, Values.strOrNull(args, "id")));
        if ("api.todayCommit".equals(op)) return stripState(ctx.endpoints.todayCommit(state, bodyOf(args)));
        if ("api.todayPick".equals(op)) return stripState(ctx.endpoints.todayPick(state, bodyOf(args)));
        if ("api.todayMark".equals(op)) return stripState(ctx.endpoints.todayMark(state, bodyOf(args)));
        if ("api.todaySlot".equals(op)) return stripState(ctx.endpoints.todaySlot(state, bodyOf(args)));
        if ("api.todayFinish".equals(op)) return stripState(ctx.endpoints.todayFinish(state, bodyOf(args)));
        if ("api.todayUndoFinish".equals(op)) return stripState(ctx.endpoints.todayUndoFinish(state, bodyOf(args)));
        if ("api.timerStart".equals(op)) return stripState(ctx.endpoints.timerStart(state, bodyOf(args)));
        if ("api.timerPause".equals(op)) return stripState(ctx.endpoints.timerPause(state));
        if ("api.timerResume".equals(op)) return stripState(ctx.endpoints.timerResume(state));
        if ("api.timerStop".equals(op)) return stripState(ctx.endpoints.timerStop(state));
        if ("api.timerAck".equals(op)) return stripState(ctx.endpoints.timerAck(state));
        if ("api.timerState".equals(op)) return stripState(ctx.endpoints.timerState(state));
        if ("api.recordsList".equals(op)) return stripState(ctx.endpoints.recordsList(state));
        if ("api.review".equals(op)) return stripState(ctx.endpoints.review(state, bodyOf(args)));
        if ("api.statsOnly".equals(op)) return stripState(ctx.endpoints.statsOnly(state));
        if ("api.settingsGet".equals(op)) return stripState(ctx.endpoints.settingsGet(state));
        if ("api.settingsUpdate".equals(op)) return stripState(ctx.endpoints.settingsUpdate(state, bodyOf(args)));
        if ("api.settingsImport".equals(op)) return stripState(ctx.endpoints.settingsImport(state, bodyOf(args)));

        if ("rules.archiveDay".equals(op)) {
            ctx.rules.archiveDay(state, Values.strOrNull(args, "date"));
            return UNDEFINED;
        }
        if ("rules.snapshotCommitted".equals(op)) {
            return ctx.rules.snapshotCommitted(state, committedOf(state), Values.strOrNull(args, "date"));
        }
        if ("rules.categoryOf".equals(op)) {
            return Rules.categoryOf(Values.truthy(args.get("unplanned")),
                    Values.strOrNull(args, "deadline"), Values.strOrNull(args, "refDate"));
        }
        if ("rules.archivedCommitted".equals(op)) {
            return Rules.archivedCommitted(state, Values.strOrNull(args, "date"));
        }
        if ("rules.autoArrangeToday".equals(op)) {
            ctx.rules.autoArrangeToday(state);
            return UNDEFINED;
        }
        if ("rules.sortedCommitted".equals(op)) {
            List<Object> ids = new ArrayList<Object>();
            for (com.xy.promisepromise.model.CommittedEntry e
                    : Rules.sortedCommitted(modelEntries(state), modelActivities(state))) {
                ids.add(e.activityId);
            }
            return ids;
        }
        if ("rules.consumedSlots".equals(op)) {
            return Values.L(Rules.consumedSlots(Values.asMap(args.get("entry"))));
        }
        if ("rules.reservedSlots".equals(op)) {
            return Values.L(Rules.reservedSlots(Values.asMap(args.get("entry"))));
        }
        if ("stats.buildRope".equals(op)) return ctx.stats.buildRope(state, args.get("drum"));
        if ("stats.dailyFlow".equals(op)) return ctx.stats.dailyFlow(state);
        if ("stats.shiftDate".equals(op)) {
            return Stats.shiftDate(Values.str(args, "date", ""), (int) Values.lng(args, "deltaDays", 0));
        }
        if ("api.todayDay".equals(op)) {
            return stripState(ctx.endpoints.todayDay(state, Values.strOrNull(args, "date")));
        }

        throw new IllegalArgumentException("unknown op in golden: " + op);
    }

    /** 状态里的今日承诺 → 展示层模型（供 sortedCommitted 用）。 */
    private static List<com.xy.promisepromise.model.CommittedEntry> modelEntries(Map<String, Object> state) {
        List<com.xy.promisepromise.model.CommittedEntry> out =
                new ArrayList<com.xy.promisepromise.model.CommittedEntry>();
        List<Object> raw = committedOf(state);
        if (raw != null) {
            for (Object o : raw) {
                Map<String, Object> m = Values.asMap(o);
                if (m != null) out.add(com.xy.promisepromise.model.CommittedEntry.fromJson(J.of(m)));
            }
        }
        return out;
    }

    /** 状态里的活动清单 → 展示层模型（供 sortedCommitted 用）。 */
    private static List<com.xy.promisepromise.model.ActivityItem> modelActivities(Map<String, Object> state) {
        List<com.xy.promisepromise.model.ActivityItem> out =
                new ArrayList<com.xy.promisepromise.model.ActivityItem>();
        List<Object> raw = Values.asList(state.get("activityList"));
        if (raw != null) {
            for (Object o : raw) {
                Map<String, Object> m = Values.asMap(o);
                if (m != null) out.add(com.xy.promisepromise.model.ActivityItem.fromJson(J.of(m)));
            }
        }
        return out;
    }
}
