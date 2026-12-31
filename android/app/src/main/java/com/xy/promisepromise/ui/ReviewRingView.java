package com.xy.promisepromise.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 回顾页「今日完成率」圆环（自绘）。
 *
 * 弧长按完成率走，轨道是低透明度的珊瑚色，末端不留缺口；
 * 圆心是百分比大字 + 一行说明文字，说明文字由外部给（不同卡片口径不同）。
 */
public class ReviewRingView extends View {

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint percentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();

    private int percent = 0;
    private String label = "";

    public ReviewRingView(Context context) {
        super(context);
        init();
    }

    public ReviewRingView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setColor(ContextCompat.getColor(getContext(), R.color.ring_track));

        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setColor(ContextCompat.getColor(getContext(), R.color.coral_soft));

        percentPaint.setColor(ContextCompat.getColor(getContext(), R.color.ink));
        percentPaint.setTextAlign(Paint.Align.CENTER);
        percentPaint.setFakeBoldText(true);

        labelPaint.setColor(ContextCompat.getColor(getContext(), R.color.muted_ink));
        labelPaint.setTextAlign(Paint.Align.CENTER);
    }

    /** 完成率百分比（0~100）与圆环下方的说明文字。 */
    public void setPercent(int percent, String label) {
        this.percent = Math.max(0, Math.min(100, percent));
        this.label = (label == null) ? "" : label;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float density = getResources().getDisplayMetrics().density;
        float stroke = 9f * density;
        trackPaint.setStrokeWidth(stroke);
        arcPaint.setStrokeWidth(stroke);

        float inset = stroke / 2f + 6f * density;
        float size = Math.min(getWidth(), getHeight()) - inset * 2f;
        float cx = getWidth() / 2f;
        float cy = (getHeight() - 26f * density) / 2f + 4f * density;
        arcRect.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f);

        canvas.drawArc(arcRect, -90f, 360f, false, trackPaint);
        if (percent > 0) {
            canvas.drawArc(arcRect, -90f, 360f * percent / 100f, false, arcPaint);
        }

        percentPaint.setTextSize(26f * density);
        canvas.drawText(percent + "%", cx, cy + percentPaint.getTextSize() / 3f, percentPaint);

        labelPaint.setTextSize(12f * density);
        canvas.drawText(label, cx, getHeight() - 4f * density, labelPaint);
    }
}
