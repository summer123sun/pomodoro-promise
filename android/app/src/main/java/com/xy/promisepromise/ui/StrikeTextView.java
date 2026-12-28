// Lucian UX/UI Prompt #014 To-do checklist · MIT License · https://lucianlabs.dev/uxui-prompt/#014
package com.xy.promisepromise.ui;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Layout;
import android.util.AttributeSet;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 支持「删除线从左扫过」的标题（改编 lucian #014 To-do checklist）：
 * 勾选时删除线 450ms 从左向右扫过（延迟 180ms），文字颜色同步由 ink 过渡到 muted；
 * 取消勾选反向收回。系统移除动画时直接到位。
 */
public class StrikeTextView extends TextView {

    private static final long STRIKE_MS = 450L;
    private static final long STRIKE_DELAY = 180L;
    private static final long UNSTRIKE_MS = 180L;

    private final Paint strikePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArgbEvaluator colorEvaluator = new ArgbEvaluator();
    private final float density;

    private int colorInk;
    private int colorMuted;
    private float progress;
    private boolean struck;
    private ValueAnimator animator;

    public StrikeTextView(Context context) {
        this(context, null);
    }

    public StrikeTextView(Context context, AttributeSet attrs) {
        this(context, attrs, android.R.attr.textViewStyle);
    }

    public StrikeTextView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;
        strikePaint.setStyle(Paint.Style.STROKE);
        strikePaint.setStrokeWidth(1.5f * density);
        strikePaint.setStrokeCap(Paint.Cap.ROUND);
        applyThemeColors();
    }

    private void applyThemeColors() {
        Context c = getContext();
        if (c == null) return;
        colorInk = ContextCompat.getColor(c, R.color.ink);
        colorMuted = ContextCompat.getColor(c, R.color.muted_ink);
        strikePaint.setColor(colorMuted);
        applyTextColor(progress);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        applyThemeColors();
    }

    public boolean isStruck() {
        return struck;
    }

    public void setStruck(boolean struck) {
        setStruck(struck, false);
    }

    /** 设置删除线状态；animate 为 true 且系统允许动画时播放扫过 / 收回过渡。 */
    public void setStruck(boolean struck, boolean animate) {
        if (this.struck == struck) {
            if (!animate) {
                cancelAnimator();
                progress = struck ? 1f : 0f;
                applyTextColor(progress);
                invalidate();
            }
            return;
        }
        this.struck = struck;
        cancelAnimator();
        if (!animate || !Motion.animationsEnabled(getContext())) {
            progress = struck ? 1f : 0f;
            applyTextColor(progress);
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(progress, struck ? 1f : 0f);
        if (struck) {
            animator.setStartDelay(STRIKE_DELAY);
            animator.setDuration(STRIKE_MS);
        } else {
            animator.setDuration(UNSTRIKE_MS);
        }
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                progress = clamp((Float) animation.getAnimatedValue());
                applyTextColor(progress);
                invalidate();
            }
        });
        animator.start();
    }

    private void cancelAnimator() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    private static float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    private void applyTextColor(float p) {
        Object color = colorEvaluator.evaluate(clamp(p), colorInk, colorMuted);
        if (color instanceof Integer) {
            setTextColor((Integer) color);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAnimator();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (progress <= 0f) return;
        Layout layout = getLayout();
        if (layout == null || layout.getLineCount() <= 0) return;
        float left = getCompoundPaddingLeft() + layout.getLineLeft(0);
        float right = getCompoundPaddingLeft() + layout.getLineRight(0);
        if (right <= left) return;
        float y = getCompoundPaddingTop() + (layout.getLineTop(0) + layout.getLineBottom(0)) / 2f;
        float end = left + (right - left) * clamp(progress);
        canvas.drawLine(left, y, end, y, strikePaint);
    }
}
