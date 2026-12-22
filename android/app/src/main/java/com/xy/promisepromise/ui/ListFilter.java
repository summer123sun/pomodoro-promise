package com.xy.promisepromise.ui;

import com.xy.promisepromise.model.ActivityItem;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 清单搜索 / 筛选的纯函数逻辑（零 android.* 依赖，JVM 单测覆盖）。
 * 关键词匹配活动标题，忽略大小写与空白；筛选项：全部 / 未完成 / 已完成 / 计划外。
 */
public final class ListFilter {

    public enum Mode {
        ALL, OPEN, DONE, UNPLANNED
    }

    private ListFilter() {
    }

    /** 按关键词与筛选模式过滤活动列表（保持原顺序）。 */
    public static List<ActivityItem> apply(List<ActivityItem> all, String query, Mode mode) {
        List<ActivityItem> out = new ArrayList<ActivityItem>();
        if (all == null) return out;
        Mode m = (mode == null) ? Mode.ALL : mode;
        for (ActivityItem item : all) {
            if (matches(item, query, m)) out.add(item);
        }
        return out;
    }

    /** 单条活动是否命中关键词与筛选模式。 */
    public static boolean matches(ActivityItem item, String query, Mode mode) {
        if (item == null) return false;
        Mode m = (mode == null) ? Mode.ALL : mode;
        if (m == Mode.OPEN && item.done) return false;
        if (m == Mode.DONE && !item.done) return false;
        if (m == Mode.UNPLANNED && !item.unplanned) return false;
        String q = normalize(query);
        if (q.isEmpty()) return true;
        return normalize(item.title).contains(q);
    }

    /** 忽略大小写与空白（首尾与内部空白全部剔除）。 */
    static String normalize(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) continue;
            sb.append(c);
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }
}
