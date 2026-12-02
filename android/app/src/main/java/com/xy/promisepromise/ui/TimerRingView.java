package com.xy.promisepromise.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/**
 * 圆环进度计时器（自绘 View，Canvas 画弧）+ 居中倒计时 MM:SS。
 * 倒数而非正数（SPEC §9.3）。与 Web 版一致：剩余时间越多，圆环画得越长。
 */
public class TimerRingView extends View {

    private static final int INK = Color.parseColor("#33322E");
    private static final int TRACK = Color.parseColor("#E4DCCE");
    private static final int TOMATO = Color.parseColor("#E4572E");

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint clockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint kindPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();
    private final float density;

    private int totalSeconds = 25 * 60;
    private int remainingSeconds = 0;
    private String kindLabel = "专注";

    public TimerRingView(Context context) {
        this(context, null);
    }

    public TimerRingView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(7f * density);
        trackPaint.setColor(TRACK);
        barPaint.setStyle(Paint.Style.STROKE);
        barPaint.setStrokeWidth(7f * density);
        barPaint.setStrokeCap(Paint.Cap.ROUND);
        barPaint.setColor(TOMATO);
        clockPaint.setColor(INK);
        clockPaint.setTextAlign(Paint.Align.CENTER);
        clockPaint.setTextSize(34f * density);
        clockPaint.setFakeBoldText(true);
        kindPaint.setColor(Color.parseColor("#7A766C"));
        kindPaint.setTextAlign(Paint.Align.CENTER);
        kindPaint.setTextSize(13f * density);
    }

    /** 设置总长（秒）、剩余（秒）与计时类型标签 */
    public void setProgress(int totalSeconds, int remainingSeconds, String kindLabel) {
        this.totalSeconds = Math.max(1, totalSeconds);
        this.remainingSeconds = Math.max(0, remainingSeconds);
        this.kindLabel = (kindLabel == null) ? "" : kindLabel;
        setContentDescription("剩余 " + format(this.remainingSeconds));
        invalidate();
    }

    /** MM:SS */
    public static String format(int totalSeconds) {
        int s = Math.max(0, totalSeconds);
        int m = s / 60;
        int sec = s % 60;
        if (m > 99) m = 99;
        return (m < 10 ? "0" : "") + m + ":" + (sec < 10 ? "0" : "") + sec;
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

        float ratio = (totalSeconds > 0) ? ((float) remainingSeconds / totalSeconds) : 0f;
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
}
