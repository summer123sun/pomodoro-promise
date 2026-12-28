package com.xy.promisepromise.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 番茄数量图形（PLAN-13 G2）：按「共需 n 个番茄」绘制一排 Canvas 番茄（圆果 + 叶子 / 蒂 + 高光）。
 * 已完成（前 done 个）用 tomato 实心 + 高光；未完成用 tomato_soft 填充 + tomato_text 轮廓。
 * 首次出现逐个弹入（stagger + OvershootInterpolator）；数据变化时新增弹入 / 新完成弹跳；
 * 尊重 Motion.animationsEnabled()（关闭时直接静态终态）；detach 时取消动画。
 */
public class TomatoTokensView extends View {

    private static final float ICON_DP = 38f;
    private static final float CELL_DP = 44f;
    private static final float IDLE_PERIOD_S = 2.6f;
    private static final float IDLE_AMPLITUDE = 0.035f;
    private static final float POP_STAGGER_MS = 55f;
    private static final float POP_DURATION_MS = 260f;
    private static final long TOTAL_DURATION_MS = 620L;

    private final float density;
    private final Paint fruitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint softPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint leafPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint leafMutedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final OvershootInterpolator overshoot = new OvershootInterpolator(1.9f);

    private int total = 0;
    private int done = 0;
    private boolean initialized = false;
    private float[] scale = new float[0];
    private ValueAnimator animator;
    private ValueAnimator idleAnimator;
    private long idleStartMs;

    public TomatoTokensView(Context context) {
        this(context, null);
    }

