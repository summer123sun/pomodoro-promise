package com.xy.promisepromise.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 今日回顾的纯计算：承诺完成率与「承诺 × 完成」进度矩阵。
 *
 * 口径来自《番茄工作法图解》的进度表格：
 *   - 早晨按预估画圈（承诺），晚上按实际画星（完成）；
 *   - 空圈偏多说明这一天的预估偏乐观（高估），某条活动空圈偏多说明该活动该拆开。
 * 本类只做算术，不碰界面，也不改引擎规则。
 */
public final class DailyReview {

    /** 进度矩阵的一行（一条承诺）。 */
    public static final class Row {
        /** 活动标题。 */
        public final String title;
        /** 该条承诺是否已完成。 */
        public final boolean completed;
        /** 已完成的番茄数（星）。 */
        public final int stars;
        /** 尚未消耗的预估格数（空圈）。 */
        public final int circles;
        /** 原始预估格总数。 */
        public final int reserved;

        public Row(String title, boolean completed, int stars, int circles, int reserved) {
            this.title = (title == null) ? "" : title;
            this.completed = completed;
            this.stars = stars;
            this.circles = circles;
            this.reserved = reserved;
        }

        /** 空圈明显多于星：这条活动的预估偏乐观，可以拆得更小。 */
        public boolean overestimated() {
            return !completed && circles >= 2;
        }
    }

    private DailyReview() {
    }

    /** 进度矩阵行：每条承诺一行（已完成的活动整条按星计，不再留空圈）。 */
    public static List<Row> rows(List<CommittedEntry> committed) {
        List<Row> out = new ArrayList<Row>();
        if (committed == null) return out;
        for (CommittedEntry entry : committed) {
            if (entry == null) continue;
            int reserved = entry.reservedBoxes();
            int stars;
            int circles;
            if (entry.completed) {
                stars = reserved;
                circles = 0;
            } else {
                stars = Math.min(entry.usedSlots(), reserved);
                circles = Math.max(0, reserved - stars);
            }
            out.add(new Row(entry.title, entry.completed, stars, circles, reserved));
        }
        return out;
    }

    /** 承诺完成率（百分比 0~100；没有承诺时为 0）。 */
    public static int completionRatePercent(List<CommittedEntry> committed) {
        if (committed == null || committed.isEmpty()) return 0;
        int total = 0;
        int done = 0;
        for (CommittedEntry entry : committed) {
            if (entry == null) continue;
            total++;
            if (entry.completed) done++;
        }
        if (total == 0) return 0;
        return Math.round(done * 100f / total);
    }

    /** 整体高估：空圈总数多于星总数（书里的「空圈多 = 高估」）。 */
    public static boolean overallOverestimated(List<Row> rows) {
        if (rows == null || rows.isEmpty()) return false;
        int stars = 0;
        int circles = 0;
        for (Row row : rows) {
            stars += row.stars;
            circles += row.circles;
        }
        return circles > stars;
    }

    /** 矩阵里需要拆分的活动条数（空圈偏多的条数）。 */
    public static int overestimatedCount(List<Row> rows) {
        if (rows == null) return 0;
        int n = 0;
        for (Row row : rows) {
            if (row != null && row.overestimated()) n++;
        }
        return n;
    }
}