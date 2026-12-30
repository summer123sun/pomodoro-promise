package com.xy.promisepromise.local;

import com.xy.promisepromise.engine.Clock;
import com.xy.promisepromise.engine.RuleException;
import com.xy.promisepromise.engine.Rules;
import com.xy.promisepromise.engine.Stats;
import com.xy.promisepromise.engine.TimerEngine;
import com.xy.promisepromise.engine.Values;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 本地业务端点层：在本机完成全部业务操作（离线独立可用）。
 * 输入输出保持与旧 HTTP 接口相同的 Map 形状（{ok:true, state, ...}），
 * 让 AppController 与各 Fragment 无需改写调用方式。
 */
public final class LocalEndpoints {

    private static final String[] SETTING_KEYS = {
            "userName", "pomodoroMinutes", "shortBreakMinutes", "longBreakMinutes",
            "longBreakEvery", "bufferDays", "soundEnabled"
    };
    private static final String[] REVIEW_ORDER = {"tracked", "recorded", "processed", "visualized"};

    private final Clock clock;
    private final Rules rules;
    private final Stats stats;
    private final TimerEngine timer;

    public LocalEndpoints(Clock clock) {
        this.clock = clock;
        this.rules = new Rules(clock);
        this.stats = new Stats(clock, rules);
        this.timer = new TimerEngine(clock, rules);
    }

    public Rules rules() {
        return rules;
    }

    public Stats stats() {
        return stats;
    }

    public TimerEngine timer() {
        return timer;
    }

    /**
     * 统一分发入口：路由处理完再排今天的自动安排，
     * 这样新建 / 改期限的活动当次请求就归位，返回给客户端的状态已经是排好的。
     *
     * 自动安排只在这里调用：共享 golden 夹具直接调用端点方法，
     * 走分发入口会把自动安排写进状态，夹具的 state 逐字节比对会失真。
     */
    public Map<String, Object> handle(String method, String path, Object rawBody, Map<String, Object> state) {
        Map<String, Object> res = dispatch(method, path, rawBody, state);
        rules.autoArrangeToday(state);
        return res;
    }

    private Map<String, Object> dispatch(String method, String path, Object rawBody, Map<String, Object> state) {
        Map<String, Object> body = Values.asMap(rawBody);
        if (body == null) body = new LinkedHashMap<String, Object>();
        ensureDayArchive(state);
        if ("GET".equals(method)) {
            if ("/api/state".equals(path)) return ok(state, null);
            if ("/api/settings".equals(path)) return settingsGet(state);
            if ("/api/activities".equals(path)) return activitiesList(state);
            if ("/api/timer/state".equals(path)) return timerState(state);
            if ("/api/records".equals(path)) return recordsList(state);
            if ("/api/stats".equals(path)) return statsOnly(state);
            if (path.startsWith("/api/today/day")) return todayDay(state, queryValue(path, "date"));
        } else if ("PUT".equals(method)) {
            if ("/api/settings".equals(path)) return settingsUpdate(state, body);
        } else if ("POST".equals(method)) {
            if ("/api/activities".equals(path)) return activitiesCreate(state, body);
            if ("/api/today/commit".equals(path)) return todayCommit(state, body);
            if ("/api/today/pick".equals(path)) return todayPick(state, body);
            if ("/api/today/mark".equals(path)) return todayMark(state, body);
            if ("/api/today/slot".equals(path)) return todaySlot(state, body);
            if ("/api/today/finish".equals(path)) return todayFinish(state, body);
            if ("/api/today/undo-finish".equals(path)) return todayUndoFinish(state, body);
            if ("/api/timer/start".equals(path)) return timerStart(state, body);
            if ("/api/timer/pause".equals(path)) return timerPause(state);
            if ("/api/timer/resume".equals(path)) return timerResume(state);
            if ("/api/timer/stop".equals(path)) return timerStop(state);
            if ("/api/timer/ack".equals(path)) return timerAck(state);
            if ("/api/review".equals(path)) return review(state, body);
        } else if ("PATCH".equals(method)) {
            if (path.startsWith("/api/activities/")) {
                return activitiesUpdate(state, path.substring("/api/activities/".length()), body);
            }
        } else if ("DELETE".equals(method)) {
            if (path.startsWith("/api/activities/")) {
                return activitiesRemove(state, path.substring("/api/activities/".length()));
            }
        }
        throw new RuleException("未知接口：" + method + " " + path);
    }