    public TomatoTokensView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        initPaints(context);
    }

    private void initPaints(Context context) {
        int tomato = ContextCompat.getColor(context, R.color.tomato);
        int tomatoSoft = ContextCompat.getColor(context, R.color.tomato_soft);
        int tomatoText = ContextCompat.getColor(context, R.color.tomato_text);
        int card = ContextCompat.getColor(context, R.color.card);
        int ok = ContextCompat.getColor(context, R.color.ok);
        int lineStrong = ContextCompat.getColor(context, R.color.line_strong);

        fruitPaint.setStyle(Paint.Style.FILL);
        fruitPaint.setColor(tomato);
        softPaint.setStyle(Paint.Style.FILL);
        softPaint.setColor(tomatoSoft);
        outlinePaint.setStyle(Paint.Style.STROKE);
        outlinePaint.setStrokeWidth(1.4f * density);
        outlinePaint.setColor(tomatoText);
        highlightPaint.setStyle(Paint.Style.FILL);
        highlightPaint.setColor(withAlpha(card, 190));
        leafPaint.setStyle(Paint.Style.FILL);
        leafPaint.setColor(ok);
        leafMutedPaint.setStyle(Paint.Style.FILL);
        leafMutedPaint.setColor(withAlpha(lineStrong, 170));
    }

    /** 设置共需番茄数（reservedBoxes）与已完成数（usedSlots）。 */
    public void setTokens(int totalValue, int doneValue) {
        int newTotal = Math.max(0, totalValue);
        int newDone = Math.max(0, Math.min(newTotal, doneValue));
        if (initialized && newTotal == total && newDone == done) return;
        boolean first = !initialized;
        int oldTotal = total;
        int oldDone = done;
        initialized = true;
        total = newTotal;
        done = newDone;
        cancelAnim();

        boolean animate = Motion.animationsEnabled(getContext());
        boolean[] pop = new boolean[newTotal];
        boolean[] bounce = new boolean[newTotal];
        boolean any = false;
        for (int i = 0; i < newTotal; i++) {
            if (first || i >= oldTotal) {
                pop[i] = true;
                any = true;
            } else if (i >= oldDone && i < newDone) {
                bounce[i] = true;
                any = true;
            }
        }
        float[] nextScale = new float[newTotal];
        for (int i = 0; i < newTotal; i++) {
            nextScale[i] = (animate && pop[i]) ? 0f : 1f;
        }
        scale = nextScale;
        setContentDescription("共需 " + newTotal + " 个番茄，已完成 " + newDone);
        if (animate && any && newTotal > 0) {
            startAnimator(pop, bounce);
        }
        updateIdle();
        invalidate();
    }

    /** 已完成番茄的轻微待机呼吸（仅实心番茄、错峰、幅度很小；尊重动画开关）。 */
    private void updateIdle() {
        boolean shouldRun = done > 0 && isAttachedToWindow() && getVisibility() == View.VISIBLE
                && Motion.animationsEnabled(getContext());
        if (shouldRun) startIdle();
        else stopIdle();
    }

    private void startIdle() {
        if (idleAnimator != null) return;
        idleStartMs = SystemClock.uptimeMillis();
        idleAnimator = ValueAnimator.ofFloat(0f, 1f);
        idleAnimator.setDuration(1800L);
        idleAnimator.setRepeatCount(ValueAnimator.INFINITE);
        idleAnimator.setRepeatMode(ValueAnimator.RESTART);
        idleAnimator.setInterpolator(new LinearInterpolator());
        idleAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                invalidate();
            }
        });
        idleAnimator.start();
    }

    private void stopIdle() {
        if (idleAnimator != null) {
            idleAnimator.cancel();
            idleAnimator = null;
        }
    }

    private void startAnimator(final boolean[] pop, final boolean[] bounce) {
        final int count = total;
        final long duration = Math.max(TOTAL_DURATION_MS,
                (long) (POP_DURATION_MS + POP_STAGGER_MS * Math.max(0, count - 1)));
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(duration);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float elapsed = (Float) animation.getAnimatedValue() * duration;
                if (scale.length < count) return;
                for (int i = 0; i < count; i++) {
                    if (pop[i]) {
                        float p = (elapsed - i * POP_STAGGER_MS) / POP_DURATION_MS;
                        p = Math.max(0f, Math.min(1f, p));
                        scale[i] = overshoot.getInterpolation(p);
                    } else if (bounce[i]) {
                        float p = Math.max(0f, Math.min(1f, elapsed / 360f));
                        scale[i] = 1f + 0.22f * (float) Math.sin(Math.PI * p);
                    }
                }
                invalidate();
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (animator == animation) {
                    animator = null;
                    for (int i = 0; i < scale.length; i++) scale[i] = 1f;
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
        if (total <= 0 || scale.length < total) return;
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;
        float cell = Math.min(CELL_DP * density, w / total);
        float baseSize = Math.min(ICON_DP * density, cell * 0.86f);
        float rowWidth = cell * total;
        float startX = (w - rowWidth) / 2f;
        float cy = h / 2f;
        float half = baseSize / 2f;
        float idleT = (idleAnimator != null) ? (SystemClock.uptimeMillis() - idleStartMs) / 1000f : 0f;
        for (int i = 0; i < total; i++) {
            float s = scale[i];
            if (s <= 0.01f) continue;
            float breath = 1f;
            if (i < done && idleAnimator != null) {
                breath = 1f + IDLE_AMPLITUDE
                        * (float) Math.sin(2.0 * Math.PI * (idleT / IDLE_PERIOD_S - i * 0.17f));
            }
            float cx = startX + cell * (i + 0.5f);
            int save = canvas.save();
            canvas.translate(cx, cy);
            canvas.scale(s * breath, s * breath);
            drawTomato(canvas, half, i < done);
            canvas.restoreToCount(save);
        }
    }

    private void drawTomato(Canvas canvas, float half, boolean filled) {
        oval.set(-half * 0.92f, -half * 0.62f, half * 0.92f, half * 0.98f);
        if (filled) {
            canvas.drawOval(oval, fruitPaint);
            oval.set(-half * 0.56f, -half * 0.36f, -half * 0.16f, half * 0.02f);
            canvas.drawOval(oval, highlightPaint);
        } else {
            canvas.drawOval(oval, softPaint);
            canvas.drawOval(oval, outlinePaint);
        }
        Paint leaf = filled ? leafPaint : leafMutedPaint;
        canvas.save();
        canvas.translate(0f, -half * 0.60f);
        canvas.rotate(-32f);
        oval.set(-half * 0.42f, -half * 0.15f, half * 0.42f, half * 0.15f);
        canvas.drawOval(oval, leaf);
        canvas.restore();
        canvas.save();
        canvas.translate(0f, -half * 0.60f);
        canvas.rotate(32f);
        oval.set(-half * 0.42f, -half * 0.15f, half * 0.42f, half * 0.15f);
        canvas.drawOval(oval, leaf);
        canvas.restore();
        canvas.drawCircle(0f, -half * 0.62f, half * 0.13f, leaf);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateIdle();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updateIdle();
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAnim();
        stopIdle();
        super.onDetachedFromWindow();
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }
}
