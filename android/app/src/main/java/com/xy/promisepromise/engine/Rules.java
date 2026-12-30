package com.xy.promisepromise.engine;

import com.xy.promisepromise.model.ActivityItem;
import com.xy.promisepromise.model.CommittedEntry;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TimeZone;

/** 领域规则层（SPEC §7 R1~R15，双端共享 fixtures/golden 契约）。 */
public final class Rules {

    public static final String KIND_BOX = "box";
    public static final String KIND_CIRCLE = "circle";
    public static final String KIND_TRIANGLE = "triangle";

    /** 按天归档的承诺明细在状态里的键（本机扩展字段，不参与对等同步）。 */
    public static final String KEY_DAY_ARCHIVE = "dayArchive";

    /** 承诺明细的分类标记。 */
    public static final String CAT_UNPLANNED = "unplanned";
    public static final String CAT_TODAY = "today";
    public static final String CAT_PLANNED = "planned";
    public static final String CAT_ANYTIME = "anytime";

    private final Clock clock;
    private final Random random = new Random();

    public Rules(Clock clock) {
        this.clock = clock;
    }

    public long nowMs() {
        return clock.nowMs();
    }

    public String nowIso() {
        return isoFromMs(clock.nowMs());
    }

    public static String isoFromMs(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(ms));
    }

    public static long parseIso(String iso) {
        if (iso == null || iso.isEmpty()) return 0L;
        String[] patterns = {"yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'"};
        for (String p : patterns) {
            try {
                SimpleDateFormat f = new SimpleDateFormat(p, Locale.US);
                f.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date d = f.parse(iso);
                if (d != null) return d.getTime();
            } catch (ParseException ignored) {
                // 试下一个格式
            }
        }
        return 0L;
    }

    /** 本地自然日 YYYY-MM-DD（与 JS new Date() 本地时区口径一致）。 */
    public String localDate() {
        return localDate(clock.nowMs());
    }

    public static String localDate(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        return f.format(new Date(ms));
    }

    public String uid(String prefix) {
        StringBuilder sb = new StringBuilder();
        sb.append(prefix).append('_').append(Long.toString(clock.nowMs(), 36));
        String chars = "0123456789abcdefghijklmnopqrstuvwxyz";
        for (int i = 0; i < 5; i++) {
            sb.append(chars.charAt(random.nextInt(chars.length())));
        }
        return sb.toString();
    }

    public static Map<String, Object> defaultSettings() {
        Map<String, Object> s = new LinkedHashMap<String, Object>();
        s.put("userName", "");
        s.put("pomodoroMinutes", Values.L(25));
        s.put("shortBreakMinutes", Values.L(5));
        s.put("longBreakMinutes", Values.L(20));
        s.put("longBreakEvery", Values.L(4));
        s.put("bufferDays", Values.L(10));
        s.put("soundEnabled", Boolean.TRUE);
        return s;
    }

    public Map<String, Object> newToday(String date) {
        Map<String, Object> t = new LinkedHashMap<String, Object>();
        t.put("date", date);
        t.put("committed", new ArrayList<Object>());
        t.put("unplannedUrgent", new ArrayList<Object>());
        t.put("currentActivityId", null);
        t.put("pomodorosCompleted", Values.L(0));
        t.put("pomodorosByMinutes", new LinkedHashMap<String, Object>());
        return t;
    }

    public Map<String, Object> newTimer() {
        Map<String, Object> t = new LinkedHashMap<String, Object>();
        t.put("status", "idle");
        t.put("kind", "focus");
        t.put("minutes", Values.L(25));
        t.put("activityId", null);
        t.put("startedAt", null);
        t.put("endsAt", null);
        t.put("remainingSeconds", Values.L(0));
        t.put("voidedCount", Values.L(0));
        t.put("settled", null);
        t.put("ringing", Boolean.FALSE);
        return t;
    }

    public Map<String, Object> createInitialState() {
        Map<String, Object> state = new LinkedHashMap<String, Object>();
        state.put("version", Values.L(1));
        state.put("settings", defaultSettings());
        state.put("activityList", new ArrayList<Object>());
        state.put("today", newToday(localDate()));
        state.put("records", new ArrayList<Object>());
        state.put("timer", newTimer());
        return state;
    }

    /** R5：预估只能是整数个番茄钟；<1 记 0；>7 由 UI 强提示拆分。 */
    public Object validateEstimate(Object raw) {
        double value;
        if (raw instanceof Number) {
            value = ((Number) raw).doubleValue();
        } else {
            String s = (raw == null) ? "" : Values.jsString(raw).trim();
            value = Values.numFromString(s);
        }
        if (!isFinite(value)) throw new RuleException("预估番茄数必须是数字");
        if (value != Math.floor(value)) throw new RuleException("预估番茄数必须是整数个番茄钟，不能用小数");
        if (value < 0) throw new RuleException("预估番茄数不能小于 0");
        if (value > 99) throw new RuleException("预估番茄数过大，请拆分活动（上限 99）");
        return Values.L((long) value);
    }

    private static boolean isFinite(double d) {
        return !Double.isNaN(d) && !Double.isInfinite(d);
    }

    public List<Object> buildSlots(long estimate) {
        List<Object> slots = new ArrayList<Object>();
        for (long i = 0; i < estimate; i++) {
            Map<String, Object> slot = new LinkedHashMap<String, Object>();
            slot.put("kind", KIND_BOX);
            slot.put("filled", Boolean.FALSE);
            slots.add(slot);
        }
        return slots;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> findCommitted(Map<String, Object> state, String activityId) {
        if (activityId == null) return null;
        Map<String, Object> today = Values.asMap(state.get("today"));
        if (today == null) return null;
        List<Object> committed = Values.asList(today.get("committed"));
        if (committed == null) return null;
        for (Object o : committed) {
            Map<String, Object> e = Values.asMap(o);
            if (e != null && activityId.equals(e.get("activityId"))) return e;
        }
        return null;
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

    /** R10 承诺制：从活动清单挑选今日待办（合并语义，保留已有进度）。 */
    public List<Object> commitActivities(Map<String, Object> state, List<String> activityIds) {
        if (activityIds == null || activityIds.isEmpty()) throw new RuleException("请先选择要承诺的活动");
        Map<String, Object> today = Values.asMap(state.get("today"));
        List<Object> existingCommitted = Values.asList(today.get("committed"));
        if (existingCommitted == null) existingCommitted = new ArrayList<Object>();
        List<Object> next = new ArrayList<Object>();
        for (String id : activityIds) {
            Map<String, Object> activity = findActivity(state, id);
            if (activity == null) throw new RuleException("活动不存在：" + id);
            if (Values.truthy(activity.get("done"))) continue;
            Map<String, Object> existing = null;
            for (Object o : existingCommitted) {
                Map<String, Object> e = Values.asMap(o);
                if (e != null && id.equals(e.get("activityId"))) {
                    existing = e;
                    break;
                }
            }
            if (existing != null) {
                next.add(existing);
                continue;
            }
            long estimate = Values.lng(activity, "estimate", 0);
            Map<String, Object> entry = new LinkedHashMap<String, Object>();
            entry.put("activityId", activity.get("id"));
            entry.put("title", activity.get("title"));
            entry.put("slots", buildSlots(estimate));
            entry.put("completed", Boolean.FALSE);
            entry.put("used", Values.L(0));
            entry.put("internalMarks", new ArrayList<Object>());
            entry.put("externalMarks", new ArrayList<Object>());
            entry.put("reestimateLevel", Values.L(0));
            entry.put("pendingReestimate", null);
            entry.put("needsSplit", Boolean.FALSE);
            next.add(entry);
            activity.put("committedOn", today.get("date"));
        }
        for (Object o : existingCommitted) {
            Map<String, Object> e = Values.asMap(o);
            if (e == null) continue;
            boolean found = false;
            for (Object n : next) {
                Map<String, Object> ne = Values.asMap(n);
                if (ne != null && String.valueOf(e.get("activityId")).equals(String.valueOf(ne.get("activityId")))) {
                    found = true;
                    break;
                }
            }
            if (!found) next.add(e);
        }
        today.put("committed", next);
        return next;
    }

    /** R14/R2：选中即唯一当前活动；计时进行中（含暂停）不可切换。 */
    public Map<String, Object> pickActivity(Map<String, Object> state, String activityId) {
        Map<String, Object> entry = findCommitted(state, activityId);
        if (entry == null) throw new RuleException("该活动不在今日待办中");
        if (Values.truthy(entry.get("completed"))) throw new RuleException("该活动已完成");
        Map<String, Object> t = Values.asMap(state.get("timer"));
        String status = (t == null) ? "" : Values.str(t, "status", "idle");
        if ("running".equals(status) || "paused".equals(status)) {
            throw new RuleException("番茄钟进行中，不能切换当前活动（等响铃后再切换）");
        }
        Map<String, Object> today = Values.asMap(state.get("today"));
        today.put("currentActivityId", activityId);
        return entry;
    }

    /** R7/R8/R9：中断记撇号/减号；不打断计时。 */
    public Map<String, Object> markInterruption(Map<String, Object> state, Map<String, Object> payload) {
        Map<String, Object> p = (payload == null) ? new LinkedHashMap<String, Object>() : payload;
        String type = "external".equals(p.get("type")) ? "external" : "internal";
        String title = Values.orEmptyString(p.get("title"));
        if (title.isEmpty()) throw new RuleException("中断事项标题不能为空");
        String place = "list".equals(p.get("place")) ? "list" : "today";
        String at = nowIso();
        Map<String, Object> mark = new LinkedHashMap<String, Object>();
        mark.put("id", uid("m"));
        mark.put("at", at);
        mark.put("title", title);

        Map<String, Object> today = Values.asMap(state.get("today"));
        Object cur = today.get("currentActivityId");
        Map<String, Object> entry = (cur instanceof String) ? findCommitted(state, (String) cur) : null;
        if (entry != null) {
            String key = "internal".equals(type) ? "internalMarks" : "externalMarks";
            List<Object> marks = Values.asList(entry.get(key));
            if (marks == null) {
                marks = new ArrayList<Object>();
                entry.put(key, marks);
            }
            marks.add(mark);
        }
        if ("today".equals(place)) {
            List<Object> urgent = Values.asList(today.get("unplannedUrgent"));
            if (urgent == null) {
                urgent = new ArrayList<Object>();
                today.put("unplannedUrgent", urgent);
            }
            Map<String, Object> u = new LinkedHashMap<String, Object>();
            u.put("id", uid("u"));
            u.put("title", title);
            u.put("from", type);
            u.put("at", mark.get("at"));
            u.put("done", Boolean.FALSE);
            urgent.add(u);
        } else {
            List<Object> list = Values.asList(state.get("activityList"));
            if (list == null) {
                list = new ArrayList<Object>();
                state.put("activityList", list);
            }
            Map<String, Object> a = new LinkedHashMap<String, Object>();
            a.put("id", uid("a"));
            a.put("title", title);
            a.put("estimate", Values.L(0));
            Object deadline = p.get("deadline");
            a.put("deadline", Values.truthy(deadline) ? deadline : null);
            a.put("unplanned", Boolean.TRUE);
            a.put("done", Boolean.FALSE);
            a.put("doneAt", null);
            a.put("createdAt", mark.get("at"));
            a.put("committedOn", null);
            list.add(a);
        }
        return mark;
    }

    /** 活动完成：划掉今日待办条目，并在活动清单标记 done 归档。 */
    public Map<String, Object> finishActivity(Map<String, Object> state, String activityId) {
        Map<String, Object> entry = findCommitted(state, activityId);
        Map<String, Object> activity = findActivity(state, activityId);
        if (entry == null && activity == null) throw new RuleException("活动不存在");
        if (entry != null) {
            entry.put("completed", Boolean.TRUE);
            entry.put("pendingReestimate", null);
        }
        if (activity != null) {
            activity.put("done", Boolean.TRUE);
            activity.put("doneAt", nowIso());
            activity.put("committedOn", null);
        }
        Map<String, Object> today = Values.asMap(state.get("today"));
        if (activityId != null && activityId.equals(today.get("currentActivityId"))) {
            today.put("currentActivityId", null);
        }
        return entry;
    }

    public Map<String, Object> undoFinish(Map<String, Object> state, String activityId) {
        Map<String, Object> entry = findCommitted(state, activityId);
        Map<String, Object> activity = findActivity(state, activityId);
        if (entry == null && activity == null) throw new RuleException("活动不存在");
        if (entry != null) entry.put("completed", Boolean.FALSE);
        if (activity != null) {
            activity.put("done", Boolean.FALSE);
            activity.put("doneAt", null);
        }
        return entry;
    }

    /* ---------------- slots / 重估序列（R6） ---------------- */

    private static boolean emptySlotsLeft(Map<String, Object> entry) {
        List<Object> slots = Values.asList(entry.get("slots"));
        for (Object o : slots) {
            Map<String, Object> s = Values.asMap(o);
            if (s != null && !Values.truthy(s.get("filled"))) return true;
        }
        return false;
    }

    public static long consumedSlots(Map<String, Object> entry) {
        long n = 0;
        List<Object> slots = Values.asList(entry.get("slots"));
        if (slots != null) {
            for (Object o : slots) {
                Map<String, Object> s = Values.asMap(o);
                if (s != null && Values.truthy(s.get("filled"))) n++;
            }
        }
        return n;
    }

    public static long reservedSlots(Map<String, Object> entry) {
        long n = 0;
        List<Object> slots = Values.asList(entry.get("slots"));
        if (slots != null) {
            for (Object o : slots) {
                Map<String, Object> s = Values.asMap(o);
                if (s != null && KIND_BOX.equals(s.get("kind"))) n++;
            }
        }
        return n;
    }

    private static String nextTier(long level) {
        if (level == 0) return KIND_CIRCLE;
        if (level == 1) return KIND_TRIANGLE;
        return null;
    }

    private static void markNeedsReestimate(Map<String, Object> entry) {
        if (Values.truthy(entry.get("completed"))) return;
        long level = Values.lng(entry, "reestimateLevel", 0);
        if (level >= 2) {
            entry.put("needsSplit", Boolean.TRUE);
            return;
        }
        String target = nextTier(level);
        if (target == null) {
            entry.put("needsSplit", Boolean.TRUE);
            return;
        }
        Map<String, Object> pending = new LinkedHashMap<String, Object>();
        pending.put("next", target);
        pending.put("count", Values.L(1));
        entry.put("pendingReestimate", pending);
        entry.put("reestimateLevel", Values.L(KIND_CIRCLE.equals(target) ? 1 : 2));
    }

    public Map<String, Object> drawX(Map<String, Object> state, String activityId) {
        Map<String, Object> entry = findCommitted(state, activityId);
        if (entry == null) throw new RuleException("该活动不在今日待办中");
        if (Values.truthy(entry.get("completed"))) throw new RuleException("该活动已完成");
        List<Object> slots = Values.asList(entry.get("slots"));
        int idx = -1;
        for (int i = 0; i < slots.size(); i++) {
            Map<String, Object> s = Values.asMap(slots.get(i));
            if (s != null && !Values.truthy(s.get("filled"))) {
                idx = i;
                break;
            }
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (idx == -1) {
            entry.put("pendingFill", Boolean.TRUE);
            markNeedsReestimate(entry);
            out.put("drawn", Boolean.FALSE);
            out.put("entry", entry);
            return out;
        }
        Map<String, Object> old = Values.asMap(slots.get(idx));
        Map<String, Object> filled = new LinkedHashMap<String, Object>();
        filled.put("kind", old.get("kind"));
        filled.put("filled", Boolean.TRUE);
        slots.set(idx, filled);
        entry.put("used", Values.L(consumedSlots(entry)));
        if (!emptySlotsLeft(entry)) markNeedsReestimate(entry);
        out.put("drawn", Boolean.TRUE);
        out.put("entry", entry);
        return out;
    }

    public Map<String, Object> applyReestimate(Map<String, Object> state, String activityId, Object count) {
        Map<String, Object> entry = findCommitted(state, activityId);
        if (entry == null) throw new RuleException("该活动不在今日待办中");
        double n = Values.num(count);
        if (Double.isNaN(n) || Double.isInfinite(n) || n != Math.floor(n) || n < 1) {
            throw new RuleException("二次预估的数目必须是 >= 1 的整数");
        }
        Map<String, Object> pending = Values.asMap(entry.get("pendingReestimate"));
        String target;
        if (pending != null) {
            String next = Values.strOrNull(pending, "next");
            target = next;
        } else {
            target = nextTier(Values.lng(entry, "reestimateLevel", 0));
        }
        if (target == null) throw new RuleException("三次预估已用尽，请把活动拆开");
        long cap = Math.min((long) n, 99L);
        List<Object> slots = Values.asList(entry.get("slots"));
        for (long i = 0; i < cap; i++) {
            Map<String, Object> slot = new LinkedHashMap<String, Object>();
            slot.put("kind", target);
            slot.put("filled", Boolean.FALSE);
            slots.add(slot);
        }
        if (KIND_CIRCLE.equals(target)) {
            entry.put("reestimateLevel", Values.L(Math.max(Values.lng(entry, "reestimateLevel", 0), 1L)));
        } else {
            entry.put("reestimateLevel", Values.L(2));
        }
        entry.put("pendingReestimate", null);
        entry.put("needsSplit", Boolean.FALSE);
        if (Values.truthy(entry.get("pendingFill"))) {
            entry.put("pendingFill", Boolean.FALSE);
            int idx = -1;
            for (int i = 0; i < slots.size(); i++) {
                Map<String, Object> s = Values.asMap(slots.get(i));
                if (s != null && !Values.truthy(s.get("filled"))) {
                    idx = i;
                    break;
                }
            }
            if (idx != -1) {
                Map<String, Object> old = Values.asMap(slots.get(idx));
                Map<String, Object> filled = new LinkedHashMap<String, Object>();
                filled.put("kind", old.get("kind"));
                filled.put("filled", Boolean.TRUE);
                slots.set(idx, filled);
            }
            entry.put("used", Values.L(consumedSlots(entry)));
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("entry", entry);
        out.put("added", Values.L(cap));
        out.put("kind", target);
        return out;
    }

    /* ---------------- 记录与预估误差（R12） ---------------- */

    public static long computeEstimateError(List<Object> committed) {
        long sum = 0;
        if (committed != null) {
            for (Object o : committed) {
                Map<String, Object> entry = Values.asMap(o);
                if (entry == null || !Values.truthy(entry.get("completed"))) continue;
                sum += reservedSlots(entry) - consumedSlots(entry);
            }
        }
        return sum;
    }

    public static long countReestimates(List<Object> committed) {
        long n = 0;
        if (committed != null) {
            for (Object o : committed) {
                Map<String, Object> entry = Values.asMap(o);
                if (entry == null) continue;
                List<Object> slots = Values.asList(entry.get("slots"));
                if (slots == null) continue;
                for (Object so : slots) {
                    Map<String, Object> s = Values.asMap(so);
                    if (s != null && !KIND_BOX.equals(s.get("kind"))) {
                        n++;
                        break;
                    }
                }
            }
        }
        return n;
    }

    public Map<String, Object> recordFor(Map<String, Object> state, String date) {
        List<Object> records = Values.asList(state == null ? null : state.get("records"));
        if (records == null) return null;
        for (Object o : records) {
            Map<String, Object> r = Values.asMap(o);
            if (r != null && date != null && date.equals(r.get("date"))) return r;
        }
        return null;
    }

    public Map<String, Object> newRecord(String date) {
        Map<String, Object> stages = new LinkedHashMap<String, Object>();
        stages.put("tracked", Boolean.FALSE);
        stages.put("recorded", Boolean.FALSE);
        stages.put("processed", Boolean.FALSE);
        stages.put("visualized", Boolean.FALSE);
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        r.put("date", date);
        r.put("pomodoros", Values.L(0));
        r.put("estimateError", Values.L(0));
        r.put("reestimates", Values.L(0));
        r.put("reviewed", Boolean.FALSE);
        r.put("stages", stages);
        return r;
    }

    public Map<String, Object> upsertRecord(Map<String, Object> state, Map<String, Object> record) {
        List<Object> list = Values.asList(state.get("records"));
        if (list == null) {
            list = new ArrayList<Object>();
            state.put("records", list);
        }
        int idx = -1;
        for (int i = 0; i < list.size(); i++) {
            Map<String, Object> r = Values.asMap(list.get(i));
            if (r != null && record.get("date").equals(r.get("date"))) {
                idx = i;
                break;
            }
        }
        if (idx >= 0) {
            Map<String, Object> merged = new LinkedHashMap<String, Object>(Values.asMap(list.get(idx)));
            merged.putAll(record);
            list.set(idx, merged);
            return merged;
        }
        list.add(record);
        return record;
    }

    /**
     * 按天归档当天的承诺明细（快照）。
     * 跨天时当天明细会随 today 一起被丢弃，先存一份只含渲染字段的快照，
     * 清单页切到历史日期时才有内容可展示。
     * 只有状态里已经存在 dayArchive 键时才写入：归档是本机扩展字段，
     * 共享 golden 夹具等其它来源的状态没有这个键，写进去会破坏与参考引擎一致的 state 形状。
     */
    public void archiveDay(Map<String, Object> state, String date) {
        if (state == null || date == null || date.isEmpty()) return;
        Map<String, Object> archive = Values.asMap(state.get(KEY_DAY_ARCHIVE));
        if (archive == null) return;
        Map<String, Object> today = Values.asMap(state.get("today"));
        List<Object> committed = (today == null) ? null : Values.asList(today.get("committed"));
        archive.put(date, snapshotCommitted(state, committed, date));
    }

    /**
     * 承诺明细快照：activityId / title / completed / used / reserved / category / deadline。
     * 只留渲染需要的字段，且每项都是新对象，不持有 today.committed 里的可变引用。
     */
    public List<Object> snapshotCommitted(Map<String, Object> state, List<Object> committed, String date) {
        List<Object> out = new ArrayList<Object>();
        if (committed == null) return out;
        for (Object o : committed) {
            Map<String, Object> entry = Values.asMap(o);
            if (entry == null) continue;
            String activityId = Values.str(entry, "activityId", "");
            Map<String, Object> activity = findActivity(state, activityId);
            boolean unplanned = (activity != null) && Values.truthy(activity.get("unplanned"));
            String deadline = (activity == null) ? null : Values.strOrNull(activity, "deadline");
            Map<String, Object> snap = new LinkedHashMap<String, Object>();
            snap.put("activityId", activityId);
            snap.put("title", Values.str(entry, "title", ""));
            snap.put("completed", Boolean.valueOf(Values.truthy(entry.get("completed"))));
            snap.put("used", Values.L(consumedSlots(entry)));
            snap.put("reserved", Values.L(reservedSlots(entry)));
            snap.put("category", categoryOf(unplanned, deadline, date));
            snap.put("deadline", deadline);
            out.add(snap);
        }
        return out;
    }

    /** 分类标记：计划外 → 当日（期限等于参照日）→ 计划（期限晚于参照日）→ 随时。 */
    public static String categoryOf(boolean unplanned, String deadline, String refDate) {
        if (unplanned) return CAT_UNPLANNED;
        if (deadline == null || deadline.trim().isEmpty()) return CAT_ANYTIME;
        if (refDate == null) return CAT_ANYTIME;
        String d = deadline.trim();
        if (d.equals(refDate)) return CAT_TODAY;
        if (d.compareTo(refDate) > 0) return CAT_PLANNED;
        return CAT_ANYTIME;
    }

    /** 取某日归档的承诺明细快照（没有归档时返回空列表）。 */
    public static List<Object> archivedCommitted(Map<String, Object> state, String date) {
        if (state == null || date == null) return new ArrayList<Object>();
        Map<String, Object> archive = Values.asMap(state.get(KEY_DAY_ARCHIVE));
        if (archive == null) return new ArrayList<Object>();
        List<Object> list = Values.asList(archive.get(date));
        return (list == null) ? new ArrayList<Object>() : list;
    }

    public Map<String, Object> finalizeDay(Map<String, Object> state) {
        Map<String, Object> day = Values.asMap(state.get("today"));
        archiveDay(state, Values.str(day, "date", ""));
        Map<String, Object> existing = recordFor(state, Values.str(day, "date", ""));
        Map<String, Object> record = (existing != null) ? existing : newRecord(Values.str(day, "date", ""));
        record.put("pomodoros", Values.L(Values.lng(day, "pomodorosCompleted", 0)));
        record.put("estimateError", Values.L(computeEstimateError(Values.asList(day.get("committed")))));
        record.put("reestimates", Values.L(countReestimates(Values.asList(day.get("committed")))));
        upsertRecord(state, record);
        return record;
    }

    public boolean ensureCurrentDay(Map<String, Object> state) {
        String today = localDate();
        Map<String, Object> todayMap = Values.asMap(state.get("today"));
        if (todayMap == null) {
            state.put("today", newToday(today));
            return true;
        }
        if (today.equals(todayMap.get("date"))) return false;
        finalizeDay(state);
        String prevDate = Values.str(todayMap, "date", "");
        state.put("today", newToday(today));
        Map<String, Object> timer = Values.asMap(state.get("timer"));
        if (timer != null) timer.put("voidedCount", Values.L(0));
        List<Object> activities = Values.asList(state.get("activityList"));
        if (activities != null) {
            for (Object o : activities) {
                Map<String, Object> a = Values.asMap(o);
                if (a != null && prevDate.equals(a.get("committedOn"))) a.put("committedOn", null);
            }
        }
        return true;
    }


    /* ---------------- 自动安排今天 ---------------- */

    /**
     * 自动安排今天要做的事（清单页「今天」板块的数据来源）。
     *
     * 口径：
     *   - 候选（今天要做）= 未完成 且（计划外 或 期限已到；期限早于今天的算逾期，仍归今天）；
     *   - 候选自动进入 today.committed：已有条目原样保留（slots / used / marks / completed 都不动），
     *     新条目的字段结构与 commitActivities 一致，活动的 committedOn 记为今天；
     *   - 不再属于今天的条目在「未完成 + 没有消耗过 + 不是当前活动」时移出承诺表；
     *     已完成与已消耗格一律保留（回顾要用），随时（无期限）的既有承诺也算今天的事；
     *   - 承诺表排序：未完成在前（期限升序 → 无期限排在有期限之后 → 预估番茄数升序 → 标题升序），
     *     已完成排最后并保持相对顺序；
     *   - 没有当前活动且计时空闲时，当前活动自动设为排序后的第一条未完成条目；
     *     计时进行中（running / paused）绝不改当前活动。
     *
     * 只在本地引擎的分发入口调用：共享 golden 夹具直接调用端点方法，
     * 自动安排写进状态会让夹具的 state 逐字节比对失真。
     */
    public void autoArrangeToday(Map<String, Object> state) {
        if (state == null) return;
        Map<String, Object> todayMap = Values.asMap(state.get("today"));
        if (todayMap == null) return;
        String today = Values.str(todayMap, "date", "");
        today = (today == null) ? "" : today.trim();
        if (today.isEmpty()) today = localDate();

        Map<String, Map<String, Object>> activities = activitiesById(state);
        List<Object> committed = Values.asList(todayMap.get("committed"));
        if (committed == null) committed = new ArrayList<Object>();
        String currentId = Values.str(todayMap, "currentActivityId", "");
        currentId = (currentId == null) ? "" : currentId.trim();

        // 候选自动进入承诺表：只补新条目，已有条目的进度一律不动
        Set<String> ids = new LinkedHashSet<String>();
        for (Object o : committed) {
            Map<String, Object> e = Values.asMap(o);
            if (e == null) continue;
            String id = Values.str(e, "activityId", "");
            if (!id.isEmpty()) ids.add(id);
        }
        List<Object> list = Values.asList(state.get("activityList"));
        if (list != null) {
            for (Object o : list) {
                Map<String, Object> a = Values.asMap(o);
                if (a == null) continue;
                String id = Values.str(a, "id", "");
                if (id.isEmpty() || ids.contains(id)) continue;
                if (!belongsToToday(a, today)) continue;
                committed.add(newCommittedEntry(a));
                ids.add(id);
                a.put("committedOn", today);
            }
        }

        // 不再属于今天的条目移出承诺表（已完成 / 已消耗 / 计时中的当前活动保留）
        boolean timerBusy = !timerIdle(state);
        List<Object> kept = new ArrayList<Object>();
        for (Object o : committed) {
            Map<String, Object> e = Values.asMap(o);
            if (e == null) continue;
            String id = Values.str(e, "activityId", "");
            boolean keep = Values.truthy(e.get("completed"))
                    || consumedSlots(e) > 0
                    || (timerBusy && id.equals(currentId))
                    || stillToday(activities.get(id), today);
            if (keep) kept.add(e);
        }

        // 承诺表保持既有顺序：引擎只回答「谁属于今天」，展示顺序由清单页按期限与预估排
        todayMap.put("committed", kept);

        // 当前活动已经不在承诺表里（期限改了 / 活动删了）：先置空，再按下面的规则重选
        if (!currentId.isEmpty() && !containsActivity(kept, currentId)) {
            currentId = "";
            todayMap.put("currentActivityId", "");
        }

        // 没有当前活动且计时空闲时，自动选按期限与预估排在最前的未完成条目
        if (currentId.isEmpty() && timerIdle(state)) {
            List<Object> byPriority = new ArrayList<Object>(kept);
            sortCommitted(byPriority, activities);
            for (Object o : byPriority) {
                Map<String, Object> e = Values.asMap(o);
                if (e == null || Values.truthy(e.get("completed"))) continue;
                currentId = Values.str(e, "activityId", "");
                break;
            }
            if (!currentId.isEmpty()) todayMap.put("currentActivityId", currentId);
        }
    }

    /** 承诺表里是否还有这个活动的条目。 */
    private static boolean containsActivity(List<Object> committed, String activityId) {
        if (committed == null || activityId == null || activityId.isEmpty()) return false;
        for (Object o : committed) {
            Map<String, Object> e = Values.asMap(o);
            if (e != null && activityId.equals(Values.str(e, "activityId", ""))) return true;
        }
        return false;
    }

    /**
     * 清单页「今天」板块的展示顺序（纯函数，不改状态）。
     * 未完成在前：期限先后 → 预估由小到大 → 标题；已完成排最后并保持相对顺序。
     */
    public static List<CommittedEntry> sortedCommitted(List<CommittedEntry> entries,
                                                       List<ActivityItem> activities) {
        List<CommittedEntry> out = new ArrayList<CommittedEntry>();
        if (entries == null) return out;
        final Map<String, ActivityItem> byId = new LinkedHashMap<String, ActivityItem>();
        if (activities != null) {
            for (ActivityItem a : activities) {
                if (a != null) byId.put(a.id, a);
            }
        }
        List<CommittedEntry> open = new ArrayList<CommittedEntry>();
        List<CommittedEntry> done = new ArrayList<CommittedEntry>();
        for (CommittedEntry e : entries) {
            if (e == null) continue;
            if (e.completed) done.add(e); else open.add(e);
        }
        Collections.sort(open, new Comparator<CommittedEntry>() {
            @Override
            public int compare(CommittedEntry x, CommittedEntry y) {
                ActivityItem ax = byId.get(x.activityId);
                ActivityItem ay = byId.get(y.activityId);
                int byDeadline = compareDeadlineText(deadlineOf(ax), deadlineOf(ay));
                if (byDeadline != 0) return byDeadline;
                int byEstimate = estimateOf(ax, x) - estimateOf(ay, y);
                if (byEstimate != 0) return (byEstimate < 0) ? -1 : 1;
                return x.title.compareTo(y.title);
            }
        });
        out.addAll(open);
        out.addAll(done);
        return out;
    }

    /** 活动的期限文本（活动不存在时没有期限）。 */
    private static String deadlineOf(ActivityItem a) {
        if (a == null || a.deadline == null) return null;
        String d = a.deadline.trim();
        return d.isEmpty() ? null : d;
    }

    /** 预估番茄数：优先取活动自身预估，活动不在了退回条目预留格数。 */
    private static int estimateOf(ActivityItem a, CommittedEntry entry) {
        if (a != null) return a.estimate;
        return (entry == null) ? 0 : entry.reservedBoxes();
    }

    /** 期限先后：有期限的在前按日期升序，无期限排最后。 */
    private static int compareDeadlineText(String da, String db) {
        boolean ha = da != null && !da.isEmpty();
        boolean hb = db != null && !db.isEmpty();
        if (ha && hb) return da.compareTo(db);
        if (ha) return -1;
        if (hb) return 1;
        return 0;
    }

    /** 候选（今天要做）：未完成 且（计划外 或 期限已到，含逾期）。 */
    private static boolean belongsToToday(Map<String, Object> activity, String today) {
        if (activity == null) return false;
        if (Values.truthy(activity.get("done"))) return false;
        if (Values.truthy(activity.get("unplanned"))) return true;
        String deadline = Values.strOrNull(activity, "deadline");
        if (deadline == null || deadline.trim().isEmpty()) return false;
        return deadline.trim().compareTo(today) <= 0;
    }

    /** 条目是否仍算今天的事：活动已删除 → 不算；期限排在今天之后 → 不算；今天到期 / 逾期 / 随时 → 算。 */
    private static boolean stillToday(Map<String, Object> activity, String today) {
        if (activity == null) return false;
        String deadline = Values.strOrNull(activity, "deadline");
        if (deadline == null || deadline.trim().isEmpty()) return true;
        return deadline.trim().compareTo(today) <= 0;
    }

    /** 新承诺条目：字段结构与 commitActivities 的新条目保持一致。 */
    private Map<String, Object> newCommittedEntry(Map<String, Object> activity) {
        long estimate = Values.lng(activity, "estimate", 0);
        Map<String, Object> entry = new LinkedHashMap<String, Object>();
        entry.put("activityId", activity.get("id"));
        entry.put("title", activity.get("title"));
        entry.put("slots", buildSlots(estimate));
        entry.put("completed", Boolean.FALSE);
        entry.put("used", Values.L(0));
        entry.put("internalMarks", new ArrayList<Object>());
        entry.put("externalMarks", new ArrayList<Object>());
        entry.put("reestimateLevel", Values.L(0));
        entry.put("pendingReestimate", null);
        entry.put("needsSplit", Boolean.FALSE);
        return entry;
    }

    /** 活动按 id 建索引（自动安排要拿活动自身的期限与预估）。 */
    private static Map<String, Map<String, Object>> activitiesById(Map<String, Object> state) {
        Map<String, Map<String, Object>> index = new LinkedHashMap<String, Map<String, Object>>();
        List<Object> list = Values.asList(state.get("activityList"));
        if (list == null) return index;
        for (Object o : list) {
            Map<String, Object> a = Values.asMap(o);
            if (a == null) continue;
            String id = Values.str(a, "id", "");
            if (!id.isEmpty()) index.put(id, a);
        }
        return index;
    }

    /** 承诺表排序：未完成在前（期限 → 预估 → 标题），已完成排最后并保持相对顺序。 */
    private static void sortCommitted(List<Object> committed, Map<String, Map<String, Object>> activities) {
        List<Object> open = new ArrayList<Object>();
        List<Object> done = new ArrayList<Object>();
        for (Object o : committed) {
            Map<String, Object> e = Values.asMap(o);
            if (e == null) continue;
            if (Values.truthy(e.get("completed"))) done.add(e);
            else open.add(e);
        }
        Collections.sort(open, new Comparator<Object>() {
            @Override
            public int compare(Object o1, Object o2) {
                Map<String, Object> a = Values.asMap(o1);
                Map<String, Object> b = Values.asMap(o2);
                if (a == null || b == null) return 0;
                String idA = Values.str(a, "activityId", "");
                String idB = Values.str(b, "activityId", "");
                Map<String, Object> actA = activities.get(idA);
                Map<String, Object> actB = activities.get(idB);
                int byDeadline = compareDeadline(actA, actB);
                if (byDeadline != 0) return byDeadline;
                int byEstimate = compareEstimate(actA, actB, a, b);
                if (byEstimate != 0) return byEstimate;
                return Values.str(a, "title", "").compareTo(Values.str(b, "title", ""));
            }
        });
        committed.clear();
        committed.addAll(open);
        committed.addAll(done);
    }

    /** 期限先后：有期限的在前按日期升序，无期限排最后。 */
    private static int compareDeadline(Map<String, Object> a, Map<String, Object> b) {
        String da = Values.strOrNull(a, "deadline");
        String db = Values.strOrNull(b, "deadline");
        boolean ha = da != null && !da.trim().isEmpty();
        boolean hb = db != null && !db.trim().isEmpty();
        if (ha && hb) return da.trim().compareTo(db.trim());
        if (ha) return -1;
        if (hb) return 1;
        return 0;
    }

    /** 预估由小到大（活动自身的预估番茄数；活动已删除时退回条目预留格数）。 */
    private static int compareEstimate(Map<String, Object> a, Map<String, Object> b,
            Map<String, Object> entryA, Map<String, Object> entryB) {
        long ea = (a == null) ? reservedSlots(entryA) : Values.lng(a, "estimate", 0);
        long eb = (b == null) ? reservedSlots(entryB) : Values.lng(b, "estimate", 0);
        if (ea == eb) return 0;
        return (ea < eb) ? -1 : 1;
    }

    /** 计时空闲（没有 running / paused 的番茄钟）。 */
    private static boolean timerIdle(Map<String, Object> state) {
        Map<String, Object> t = Values.asMap(state.get("timer"));
        if (t == null) return true;
        String status = Values.str(t, "status", "idle");
        return !("running".equals(status) || "paused".equals(status));
    }


    public Map<String, Object> refreshTodayRecord(Map<String, Object> state) {
        Map<String, Object> today = Values.asMap(state.get("today"));
        if (today == null) return null;
        String date = Values.str(today, "date", "");
        Map<String, Object> existing = recordFor(state, date);
        if (existing == null) return null;
        existing.put("pomodoros", Values.L(Values.lng(today, "pomodorosCompleted", 0)));
        existing.put("estimateError", Values.L(computeEstimateError(Values.asList(today.get("committed")))));
        existing.put("reestimates", Values.L(countReestimates(Values.asList(today.get("committed")))));
        return existing;
    }
}
