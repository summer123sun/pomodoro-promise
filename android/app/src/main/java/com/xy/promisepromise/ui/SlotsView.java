package com.xy.promisepromise.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.xy.promisepromise.model.Slot;
import com.xy.promisepromise.model.SlotKind;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 预估格渲染（SPEC §9.2 符号系统）：
 *   □ 空心方格 / 方格内红色 X
 *   ○ 空心圆   / 圆内红色 X
 *   △ 空心三角 / 三角内红色 X
 * 渲染顺序 = slots 数组顺序（服务端保证 box -> circle -> triangle），本类不重排。
 */
public class SlotsView extends View {

    private static final float SHAPE_DP = 17f;
    private static final float GAP_DP = 6f;
    private static final int INK = Color.parseColor("#33322E");
    private static final int TOMATO = Color.parseColor("#E4572E");

    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint crossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final float shape;
    private final float gap;

    private List<Slot> slots = Collections.emptyList();

    public SlotsView(Context context) {
        this(context, null);
    }

    public SlotsView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        shape = SHAPE_DP * density;
        gap = GAP_DP * density;
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(1.8f * density);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setColor(INK);
        crossPaint.setStyle(Paint.Style.STROKE);
        crossPaint.setStrokeWidth(2.0f * density);
        crossPaint.setStrokeCap(Paint.Cap.ROUND);
        crossPaint.setColor(TOMATO);
    }

    /** 设置要渲染的预估格（保持传入顺序） */
    public void setSlots(List<Slot> value) {
        this.slots = (value == null) ? Collections.<Slot>emptyList() : new ArrayList<Slot>(value);
        setContentDescription(describe());
        requestLayout();
        invalidate();
    }

    private String describe() {
        if (slots.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (Slot s : slots) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(s.describe());
        }
        return sb.toString();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredWidth = (int) Math.ceil(slots.size() * shape + Math.max(0, slots.size() - 1) * gap);
        int desiredHeight = (int) Math.ceil(shape * 1.45f);
        setMeasuredDimension(
                resolveSize(desiredWidth, widthMeasureSpec),
                resolveSize(desiredHeight, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (slots.isEmpty()) return;
        float x = 0f;
        float top = (getHeight() - shape) / 2f;
        for (Slot slot : slots) {
            drawSlot(canvas, slot, x, top);
            x += shape + gap;
        }
    }

    private void drawSlot(Canvas canvas, Slot slot, float x, float top) {
        RectF box = new RectF(x, top, x + shape, top + shape);
        if (slot.kind == SlotKind.BOX) {
            canvas.drawRoundRect(box, 2f * density, 2f * density, strokePaint);
        } else if (slot.kind == SlotKind.CIRCLE) {
            canvas.drawOval(box, strokePaint);
        } else {
            Path path = new Path();
            path.moveTo(x + shape / 2f, top);
            path.lineTo(x + shape, top + shape);
            path.lineTo(x, top + shape);
            path.close();
            canvas.drawPath(path, strokePaint);
        }
        if (slot.hasCross()) {
            float inset = shape * 0.32f;
            canvas.drawLine(box.left + inset, box.top + inset, box.right - inset, box.bottom - inset, crossPaint);
            canvas.drawLine(box.right - inset, box.top + inset, box.left + inset, box.bottom - inset, crossPaint);
        }
    }
}