    // ---------------- 公共响应包装 ----------------

    private static Map<String, Object> ok(Map<String, Object> state, Map<String, Object> extra) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("ok", Boolean.TRUE);
        out.put("state", state);
        if (extra != null) out.putAll(extra);
        return out;
    }

    private static Map<String, Object> extra(Object... kv) {
        LinkedHashMap<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    // ---------------- 活动清单 ----------------

    public Map<String, Object> activitiesList(Map<String, Object> state) {
        List<Object> open = new ArrayList<Object>();
        List<Object> list = Values.asList(state.get("activityList"));
        if (list != null) {
            for (Object o : list) {
                Map<String, Object> a = Values.asMap(o);
                if (a != null && !Values.truthy(a.get("done"))) open.add(a);
            }
        }
        return ok(state, extra("activities", open));
    }

    public Map<String, Object> activitiesCreate(Map<String, Object> state, Map<String, Object> body) {
        String title = Values.orEmptyString(body.get("title"));
        if (title.isEmpty()) throw new RuleException("活动标题不能为空");
        Object estimateRaw = body.containsKey("estimate") ? body.get("estimate") : Values.L(0);
        Object estimate = rules.validateEstimate(estimateRaw);
        Map<String, Object> activity = new LinkedHashMap<String, Object>();
        activity.put("id", rules.uid("a"));
        activity.put("title", title);
        activity.put("estimate", estimate);
        activity.put("deadline", Values.truthy(body.get("deadline")) ? body.get("deadline") : null);
        activity.put("unplanned", Boolean.valueOf(Values.truthy(body.get("unplanned"))));
        activity.put("done", Boolean.FALSE);
        activity.put("doneAt", null);
        activity.put("createdAt", rules.nowIso());
        activity.put("committedOn", null);
        List<Object> list = Values.asList(state.get("activityList"));
        if (list == null) {
            list = new ArrayList<Object>();
            state.put("activityList", list);
        }
        list.add(activity);
        return ok(state, extra("activity", activity, "warnings", activityWarnings(activity)));
    }

    public Map<String, Object> activitiesUpdate(Map<String, Object> state, String id, Map<String, Object> body) {
        Map<String, Object> activity = findActivity(state, id);
        if (activity == null) throw new RuleException("活动不存在");
        if (body.containsKey("title")) {
            String title = Values.orEmptyString(body.get("title"));
            if (title.isEmpty()) throw new RuleException("活动标题不能为空");
            activity.put("title", title);
        }
        if (body.containsKey("estimate")) {
            activity.put("estimate", rules.validateEstimate(body.get("estimate")));
        }
        if (body.containsKey("deadline")) {
            activity.put("deadline", Values.truthy(body.get("deadline")) ? body.get("deadline") : null);
        }
        if (body.containsKey("unplanned")) {
            activity.put("unplanned", Boolean.valueOf(Values.truthy(body.get("unplanned"))));
        }
        Map<String, Object> entry = rules.findCommitted(state, activity.get("id") instanceof String ? (String) activity.get("id") : null);
        if (entry != null) {
            entry.put("title", activity.get("title"));
            if (body.containsKey("estimate")) {
                List<Object> slots = Values.asList(entry.get("slots"));
                long filled = 0;
                for (Object so : slots) {
                    Map<String, Object> s = Values.asMap(so);
                    if (s != null && Rules.KIND_BOX.equals(s.get("kind")) && Values.truthy(s.get("filled"))) filled++;
                }
                if (Values.num(activity.get("estimate")) < filled) {
                    throw new RuleException("预估不能小于已完成的番茄钟数（" + filled + "）");
                }
                List<Object> rest = new ArrayList<Object>();
                if (slots != null) {
                    for (Object so : slots) {
                        Map<String, Object> s = Values.asMap(so);
                        if (s != null && !Rules.KIND_BOX.equals(s.get("kind"))) rest.add(s);
                    }
                }
                List<Object> newBoxes = new ArrayList<Object>();
                int estimate = (int) Values.lng(activity, "estimate", 0);
                for (int i = 0; i < estimate; i++) {
                    Map<String, Object> box = new LinkedHashMap<String, Object>();
                    box.put("kind", Rules.KIND_BOX);
                    box.put("filled", Boolean.valueOf(i < filled));
                    newBoxes.add(box);
                }
                newBoxes.addAll(rest);
                entry.put("slots", newBoxes);
            }
        }
        return ok(state, extra("activity", activity, "warnings", activityWarnings(activity)));
    }

    public Map<String, Object> activitiesRemove(Map<String, Object> state, String id) {
        List<Object> list = Values.asList(state.get("activityList"));
        int idx = -1;
        if (list != null) {
            for (int i = 0; i < list.size(); i++) {
                Map<String, Object> a = Values.asMap(list.get(i));
                if (a != null && id != null && id.equals(a.get("id"))) {
                    idx = i;
                    break;
                }
            }
        }
        if (idx == -1) throw new RuleException("活动不存在");
        Map<String, Object> removed = Values.asMap(list.remove(idx));
        Map<String, Object> today = Values.asMap(state.get("today"));
        if (today != null) {
            List<Object> committed = Values.asList(today.get("committed"));
            if (committed != null) {
                List<Object> kept = new ArrayList<Object>();
                for (Object o : committed) {
                    Map<String, Object> e = Values.asMap(o);
                    if (e != null && id.equals(e.get("activityId"))) continue;
                    kept.add(o);
                }
                today.put("committed", kept);
            }
            if (id != null && id.equals(today.get("currentActivityId"))) today.put("currentActivityId", null);
        }
        return ok(state, extra("removed", removed == null ? null : removed.get("id")));
    }

    private static List<Object> activityWarnings(Map<String, Object> activity) {
        List<Object> out = new ArrayList<Object>();
        double estimate = Values.num(activity.get("estimate"));
        if (estimate > 7) {
            out.add("预估 " + Values.numberString(Values.D(estimate)) + " 个番茄钟已超过 7 个，建议拆分成多个活动（太复杂则预估不准）。");
        }
        return out;
    }

    private static Map<String, Object> findActivity(Map<String, Object> state, String id) {
        List<Object> list = Values.asList(state.get("activityList"));
        if (list == null || id == null) return null;
        for (Object o : list) {
            Map<String, Object> a = Values.asMap(o);
            if (a != null && id.equals(a.get("id"))) return a;
        }
        return null;
    }

    // ---------------- 今日待办 ----------------

    public Map<String, Object> todayCommit(Map<String, Object> state, Map<String, Object> body) {
        Object rawIds = body.get("activityIds");
        List<String> ids = new ArrayList<String>();
        if (rawIds instanceof List) {
            for (Object o : (List<?>) rawIds) ids.add(Values.jsString(o));
        }
        if (ids.isEmpty()) throw new RuleException("请至少选择一个活动");
        List<Object> committed = rules.commitActivities(state, ids);
        List<Object> warnings = new ArrayList<Object>();
        long total = 0;
        long[] reserved = new long[committed.size()];
        for (int i = 0; i < committed.size(); i++) {
            Map<String, Object> e = Values.asMap(committed.get(i));
            reserved[i] = (e == null) ? 0 : Rules.reservedSlots(e);
            total += reserved[i];
        }
        Map<String, Object> settings = Values.asMap(state.get("settings"));
        double pMin = (settings == null) ? 0 : Values.num(settings.get("pomodoroMinutes"));
        double flow = (Double.isNaN(pMin) || pMin == 0) ? 0 : stats.dailyFlow(state);
        if (flow > 0 && total > flow) {
            warnings.add("今日承诺共 " + total + " 个番茄钟，超过你近 6 个已完成自然日的日均产能（"
                    + Values.numberString(Values.D(flow)) + " 个），建议精简一些。");
        }
        for (int i = 0; i < committed.size(); i++) {
            if (reserved[i] > 7) {
                Map<String, Object> e = Values.asMap(committed.get(i));
                String title = e == null ? "" : Values.str(e, "title", "");
                warnings.add("「" + title + "」预估超过 7 个番茄钟，建议拆分。");
            }
        }
        return ok(state, extra("warnings", warnings));
    }

    public Map<String, Object> todayPick(Map<String, Object> state, Map<String, Object> body) {
        Object raw = body.get("activityId");
        String activityId = (raw instanceof String) ? (String) raw : null;
        Map<String, Object> entry = rules.findCommitted(state, activityId);
        if (entry == null) throw new RuleException("该活动不在今日待办中");
        rules.pickActivity(state, activityId);
        return ok(state, null);
    }

    public Map<String, Object> todayMark(Map<String, Object> state, Map<String, Object> body) {
        Map<String, Object> mark = rules.markInterruption(state, body);
        return ok(state, extra("mark", mark));
    }

    public Map<String, Object> todaySlot(Map<String, Object> state, Map<String, Object> body) {
        Object raw = body.get("activityId");
        String activityId = (raw instanceof String) ? (String) raw : null;
        Map<String, Object> entry = rules.findCommitted(state, activityId);
        if (entry == null) throw new RuleException("该活动不在今日待办中");
        if (body.containsKey("reestimateCount")) {
            Map<String, Object> res = rules.applyReestimate(state, activityId, body.get("reestimateCount"));
            return ok(state, extra("reestimated", res.get("added"), "kind", res.get("kind"), "entry", res.get("entry")));
        }
        Map<String, Object> res = rules.drawX(state, activityId);
        return ok(state, extra("drawn", res.get("drawn"), "entry", res.get("entry")));
    }

    public Map<String, Object> todayFinish(Map<String, Object> state, Map<String, Object> body) {
        Object raw = body.get("activityId");
        String activityId = (raw instanceof String) ? (String) raw : null;
        Map<String, Object> entry = rules.finishActivity(state, activityId);
        return ok(state, extra("entry", entry));
    }

    public Map<String, Object> todayUndoFinish(Map<String, Object> state, Map<String, Object> body) {
        Object raw = body.get("activityId");
        String activityId = (raw instanceof String) ? (String) raw : null;
        Map<String, Object> entry = rules.undoFinish(state, activityId);
        return ok(state, extra("entry", entry));
    }

    /**
     * GET /api/today/day?date=YYYY-MM-DD：取某一天的承诺明细与聚合量（只读）。
     * 今天取活数据（today.committed），历史取 dayArchive 里的快照，未来没有归档即为空。
     */
    public Map<String, Object> todayDay(Map<String, Object> state, String date) {
        String day = (date == null || date.trim().isEmpty()) ? rules.localDate() : date.trim();
        boolean isToday = day.equals(rules.localDate());
        List<Object> committed;
        long pomodoros;
        long estimateError;
        long reestimates;
        if (isToday) {
            Map<String, Object> todayMap = Values.asMap(state.get("today"));
            List<Object> live = (todayMap == null) ? null : Values.asList(todayMap.get("committed"));
            committed = rules.snapshotCommitted(state, live, day);
            pomodoros = Values.lng(todayMap, "pomodorosCompleted", 0);
            estimateError = Rules.computeEstimateError(live);
            reestimates = Rules.countReestimates(live);
        } else {
            committed = Rules.archivedCommitted(state, day);
            Map<String, Object> record = rules.recordFor(state, day);
            pomodoros = (record == null) ? 0 : Values.lng(record, "pomodoros", 0);
            estimateError = (record == null) ? 0 : Values.lng(record, "estimateError", 0);
            reestimates = (record == null) ? 0 : Values.lng(record, "reestimates", 0);
        }
        return ok(state, extra("date", day,
                "committed", committed,
                "isToday", Boolean.valueOf(isToday),
                "pomodoros", Values.L(pomodoros),
                "estimateError", Values.L(estimateError),
                "reestimates", Values.L(reestimates)));
    }

    /** 老状态升级：补一个空的按天归档容器（本地扩展字段，不参与同步）。 */
    private static void ensureDayArchive(Map<String, Object> state) {
        if (state == null) return;
        if (!(state.get(Rules.KEY_DAY_ARCHIVE) instanceof Map)) {
            state.put(Rules.KEY_DAY_ARCHIVE, new LinkedHashMap<String, Object>());
        }
    }

    /** 取查询串参数（?date=2026-12-29）。 */
    private static String queryValue(String path, String key) {
        if (path == null) return null;
        int mark = path.indexOf('?');
        if (mark < 0) return null;
        String query = path.substring(mark + 1);
        String[] pairs = query.split("&");
        for (String pair : pairs) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            if (key.equals(pair.substring(0, eq))) return pair.substring(eq + 1);
        }
        return null;
    }

    // ---------------- 计时器 ----------------

    public Map<String, Object> timerStart(Map<String, Object> state, Map<String, Object> body) {
        timer.startTimer(state, body);
        return ok(state, extra("timer", timer.timerState(state)));
    }

    public Map<String, Object> timerPause(Map<String, Object> state) {
        timer.pauseTimer(state);
        return ok(state, extra("timer", timer.timerState(state)));
    }

    public Map<String, Object> timerResume(Map<String, Object> state) {
        timer.resumeTimer(state);
        return ok(state, extra("timer", timer.timerState(state)));
    }

    public Map<String, Object> timerStop(Map<String, Object> state) {
        timer.stopTimer(state);
        return ok(state, extra("timer", timer.timerState(state)));
    }

    public Map<String, Object> timerAck(Map<String, Object> state) {
        timer.ackTimer(state);
        return ok(state, extra("timer", timer.timerState(state)));
    }

    public Map<String, Object> timerState(Map<String, Object> state) {
        timer.settleIfDue(state);
        return ok(state, extra("timer", timer.timerState(state)));
    }

    // ---------------- 记录与统计 ----------------

    public Map<String, Object> recordsList(Map<String, Object> state) {
        List<Object> rawRecords = Values.asList(state.get("records"));
        List<Object> sorted = (rawRecords == null) ? new ArrayList<Object>() : new ArrayList<Object>(rawRecords);
        Collections.sort(sorted, new Comparator<Object>() {
            @Override
            public int compare(Object o1, Object o2) {
                Map<String, Object> a = Values.asMap(o1);
                Map<String, Object> b = Values.asMap(o2);
                String da = (a != null && a.get("date") instanceof String) ? (String) a.get("date") : "";
                String db = (b != null && b.get("date") instanceof String) ? (String) b.get("date") : "";
                if (da.compareTo(db) < 0) return 1;
                if (da.compareTo(db) > 0) return -1;
                return 0;
            }
        });
        String today = rules.localDate();
        Map<String, Object> todayRecord = rules.recordFor(state, today);
        Map<String, Object> todayMap = Values.asMap(state.get("today"));
        Map<String, Object> todayRow = new LinkedHashMap<String, Object>();
        todayRow.put("date", today);
        todayRow.put("pomodoros", Values.L(todayMap == null ? 0 : Values.lng(todayMap, "pomodorosCompleted", 0)));
        todayRow.put("estimateError", Values.L(Rules.computeEstimateError(todayMap == null ? null : Values.asList(todayMap.get("committed")))));
        todayRow.put("reestimates", Values.L(Rules.countReestimates(todayMap == null ? null : Values.asList(todayMap.get("committed")))));
        todayRow.put("reviewed", Boolean.valueOf(todayRecord != null && Values.truthy(todayRecord.get("reviewed"))));
        Object stages = (todayRecord == null) ? null : todayRecord.get("stages");
        if (!(stages instanceof Map)) stages = defaultStages();
        todayRow.put("stages", stages);
        todayRow.put("live", Boolean.TRUE);
        return ok(state, extra("records", sorted, "today", todayRow));
    }

    private static Map<String, Object> defaultStages() {
        Map<String, Object> stages = new LinkedHashMap<String, Object>();
        stages.put("tracked", Boolean.FALSE);
        stages.put("recorded", Boolean.FALSE);
        stages.put("processed", Boolean.FALSE);
        stages.put("visualized", Boolean.FALSE);
        return stages;
    }

    public Map<String, Object> review(Map<String, Object> state, Map<String, Object> body) {
        Object rawDate = body.get("date");
        String date = Values.truthy(rawDate) ? Values.jsString(rawDate) : rules.localDate();
        Object rawStage = body.get("stage");
        String stage = Values.truthy(rawStage) ? Values.jsString(rawStage) : "recorded";
        boolean validStage = false;
        for (String s : REVIEW_ORDER) {
            if (s.equals(stage)) {
                validStage = true;
                break;
            }
        }
        if (!validStage) throw new RuleException("未知的回顾阶段：" + stage);
        Map<String, Object> existing = rules.recordFor(state, date);
        Map<String, Object> record = (existing != null) ? existing : rules.newRecord(date);
        if (date.equals(rules.localDate())) {
            Map<String, Object> todayMap = Values.asMap(state.get("today"));
            record.put("pomodoros", Values.L(todayMap == null ? 0 : Values.lng(todayMap, "pomodorosCompleted", 0)));
            record.put("estimateError", Values.L(Rules.computeEstimateError(todayMap == null ? null : Values.asList(todayMap.get("committed")))));
            record.put("reestimates", Values.L(Rules.countReestimates(todayMap == null ? null : Values.asList(todayMap.get("committed")))));
        }
        Object stagesObj = record.get("stages");
        if (!(stagesObj instanceof Map)) {
            stagesObj = defaultStages();
            record.put("stages", stagesObj);
        }
        Values.asMap(stagesObj).put(stage, Boolean.TRUE);
        if ("visualized".equals(stage)) record.put("reviewed", Boolean.TRUE);
        rules.upsertRecord(state, record);
        return ok(state, extra("review", buildReview(state, record)));
    }

    private Map<String, Object> buildReview(Map<String, Object> state, Map<String, Object> record) {
        Map<String, Object> s = stats.buildStats(state);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("date", record.get("date"));
        out.put("pomodoros", record.get("pomodoros"));
        out.put("estimateError", record.get("estimateError"));
        out.put("reestimates", record.get("reestimates"));
        out.put("stages", record.get("stages"));
        out.put("reviewed", record.get("reviewed"));
        out.put("stats", s);
        out.put("notes", reviewNotes(record, s));
        return out;
    }

    private static List<Object> reviewNotes(Map<String, Object> record, Map<String, Object> s) {
        List<Object> notes = new ArrayList<Object>();
        double err = Values.num(record.get("estimateError") == null ? Values.L(0) : record.get("estimateError"));
        if (err > 0) {
            notes.add("总体高估 " + Values.numberString(Values.D(err)) + " 个番茄钟：可以适当压低预估。");
        } else if (err < 0) {
            notes.add("总体低估 " + Values.numberString(Values.D(Math.abs(err))) + " 个番茄钟：预估偏乐观，考虑上调或拆分活动。");
        } else {
            notes.add("预估误差为 0：估计与实际刚好吻合。");
        }
        Object reObj = record.get("reestimates");
        if (Values.truthy(reObj)) {
            notes.add("有 " + Values.jsString(reObj) + " 条活动发生过重估：反复低估说明活动太复杂。");
        } else {
            notes.add("没有重估：预估一次到位。");
        }
        Map<String, Object> rope = Values.asMap(s.get("drumBufferRope"));
        String status = rope == null ? "balanced" : Values.str(rope, "status", "balanced");
        String buffer = rope == null ? "0" : Values.jsString(rope.get("buffer"));
        long target = rope == null ? 0 : Values.jsRound(Values.dbl(rope, "target", 0));
        if ("surplus".equals(status)) {
            notes.add("缓冲区过剩（" + buffer + " > 目标 " + target + "）：清单里选项太多，容易挑花眼。");
        } else if ("scarce".equals(status)) {
            notes.add("缓冲区萧条（" + buffer + " < 目标 " + target + "）：清单太空，可以再补充一些活动。");
        } else {
            notes.add("缓冲区与目标相当（" + buffer + " ≈ " + target + "），节奏健康。");
        }
        return notes;
    }

    public Map<String, Object> statsOnly(Map<String, Object> state) {
        return ok(state, extra("stats", stats.buildStats(state)));
    }

    // ---------------- 设置 ----------------

    public Map<String, Object> settingsGet(Map<String, Object> state) {
        return ok(state, extra("settings", state.get("settings")));
    }

    public Map<String, Object> settingsUpdate(Map<String, Object> state, Map<String, Object> body) {
        Map<String, Object> s = Values.asMap(state.get("settings"));
        if (s == null) {
            s = Rules.defaultSettings();
            state.put("settings", s);
        }
        for (String key : SETTING_KEYS) {
            if (body.containsKey(key)) {
                s.put(key, validateSettingValue(key, body.get(key)));
            }
        }
        return ok(state, extra("settings", s));
    }

    public static Object validateSettingValue(String key, Object raw) {
        if ("userName".equals(key)) {
            String s = Values.jsString(raw);
            return s.length() > 40 ? s.substring(0, 40) : s;
        }
        if ("pomodoroMinutes".equals(key)) return intInRange(raw, 1, 180, "番茄钟长度");
        if ("shortBreakMinutes".equals(key)) return intInRange(raw, 1, 60, "短休息长度");
        if ("longBreakMinutes".equals(key)) return intInRange(raw, 1, 120, "长休息长度");
        if ("longBreakEvery".equals(key)) return intInRange(raw, 1, 12, "长休息间隔");
        if ("bufferDays".equals(key)) return intInRange(raw, 1, 90, "缓冲区天数");
        if ("soundEnabled".equals(key)) return Boolean.valueOf(Values.truthy(raw));
        throw new RuleException("未知的设置项：" + key);
    }

    private static Object intInRange(Object raw, int min, int max, String label) {
        double n = Values.num(raw);
        if (Double.isNaN(n) || Double.isInfinite(n) || n != Math.floor(n) || n < min || n > max) {
            throw new RuleException(label + "必须是 " + min + "~" + max + " 的整数");
        }
        return Values.L((long) n);
    }

    public Map<String, Object> settingsImport(Map<String, Object> state, Map<String, Object> body) {
        Object incomingObj = body.get("state");
        Map<String, Object> incoming = Values.asMap(incomingObj);
        if (incoming == null || !(incoming.get("activityList") instanceof List)) {
            throw new RuleException("导入的数据格式不正确");
        }
        Map<String, Object> fresh = rules.createInitialState();
        fresh.putAll(incoming);
        fresh.put("version", Values.L(1));
        rules.ensureCurrentDay(fresh);
        state.clear();
        state.putAll(fresh);
        return ok(state, extra("imported", Boolean.TRUE));
    }
}
