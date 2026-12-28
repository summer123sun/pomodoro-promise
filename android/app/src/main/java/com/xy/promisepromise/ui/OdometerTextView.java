// Lucian UX/UI Prompt #426 Stats · MIT License · https://lucianlabs.dev/uxui-prompt/#426
package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.util.AttributeSet;
import android.view.animation.PathInterpolator;

import androidx.appcompat.widget.AppCompatTextView;

/**
 * 统计数字：改编 lucian #426 Stats 的数字滚动 —— 数值变化时简单 count-up，
 * 保持等宽数字（tnum），并尊重系统「移除动画」（Motion.animationsEnabled）。
 */
public class OdometerTextView extends AppCompatTextView {

    private ValueAnimator animator;
    private String lastText = "";

    public OdometerTextView(Context context) {
        this(context, null);
    }

    public OdometerTextView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    /** 设置显示文本；数值变化时按 #426 思路滚动计数（非数值如「—」直接设置）。 */
    public void setNumber(String raw, boolean animate) {
        if (raw == null) raw = "";
        if (raw.equals(lastText)) return;
        cancel();
        lastText = raw;

        final Double target = parse(raw);
        final Double current = parse(getText() == null ? "" : getText().toString());
        if (!animate || target == null || !Motion.animationsEnabled(getContext())) {
            setText(raw);
            return;
        }
        final int dot = raw.indexOf('.');
        final int scale = dot < 0 ? 0 : Math.min(2, raw.length() - dot - 1);
        float start = current == null ? 0f : current.floatValue();
        animator = ValueAnimator.ofFloat(start, target.floatValue());
        animator.setDuration(900L);
        animator.setInterpolator(new PathInterpolator(0.25f, 1.12f, 0.4f, 1f));
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float v = (Float) animation.getAnimatedValue();
                if (scale > 0) {
                    setText(String.format(java.util.Locale.US, "%." + scale + "f", v));
                } else {
                    setText(String.valueOf(Math.round(v)));
                }
            }
        });
        animator.start();
    }

    private static Double parse(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty()) return null;
        try {
            return Double.valueOf(Double.parseDouble(t));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void cancel() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancel();
        super.onDetachedFromWindow();
    }
}
