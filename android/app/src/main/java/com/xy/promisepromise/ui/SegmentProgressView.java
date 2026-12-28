package com.xy.promisepromise.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 今日总览 · 完成进度分段胶囊条（PLAN-13 G2）：已完成 / 承诺总数，超过则全满。
 * 最多绘制 12 段（任务更多时按比例映射）；填充值变化用弹性插值过渡；
 * 尊重 Motion.animationsEnabled()（关闭动画时直接终态）；detach 时取消动画。
 */
public class SegmentProgressView extends View {

    private static final int MAX_SEGMENTS = 12;
    private static final long DURATION_MS = 720L;

    private final float density;
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private int done = 0;
    private int total = 0;
    private float fraction = 0f;
    private float targetFraction = 0f;
    private boolean initialized = false;
    private ValueAnimator animator;

    public SegmentProgressView(Context context) {
        this(context, null);
    }

    public SegmentProgressView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        trackPaint.setStyle(Paint.Style.FILL);
        trackPaint.setColor(ContextCompat.getColor(context, R.color.line));
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(ContextCompat.getColor(context, R.color.tomato));
    }

    /** 设置已完成 / 承诺总数（done 超过 total 时按全满）。 */
    public void setProgress(int doneValue, int totalValue) {
        int newTotal = Math.max(0, totalValue);
        int newDone = Math.max(0, doneValue);
        if (initialized && newDone == done && newTotal == total) return;
        boolean first = !initialized;
        initialized = true;
        done = newDone;
        total = newTotal;
        float target = total <= 0 ? 0f : Math.min(1f, done / (float) total);
        cancelAnim();
        if (!Motion.animationsEnabled(getContext())) {
            fraction = target;
            targetFraction = target;
            invalidate();
            return;
        }
        float from = first ? 0f : fraction;
        targetFraction = target;
        if (Math.abs(from - target) < 0.001f) {
            fraction = target;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(from, target);
        animator.setDuration(DURATION_MS);
        animator.setInterpolator(Motion.springInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                fraction = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (animator == animation) {
                    animator = null;
                    fraction = targetFraction;
                    invalidate();
                }
            }
        });
        animator.start();
    }

    private void cancelAnim() {
        if (animator != null) {
            ValueAnimator a = animator;
            animator = null;
            a.cancel();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;
        int segCount = total <= 0 ? 1 : Math.min(total, MAX_SEGMENTS);
        float gap = 4f * density;
        if (segCount > 1 && w - gap * (segCount - 1) < segCount * 5f * density) {
            gap = Math.max(1.5f * density, (w - segCount * 5f * density) / (segCount - 1));
        }
        float segW = (w - gap * (segCount - 1)) / segCount;
        float segH = Math.min(h, 10f * density);
        float top = (h - segH) / 2f;
        float r = segH / 2f;
        float filledSegs = fraction * segCount;
        for (int i = 0; i < segCount; i++) {
            float left = i * (segW + gap);
            rect.set(left, top, left + segW, top + segH);
            canvas.drawRoundRect(rect, r, r, trackPaint);
            float part = Math.max(0f, Math.min(1f, filledSegs - i));
            if (part > 0f) {
                int save = canvas.save();
                canvas.clipRect(left, top, left + segW * part, top + segH);
                canvas.drawRoundRect(rect, r, r, fillPaint);
                canvas.restoreToCount(save);
            }
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAnim();
        super.onDetachedFromWindow();
    }
}
