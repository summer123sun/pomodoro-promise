package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 今日任务进度条（清单页重排 · 本轮 §C）：一条圆角轨道分两段 —— 已完成段（tomato）+ 剩余段（line 浅色）。
 *
 * 依据参考图「今日任务」卡的横向进度条形态：整条轨道两端为半圆，已完成部分按比例从左端填满。
 * 口径与今日任务卡一致：已完成任务数 / 今日承诺任务总数（{@code ListFragment.renderTodayCard}）。
 *
 * - 颜色只取 R.color.* token（tomato / line），无硬编码色值；
 * - onDraw 不分配对象：Paint / RectF 全部为字段缓存；
 * - 进度变化播放一次平滑过渡（420ms 减速），尊重 Motion.animationsEnabled()；
 *   关闭动画时直接落位，不启动动画器；
 * - 本视图纯展示，不接管触摸事件。
 */
public class TodayProgressView extends View {

    /** 进度过渡时长（ms） */
    private static final long TRANSITION_MS = 420L;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();
    private final RectF fillRect = new RectF();
    private final float density;

    /** 已完成数与总数（对外只读语义由调用方保证） */
    private int done;
    private int total;
    /** 当前绘制比例（0~1） */
    private float ratio;
    /** 目标比例（0~1） */
    private float targetRatio;
    /** 首次绑定：直接落位，不播过渡 */
    private boolean firstBind = true;
    private ValueAnimator animator;

    public TodayProgressView(Context context) {
        this(context, null);
    }

    public TodayProgressView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        trackPaint.setStyle(Paint.Style.FILL);
        fillPaint.setStyle(Paint.Style.FILL);
        trackPaint.setColor(ContextCompat.getColor(context, R.color.line));
        fillPaint.setColor(ContextCompat.getColor(context, R.color.tomato));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /**
     * 设置进度：已完成数 done / 总数 total。
     * total <= 0 时按空进度处理（轨道仍画，已完成段不画）。
     */
    public void setProgress(int done, int total) {
        this.done = Math.max(0, done);
        this.total = Math.max(0, total);
        float next = total <= 0 ? 0f : Math.min(1f, this.done / (float) this.total);
        if (firstBind) {
            firstBind = false;
            ratio = next;
            targetRatio = next;
            invalidate();
            return;
        }
        if (Math.abs(next - targetRatio) < 0.001f) {
            ratio = next;
            invalidate();
            return;
        }
        targetRatio = next;
        if (!Motion.animationsEnabled(getContext())) {
            ratio = next;
            invalidate();
            return;
        }
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        animator = ValueAnimator.ofFloat(ratio, next);
        animator.setDuration(TRANSITION_MS);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                ratio = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        animator.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        float radius = h / 2f;
        trackRect.set(0f, 0f, w, h);
        canvas.drawRoundRect(trackRect, radius, radius, trackPaint);
        float filled = trackRect.width() * Math.max(0f, Math.min(1f, ratio));
        if (filled <= 0f) return;
        fillRect.set(trackRect.left, trackRect.top, trackRect.left + filled, trackRect.bottom);
        canvas.drawRoundRect(fillRect, radius, radius, fillPaint);
    }
}
