package com.xy.promisepromise.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.util.AttributeSet;
import android.view.animation.PathInterpolator;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatTextView;

/**
 * 滚动数字（PLAN-13 G2）：今日番茄数专用简化版（不改动既有 OdometerTextView 点位）。
 * 首次出现 / 数值变化时从当前显示值滚动到目标整数；尊重 Motion.animationsEnabled()；
 * detach 时取消动画，避免泄漏。
 */
public class RollingNumberView extends AppCompatTextView {

    private ValueAnimator animator;
    private float current = 0f;
    private int lastTarget = -1;
    private boolean initialized = false;

    public RollingNumberView(Context context) {
        this(context, null);
    }

    public RollingNumberView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    /** 设置目标数值；首次为 0 → 目标，后续为当前值 → 目标。 */
    public void setNumber(final int target, boolean animate) {
        if (initialized && target == lastTarget) return;
        boolean first = !initialized;
        initialized = true;
        lastTarget = target;
        cancel();
        if (!animate || !Motion.animationsEnabled(getContext())) {
            current = target;
            setText(String.valueOf(target));
            return;
        }
        float start = first ? 0f : current;
        if (Math.abs(start - target) < 0.001f) {
            current = target;
            setText(String.valueOf(target));
            return;
        }
        animator = ValueAnimator.ofFloat(start, target);
        animator.setDuration(900L);
        animator.setInterpolator(new PathInterpolator(0.25f, 1.12f, 0.4f, 1f));
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                current = (Float) animation.getAnimatedValue();
                setText(String.valueOf(Math.round(current)));
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (animator == animation) {
                    animator = null;
                    current = lastTarget;
                    setText(String.valueOf(lastTarget));
                }
            }
        });
        animator.start();
    }

    private void cancel() {
        if (animator != null) {
            ValueAnimator a = animator;
            animator = null;
            a.cancel();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancel();
        super.onDetachedFromWindow();
    }
}
