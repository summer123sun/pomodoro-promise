package com.xy.promisepromise.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 常驻提示的驻留与覆盖规则（SPEC §16.8 SY-15-AC3 / AC4）。
 * 与 Windows 端的 SyncNoticeTests.cs 同构断言。
 */
public class NoticeHolderTest {

    /** AppController.pushPending 的冲突文案 */
    private static final String CONFLICT = "部分本地改动被服务端较新版本覆盖：today/committed/a_1";

    /** AppController.pushPending 的拒绝文案 */
    private static final String REJECTED = "部分本地改动被服务端拒绝：today/committed/a_1";

    /** 普通软提示 */
    private static final String INFO = "短休息开始（5 分钟）";

    @Test
    public void 冲突与拒绝文案判为警告级() {
        assertEquals(NoticeHolder.GRADE_WARN, NoticeHolder.gradeOf(CONFLICT));
        assertEquals(NoticeHolder.GRADE_WARN, NoticeHolder.gradeOf(REJECTED));
    }

    @Test
    public void 普通提示判为普通级() {
        assertEquals(NoticeHolder.GRADE_INFO, NoticeHolder.gradeOf(INFO));
        assertEquals(NoticeHolder.GRADE_INFO, NoticeHolder.gradeOf(null));
        assertEquals(NoticeHolder.GRADE_INFO, NoticeHolder.gradeOf(""));
    }

    @Test
    public void 显示后十五秒内可见到期即消失() {
        assertEquals(15000L, NoticeHolder.HOLD_MS);

        NoticeHolder holder = new NoticeHolder();
        long now = 1000000L;
        holder.show(CONFLICT, now);

        assertTrue(holder.isVisible(now));
        assertTrue(holder.isVisible(now + 14999L));
        assertFalse(holder.isVisible(now + 15000L));
    }

    @Test
    public void 可见的警告不被随后的普通提示覆盖() {
        NoticeHolder holder = new NoticeHolder();
        long now = 1000L;
        holder.show(CONFLICT, now);

        holder.show(INFO, now + 1000L);

        assertEquals(CONFLICT, holder.message());
        assertEquals(NoticeHolder.GRADE_WARN, holder.grade());
        assertTrue(holder.isVisible(now + 1000L));
        // 窗口没有被普通提示顺延，仍按原到期时刻结束
        assertFalse(holder.isVisible(now + NoticeHolder.HOLD_MS));
    }

    @Test
    public void 警告可以被新的警告覆盖且窗口重新计时() {
        NoticeHolder holder = new NoticeHolder();
        long now = 1000L;
        holder.show(CONFLICT, now);

        long later = now + 5000L;
        holder.show(REJECTED, later);

        assertEquals(REJECTED, holder.message());
        assertEquals(NoticeHolder.GRADE_WARN, holder.grade());
        // 新警告把驻留窗口从 later 重新计时：旧的到期时刻（now + HOLD_MS）落在新窗口内，仍然可见
        assertTrue(holder.isVisible(now + NoticeHolder.HOLD_MS));
        assertTrue(holder.isVisible(later + NoticeHolder.HOLD_MS - 1));
        assertFalse(holder.isVisible(later + NoticeHolder.HOLD_MS));
    }

    @Test
    public void 到期才清空未到期不清() {
        NoticeHolder holder = new NoticeHolder();
        long now = 1000L;
        holder.show(CONFLICT, now);

        holder.expireIfNeeded(now + NoticeHolder.HOLD_MS - 1);
        assertEquals(CONFLICT, holder.message());
        assertEquals(NoticeHolder.GRADE_WARN, holder.grade());
        assertTrue(holder.isVisible(now + NoticeHolder.HOLD_MS - 1));

        holder.expireIfNeeded(now + NoticeHolder.HOLD_MS);
        assertEquals("", holder.message());
        assertFalse(holder.isVisible(now + NoticeHolder.HOLD_MS));
    }

    @Test
    public void 空消息被忽略() {
        NoticeHolder holder = new NoticeHolder();

        holder.show("", 1000L);
        assertEquals("", holder.message());
        assertFalse(holder.isVisible(1000L));

        holder.show(null, 1000L);
        assertEquals("", holder.message());
        assertFalse(holder.isVisible(1000L));

        // 空消息不得顶掉正在展示的冲突提示
        holder.show(CONFLICT, 1000L);
        holder.show("", 2000L);
        assertEquals(CONFLICT, holder.message());
        assertEquals(NoticeHolder.GRADE_WARN, holder.grade());
    }

    @Test
    public void 手动清空后不再显示() {
        NoticeHolder holder = new NoticeHolder();
        holder.show(CONFLICT, 1000L);

        holder.clear();

        assertEquals("", holder.message());
        assertFalse(holder.isVisible(1000L));
        assertFalse(holder.isVisible(1000L + NoticeHolder.HOLD_MS));
    }
}
