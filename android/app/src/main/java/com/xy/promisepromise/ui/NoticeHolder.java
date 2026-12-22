package com.xy.promisepromise.ui;

/**
 * 常驻提示的持有者：决定「显示什么、显示多久、什么时候可以被覆盖」。
 *
 * 背景（SPEC §16.8 SY-15-AC3 / AC4）：
 *   - 重要提醒必须**驻留不少于 15 秒**，且**不得**被后续的普通提示清除；
 *   - 安卓侧**不得仅用 Toast**（Toast 约 3.5 秒，且新 Toast 会顶掉旧 Toast），
 *     必须改为常驻提示条。
 *
 * 与 Windows 端同构：windows/src/PomodoroPromise.App/Core/SyncCoordinator.cs
 * 的 NoticeHoldSeconds = 15。
 *
 * 本类是纯 Java（**零 android.* 依赖**），判定逻辑可以放进 JVM 单测里验证。
 */
public final class NoticeHolder {

    /** 提示的驻留时长（毫秒）。SPEC §16.8 SY-15-AC3：不少于 15 秒 */
    public static final long HOLD_MS = 15000L;

    /** 普通软提示（例如「短休息开始」） */
    public static final int GRADE_INFO = 0;

    /** 重要提醒（优先级高于普通软提示） */
    public static final int GRADE_WARN = 1;

    /**
     * 判为重要提醒的消息前缀。
     * AppController 把本地校验 warnings 统一加上「提醒：」前缀后再交给提示条。
     */
    private static final String[] WARN_PREFIXES = {
            "提醒：",
    };

    /** 当前展示的消息（空串表示没有提示） */
    private String message = "";

    /** 当前展示的等级 */
    private int grade = GRADE_INFO;

    /** 当前提示的到期时刻（毫秒时间戳） */
    private long expiresAt = 0L;

    /**
     * 按消息前缀判定等级：以「提醒：」开头的判为重要提醒，其余为普通软提示。
     */
    public static int gradeOf(String message) {
        if (message == null) return GRADE_INFO;
        for (String prefix : WARN_PREFIXES) {
            if (message.startsWith(prefix)) return GRADE_WARN;
        }
        return GRADE_INFO;
    }

    /**
     * 展示一条提示：按前缀自动定级。
     *
     * @return true 表示这条提示确实被展示（或覆盖了旧提示）；false 表示被忽略
     */
    public boolean show(String message, long nowMs) {
        return show(message, nowMs, gradeOf(message));
    }

    /**
     * 展示一条提示。
     *
     * 规则（SPEC §16.8 SY-15-AC3）：
     *   - 空消息不显示；
     *   - 普通软提示**不得**覆盖正在展示的重要提醒；
     *   - 其余情况覆盖为新消息，并把驻留窗口从 nowMs 重新计时。
     */
    public boolean show(String message, long nowMs, int grade) {
        if (message == null || message.isEmpty()) return false;
        if (grade == GRADE_INFO && isVisible(nowMs) && this.grade == GRADE_WARN) return false;
        this.message = message;
        this.grade = grade;
        this.expiresAt = nowMs + HOLD_MS;
        return true;
    }

    /** 提示是否还在驻留窗口内 */
    public boolean isVisible(long nowMs) {
        return !message.isEmpty() && nowMs < expiresAt;
    }

    /** 到期才清空：未到期的提示**不会**被后续刷新清掉 */
    public void expireIfNeeded(long nowMs) {
        if (message.isEmpty()) return;
        if (nowMs >= expiresAt) clear();
    }

    /** 显式清空（用户手动关闭） */
    public void clear() {
        message = "";
        grade = GRADE_INFO;
        expiresAt = 0L;
    }

    /** 当前展示的消息（没有提示时是空串） */
    public String message() {
        return message;
    }

    /** 当前展示的等级 */
    public int grade() {
        return grade;
    }
}
