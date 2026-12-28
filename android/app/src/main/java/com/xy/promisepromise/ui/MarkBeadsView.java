package com.xy.promisepromise.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 今日总览 · 打断珠计数（PLAN-13 G2）：内部打断（tomato）与外部打断（indigo）珠子逐个弹出，
 * 之后整体轻微呼吸脉冲（每颗相位错开）。最多绘制 10 颗；inactive（动画关闭 / 0）时静态。
 * detach 时取消动画，避免泄漏。
 */
public class MarkBeadsView extends View {

    private static final int MAX_BEADS = 10;
    private static final float BEAD_DP = 9f;
    private static final float GAP_DP = 6f;
    private static final float POP_STAGGER_MS = 55f;
    private static final float POP_DURATION_MS = 260f;
    private static final float PULSE_PERIOD_S = 2.2f;

    private final float density;
    private final Paint innerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final OvershootInterpolator overshoot = new OvershootInterpolator(2.0f);

    private int inner = 0;
    private int outer = 0;
    private int[] types = new int[0];
    private float[] pop = new float[0];
    private boolean initialized = false;
    private ValueAnimator popAnim;
    private ValueAnimator pulseAnim;

    public MarkBeadsView(Context context) {
        this(context, null);
    }

    public MarkBeadsView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        innerPaint.setStyle(Paint.Style.FILL);
        innerPaint.setColor(ContextCompat.getColor(context, R.color.tomato));
        outerPaint.setStyle(Paint.Style.FILL);
        outerPaint.setColor(ContextCompat.getColor(context, R.color.indigo));
    }

    /** 设置内部 / 外部打断数量（总数为两者之和）。 */
    public void setCounts(int innerValue, int outerValue) {
        int ni = Math.max(0, innerValue);
        int no = Math.max(0, outerValue);
        if (initialized && ni == inner && no == outer) return;
        boolean first = !initialized;
        int oldCount = types.length;
        int[] oldTypes = types;
        int[] nextTypes = new int[Math.min(MAX_BEADS, ni + no)];
        int idx = 0;
        for (int i = 0; i < ni && idx < MAX_BEADS; i++) nextTypes[idx++] = 0;
        for (int i = 0; i < no && idx < MAX_BEADS; i++) nextTypes[idx++] = 1;
        int newCount = nextTypes.length;
        float[] nextPop = new float[newCount];
        boolean[] isNew = new boolean[newCount];
        boolean anyNew = false;
        for (int i = 0; i < newCount; i++) {
            boolean same = !first && i < oldCount && oldTypes[i] == nextTypes[i];
            nextPop[i] = same ? 1f : 0f;
            isNew[i] = !same;
            if (!same) anyNew = true;
        }
        initialized = true;
        inner = ni;
        outer = no;
        types = nextTypes;
        pop = nextPop;
        cancelPop();
        boolean animate = Motion.animationsEnabled(getContext());
        if (!animate) {
            for (int i = 0; i < newCount; i++) pop[i] = 1f;
            stopPulse();
        } else {
            if (anyNew && newCount > 0) startPop(isNew, newCount);
            if (newCount > 0) startPulse();
            else stopPulse();
        }
        invalidate();
    }

    private void startPop(final boolean[] isNew, final int count) {
        final long duration = (long) (POP_DURATION_MS + POP_STAGGER_MS * Math.max(0, count - 1));
        popAnim = ValueAnimator.ofFloat(0f, 1f);
        popAnim.setDuration((long) duration);
        popAnim.setInterpolator(new LinearInterpolator());
        popAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float elapsed = (Float) animation.getAnimatedValue() * duration;
                if (pop.length < count) return;
                for (int i = 0; i < count; i++) {
                    if (!isNew[i]) continue;
                    float p = (elapsed - i * POP_STAGGER_MS) / POP_DURATION_MS;
                    p = Math.max(0f, Math.min(1f, p));
                    pop[i] = overshoot.getInterpolation(p);
                }
                invalidate();
            }
        });
        popAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (popAnim == animation) {
                    popAnim = null;
                    for (int i = 0; i < pop.length; i++) pop[i] = 1f;
                    invalidate();
                }
            }
        });
        popAnim.start();
    }

    private void cancelPop() {
        if (popAnim != null) {
            ValueAnimator a = popAnim;
            popAnim = null;
            a.cancel();
        }
    }

    private void startPulse() {
        if (pulseAnim != null) return;
        if (!Motion.animationsEnabled(getContext())) return;
        pulseAnim = ValueAnimator.ofFloat(0f, 1f);
        pulseAnim.setDuration(1800L);
        pulseAnim.setRepeatCount(ValueAnimator.INFINITE);
        pulseAnim.setRepeatMode(ValueAnimator.RESTART);
        pulseAnim.setInterpolator(new LinearInterpolator());
        pulseAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                invalidate();
            }
        });
        pulseAnim.start();
    }

    private void stopPulse() {
        if (pulseAnim != null) {
            pulseAnim.cancel();
            pulseAnim = null;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int count = types.length;
        if (count <= 0) return;
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;
        float bead = BEAD_DP * density;
        float gap = GAP_DP * density;
        if (count > 1 && w < count * bead + (count - 1) * gap) {
            gap = Math.max(0f, (w - count * bead) / (count - 1));
        }
        float cy = h / 2f;
        float t = (pulseAnim != null) ? (SystemClock.uptimeMillis() % 100000L) / 1000f : 0f;
        for (int i = 0; i < count; i++) {
            float s = pop[i];
            if (s <= 0.01f) continue;
            float breath = (pulseAnim != null)
                    ? (float) Math.sin(2.0 * Math.PI * (t / PULSE_PERIOD_S + i * 0.14f)) * 0.14f
                    : 0f;
            s *= (1f + breath);
            float cx = i * (bead + gap) + bead / 2f;
            if (cx > w) break;
            canvas.drawCircle(cx, cy, bead / 2f * s, types[i] == 0 ? innerPaint : outerPaint);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (types.length > 0 && Motion.animationsEnabled(getContext())) startPulse();
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelPop();
        stopPulse();
        super.onDetachedFromWindow();
    }
}
