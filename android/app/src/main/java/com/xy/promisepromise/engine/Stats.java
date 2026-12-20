package com.xy.promisepromise.engine;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 统计层（SPEC §7 R13），按 server/domain/stats.js 移植。 */
public final class Stats {

    private final Clock clock;
    private final Rules rules;

    public Stats(Clock clock, Rules rules) {
        this.clock = clock;
        this.rules = rules;
    }

    private static Object jsNum(double d) {
        if (!Double.isNaN(d) && !Double.isInfinite(d) && d == Math.rint(d)
                && Math.abs(d) < 9.0e15) {
            return Values.L((long) d);
        }
        return Values.D(d);
    }

    private static double orZeroNum(Object v) {
        double d = Values.num(v);
        return (Double.isNaN(d) || Double.isInfinite(d)) ? 0 : d;
    }

    private static double orDefault(Object v, double def) {
        double d = Values.num(v);
        return (Double.isNaN(d) || d == 0) ? def : d;
    }

    public static String shiftDate(String dateStr, int deltaDays) {
        String[] parts = String.valueOf(dateStr).split("-");
        Calendar cal = Calendar.getInstance();
        cal.clear();
        cal.set(Calendar.YEAR, Integer.parseInt(parts[0]));
        cal.set(Calendar.MONTH, Integer.parseInt(parts[1]) - 1);
        cal.set(Calendar.DAY_OF_MONTH, Integer.parseInt(parts[2]));
        cal.add(Calendar.DAY_OF_MONTH, deltaDays);
        return Rules.localDate(cal.getTimeInMillis());
    }

    /** R13 鼓：近 N 日（不含当日）的标准长度番茄钟日均值；无历史退回当日值。 */
    public Object avgDailyPomodoros(Map<String, Object> state, Object daysArg) {
        double daysNum = Values.num(daysArg);
        int window = (Double.isNaN(daysNum) || daysNum == 0) ? 7 : (int) daysNum;
        String today = rules.localDate();
        String cutoff = shiftDate(today, -(window - 1));
        double sum = 0;
        int count = 0;
        List<Object> records = Values.asList(state.get("records"));
        if (records != null) {
            for (Object o : records) {
                Map<String, Object> rec = Values.asMap(o);
                if (rec == null) continue;
                Object dateObj = rec.get("date");
                if (!(dateObj instanceof String) || ((String) dateObj).isEmpty()) continue;
                String date = (String) dateObj;
                if (date.compareTo(today) >= 0) continue;
                if (date.compareTo(cutoff) < 0) continue;
                sum += orZeroNum(rec.get("pomodoros"));
                count++;
            }
        }
        if (count == 0) {
            Map<String, Object> todayMap = Values.asMap(state.get("today"));
            double here = (todayMap == null) ? 0 : orZeroNum(todayMap.get("pomodorosCompleted"));
            return jsNum(here);
        }
        return jsNum(sum / count);
    }

    /** R13 鼓-缓冲区-绳子。 */
    public Map<String, Object> buildRope(Map<String, Object> state, Object drumArg) {
        Map<String, Object> settings = Values.asMap(state.get("settings"));
        double buffer = 0;
        List<Object> activities = Values.asList(state.get("activityList"));
        if (activities != null) {
            for (Object o : activities) {
                Map<String, Object> a = Values.asMap(o);
                if (a == null || Values.truthy(a.get("done"))) continue;
                buffer += orZeroNum(a.get("estimate"));
            }
        }
        double bufferDays = orDefault(settings == null ? null : settings.get("bufferDays"), 10);
        double drum = Values.num(drumArg);
        if (Double.isNaN(drum) || Double.isInfinite(drum)) drum = 0;
        double target = drum * bufferDays;
        String status = "balanced";
        if (buffer > target) status = "surplus";
        else if (buffer < target) status = "scarce";
        Map<String, Object> today = Values.asMap(state.get("today"));
        double todayPomodoros = (today == null) ? 0 : orZeroNum(today.get("pomodorosCompleted"));
        List<Object> records = Values.asList(state.get("records"));
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("drum", jsNum(drum));
        out.put("buffer", jsNum(buffer));
        out.put("target", jsNum(target));
        out.put("bufferDays", jsNum(bufferDays));
        out.put("status", status);
        out.put("todayPomodoros", jsNum(todayPomodoros));
        out.put("hasHistory", Boolean.valueOf(records != null && !records.isEmpty()));
        return out;
    }

    public Map<String, Object> drumBufferRope(Map<String, Object> state) {
        Object avg = avgDailyPomodoros(state, Values.L(7));
        return buildRope(state, avg);
    }

    public Object totalPomodoros(Map<String, Object> state) {
        Map<String, Object> todayMap = Values.asMap(state.get("today"));
        double total = (todayMap == null) ? 0 : orZeroNum(todayMap.get("pomodorosCompleted"));
        String today = rules.localDate();
        List<Object> records = Values.asList(state.get("records"));
        if (records != null) {
            for (Object o : records) {
                Map<String, Object> rec = Values.asMap(o);
                if (rec == null) continue;
                if (today.equals(rec.get("date"))) continue;
                total += orZeroNum(rec.get("pomodoros"));
            }
        }
        return jsNum(total);
    }

    public Object avgPomodorosPerActivity(Map<String, Object> state) {
        long done = 0;
        List<Object> activities = Values.asList(state.get("activityList"));
        if (activities != null) {
            for (Object o : activities) {
                Map<String, Object> a = Values.asMap(o);
                if (a != null && Values.truthy(a.get("done"))) done++;
            }
        }
        if (done == 0) return Values.L(0);
        double total = Values.num(totalPomodoros(state));
        return jsNum(total / done);
    }

    public Object avgLeadTimeDays(Map<String, Object> state) {
        List<Object> activities = Values.asList(state.get("activityList"));
        int count = 0;
        double sum = 0;
        if (activities != null) {
            for (Object o : activities) {
                Map<String, Object> a = Values.asMap(o);
                if (a == null || !Values.truthy(a.get("done"))) continue;
                Object doneAt = a.get("doneAt");
                Object createdAt = a.get("createdAt");
                if (!Values.truthy(doneAt) || !Values.truthy(createdAt)) continue;
                double diff = (parseMs(Values.jsString(doneAt)) - parseMs(Values.jsString(createdAt))) / 86400000.0;
                sum += diff;
                count++;
            }
        }
        if (count == 0) return Values.L(0);
        return jsNum(sum / count);
    }

    private static double parseMs(String iso) {
        long ms = Rules.parseIso(iso);
        return (double) ms;
    }

    public Map<String, Object> buildStats(Map<String, Object> state) {
        Object avg = avgDailyPomodoros(state, Values.L(7));
        Map<String, Object> rope = buildRope(state, avg);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("avgDailyPomodoros", avg);
        out.put("avgPomodorosPerActivity", avgPomodorosPerActivity(state));
        out.put("avgLeadTimeDays", avgLeadTimeDays(state));
        out.put("drumBufferRope", rope);
        return out;
    }

    /** LocalEndpoints 的 dailyFlow 口径：Math.round(avg*10)/10 */
    public double dailyFlow(Map<String, Object> state) {
        double avg = Values.num(avgDailyPomodoros(state, Values.L(7)));
        return Values.jsRound(avg * 10.0) / 10.0;
    }

    @SuppressWarnings("unused")
    private static List<Object> unused() {
        return new ArrayList<Object>();
    }
}
