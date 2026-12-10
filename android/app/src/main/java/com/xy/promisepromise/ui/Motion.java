package com.xy.promisepromise.ui;

import android.content.Context;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;

/**
 * 过渡动效工具（SPEC §15.5）。
 *
 * 只用框架自带动画能力（ViewPropertyAnimator / ValueAnimator），**零新依赖**；
 * 并且**尊重系统「移除动画」开关**：ANIMATOR_DURATION_SCALE == 0 时一律不播。
 */
public final class Motion {

    /** 环形进度插值时长 */
    public static final long RING = 400L;
    /** 画 X / 填方格 */
    public static final long MARK = 150L;
    /** 页面切换淡入 */
    public static final long PAGE = 120L;
    /** 列表项逐项延迟 */
    public static final long ITEM_STAGGER = 20L;
    /** 列表项进场时长 */
    public static final long ITEM = 180L;
    /** 列表项进场位移（dp） */
    public static final float ITEM_OFFSET_DP = 8f;

    private Motion() {
    }

    /**
     * 系统「移除动画」开关是否关闭。
     * Settings.Global.ANIMATOR_DURATION_SCALE == 0 表示用户要求去掉所有动画。
     */
    public static boolean animationsEnabled(Context context) {
        if (context == null) return true;
        try {
            float scale = Settings.Global.getFloat(
                    context.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            return scale > 0f;
        } catch (Exception e) {
            // 读不到就按「有动画」处理，不因异常影响功能
            return true;
        }
    }

    /** 列表项进场：淡入 + 8dp 位移，逐项 stagger 20ms（from 之前的项不动）。 */
    public static void staggerIn(ViewGroup container, int from) {
        if (container == null) return;
        if (!animationsEnabled(container.getContext())) return;
        float density = container.getResources().getDisplayMetrics().density;
        int count = container.getChildCount();
        for (int i = Math.max(0, from); i < count; i++) {
            View child = container.getChildAt(i);
            if (child == null) continue;
            child.setAlpha(0f);
            child.setTranslationY(ITEM_OFFSET_DP * density);
            child.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(ITEM)
                    .setStartDelay((i - Math.max(0, from)) * ITEM_STAGGER)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

    /** 页面切换：120ms 淡入。 */
    public static void fadeIn(View view) {
        if (view == null) return;
        if (!animationsEnabled(view.getContext())) return;
        view.setAlpha(0f);
        view.animate().alpha(1f).setDuration(PAGE).start();
    }
}
