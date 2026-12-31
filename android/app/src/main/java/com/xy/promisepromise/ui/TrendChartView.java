package com.xy.promisepromise.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 回顾页「专注趋势」柱状图（自绘）。
 *
 * 每根柱子按当天的番茄数定高，柱身是珊瑚色渐变（顶浓底淡）、圆角；
 * 没有数据的日子画一条极淡的底柱，保留节奏感。
 * 底部标签由外部给（周模式是星期，月模式是日期）。
 */
public class TrendChartView extends View {

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emptyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();

    private int[] values = new int[0];
    private String[] labels = new String[0];

    public TrendChartView(Context context) {
        super(context);
        init();
    }

    public TrendChartView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        barPaint.setColor(ContextCompat.getColor(getContext(), R.color.coral_soft));
        emptyPaint.setColor(ContextCompat.getColor(getContext(), R.color.ring_track));
        labelPaint.setColor(ContextCompat.getColor(getContext(), R.color.muted_ink));
        labelPaint.setTextAlign(Paint.Align.CENTER);
    }

    /** 各柱数值与底部标签（长度需一致）。 */
    public void setData(int[] values, String[] labels) {
        this.values = (values == null) ? new int[0] : values;
        this.labels = (labels == null) ? new String[0] : labels;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (values.length == 0) return;
        float density = getResources().getDisplayMetrics().density;
        float labelHeight = 20f * density;
        float chartTop = 6f * density;
        float chartBottom = getHeight() - labelHeight;
        int count = values.length;
        float slot = getWidth() / (float) count;
        float barWidth = Math.min(slot * 0.46f, 22f * density);
        float radius = barWidth / 2f;

        int max = 1;
        for (int v : values) {
            if (v > max) max = v;
        }

        for (int i = 0; i < count; i++) {
            float cx = slot * i + slot / 2f;
            float usable = chartBottom - chartTop;
            float height = (values[i] <= 0) ? 3f * density : usable * values[i] / max;
            barRect.set(cx - barWidth / 2f, chartBottom - height, cx + barWidth / 2f, chartBottom);
            if (values[i] <= 0) {
                canvas.drawRoundRect(barRect, radius, radius, emptyPaint);
            } else {
                barPaint.setShader(new LinearGradient(0f, barRect.top, 0f, barRect.bottom,
                        ContextCompat.getColor(getContext(), R.color.coral_soft),
                        ContextCompat.getColor(getContext(), R.color.coral_peach),
                        Shader.TileMode.CLAMP));
                canvas.drawRoundRect(barRect, radius, radius, barPaint);
                barPaint.setShader(null);
            }
            if (i < labels.length && labels[i] != null) {
                labelPaint.setTextSize(11f * density);
                canvas.drawText(labels[i], cx, getHeight() - 6f * density, labelPaint);
            }
        }
    }
}
