package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 圆环进度计时器（自绘 View，Canvas 画弧）+ 居中倒计时 MM:SS。
 * 倒数而非正数（SPEC §9.3）。与 Web 版一致：剩余时间越多，圆环画得越长。
 *
 * SPEC §15：颜色随主题（深浅两套自动切换）；剩余时间用 ValueAnimator **平滑插值**
 * （不跳变）；数字用等宽字形（每秒跳动不左右抖）；自绘控件提供无障碍朗读。
 */
public class TimerRingView extends View {

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint clockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint kindPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();
    private final float density;

    private int totalSeconds = 25 * 60;
    private int remainingSeconds = 0;
    private String kindLabel = "专注";

    /** 当前显示（插值后）的剩余比例 0~1 */
    private float shownRatio = 0f;
    private ValueAnimator ratioAnimator;

    public TimerRingView(Context context) {
        this(context, null);
    }

    public TimerRingView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(7f * density);
        barPaint.setStyle(Paint.Style.STROKE);
        barPaint.setStrokeWidth(7f * density);
        barPaint.setStrokeCap(Paint.Cap.ROUND);
        clockPaint.setTextAlign(Paint.Align.CENTER);
        clockPaint.setTextSize(34f * density);
        clockPaint.setFakeBoldText(true);
        // 等宽数字：倒计时每秒变化时不左右抖动（SPEC §15.2）
        clockPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        kindPaint.setTextAlign(Paint.Align.CENTER);
        kindPaint.setTextSize(13f * density);
        applyThemeColors();
    }

    /** 颜色随主题取（深色模式下资源自动切换，SPEC §15.1） */
    private void applyThemeColors() {
        Context c = getContext();
        if (c == null) return;
        trackPaint.setColor(ContextCompat.getColor(c, R.color.line));
        barPaint.setColor(ContextCompat.getColor(c, R.color.tomato));
        clockPaint.setColor(ContextCompat.getColor(c, R.color.ink));
        kindPaint.setColor(ContextCompat.getColor(c, R.color.muted));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        applyThemeColors();
    }

    /** 设置总长（秒）、剩余（秒）与计时类型标签 */
    public void setProgress(int totalSeconds, int remainingSeconds, String kindLabel) {
        this.totalSeconds = Math.max(1, totalSeconds);
        this.remainingSeconds = Math.max(0, remainingSeconds);
        this.kindLabel = (kindLabel == null) ? "" : kindLabel;
        setContentDescription("剩余 " + describeRemaining(this.remainingSeconds));
        animateTo(targetRatio());
        invalidate();
    }

    private float targetRatio() {
        float ratio = (totalSeconds > 0) ? ((float) remainingSeconds / totalSeconds) : 0f;
        if (ratio < 0f) ratio = 0f;
        if (ratio > 1f) ratio = 1f;
        return ratio;
    }

    /** 剩余比例平滑插值（SPEC §15.5） */
    private void animateTo(float target) {
        if (ratioAnimator != null) {
            ratioAnimator.cancel();
            ratioAnimator = null;
        }
        if (!Motion.animationsEnabled(getContext())) {
            shownRatio = target;
            invalidate();
            return;
        }
        ratioAnimator = ValueAnimator.ofFloat(shownRatio, target);
        ratioAnimator.setDuration(Motion.RING);
        ratioAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                shownRatio = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        ratioAnimator.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (ratioAnimator != null) {
            ratioAnimator.cancel();
            ratioAnimator = null;
        }
        super.onDetachedFromWindow();
    }

    /** MM:SS */
    public static String format(int totalSeconds) {
        int s = Math.max(0, totalSeconds);
        int m = s / 60;
        int sec = s % 60;
        if (m > 99) m = 99;
        return (m < 10 ? "0" : "") + m + ":" + (sec < 10 ? "0" : "") + sec;
    }

    /** 「12 分 30 秒」——无障碍朗读用 */
    public static String describeRemaining(int seconds) {
        int s = Math.max(0, seconds);
        return (s / 60) + " 分 " + (s % 60) + " 秒";
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float size = Math.min(getWidth(), getHeight());
        float stroke = 7f * density;
        float pad = stroke / 2f + 2f * density;
        float left = (getWidth() - size) / 2f + pad;
        float top = (getHeight() - size) / 2f + pad;
        arc.set(left, top, left + size - pad * 2, top + size - pad * 2);

        canvas.drawArc(arc, 0f, 360f, false, trackPaint);

        float ratio = shownRatio;
        if (ratio < 0f) ratio = 0f;
        if (ratio > 1f) ratio = 1f;
        if (ratio > 0f) {
            canvas.drawArc(arc, -90f, 360f * ratio, false, barPaint);
        }

        String clock = format(remainingSeconds);
        Paint.FontMetrics fm = clockPaint.getFontMetrics();
        float clockY = getHeight() / 2f - (fm.ascent + fm.descent) / 2f + 4f * density;
        canvas.drawText(clock, getWidth() / 2f, clockY, clockPaint);
        if (kindLabel.length() > 0) {
            canvas.drawText(kindLabel, getWidth() / 2f, clockY + 22f * density, kindPaint);
        }
    }

    /** 无障碍：朗读「剩余 12 分 30 秒」（SPEC §15.6） */
    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(TimerRingView.class.getName());
        info.setContentDescription(getContentDescription());
        info.setText(format(remainingSeconds));
    }
}
