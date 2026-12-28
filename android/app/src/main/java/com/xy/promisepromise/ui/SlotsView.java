package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;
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
 * 渲染顺序 = slots 数组顺序（本地引擎保证 box -> circle -> triangle），本类不重排。
 *
 * SPEC §15：颜色随主题；新画出的 X 用 150ms 缩放 + 透明度动画；
 * 自绘控件朗读「已完成 3 个番茄钟，还剩 2 格」。
 */
public class SlotsView extends View {

    private static final float SHAPE_DP = 17f;
    private static final float GAP_DP = 6f;

    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint crossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 深色卡上使用浅色笔迹（on_deep 描边 + tile_tomato 的 X），默认浅底用 ink / tomato。 */
    private boolean onDeep = false;
    private final float density;
    private final float shape;
    private final float gap;

    private List<Slot> slots = Collections.emptyList();
    /** 每个格子 X 的显示进度 0~1（用于 150ms 缩放动画） */
    private float[] crossProgress = new float[0];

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
        crossPaint.setStyle(Paint.Style.STROKE);
        crossPaint.setStrokeWidth(2.0f * density);
        crossPaint.setStrokeCap(Paint.Cap.ROUND);
        applyThemeColors();
    }

    private void applyThemeColors() {
        Context c = getContext();
        if (c == null) return;
        strokePaint.setColor(ContextCompat.getColor(c, onDeep ? R.color.on_deep : R.color.ink));
        crossPaint.setColor(ContextCompat.getColor(c, onDeep ? R.color.tile_tomato : R.color.tomato));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        applyThemeColors();
    }

    /** 是否画在深蓝灰重点卡上（on_deep 描边 + tile_tomato 的 X；浅色卡保持 ink / tomato）。 */
    public void setOnDeep(boolean value) {
        if (this.onDeep == value) return;
        this.onDeep = value;
        applyThemeColors();
        invalidate();
    }

    /** 设置要渲染的预估格（保持传入顺序） */
    public void setSlots(List<Slot> value) {
        List<Slot> next = (value == null) ? Collections.<Slot>emptyList() : new ArrayList<Slot>(value);
        List<Slot> previous = this.slots;
        this.slots = next;

        float[] progress = new float[next.size()];
        for (int i = 0; i < next.size(); i++) {
            boolean wasCrossed = i < previous.size() && previous.get(i) != null && previous.get(i).hasCross();
            progress[i] = next.get(i).hasCross() ? (wasCrossed ? 1f : 0f) : 0f;
        }
        this.crossProgress = progress;
        // 新画出的 X：150ms 缩放 + 透明度（SPEC §15.5）
        for (int i = 0; i < next.size(); i++) {
            if (!next.get(i).hasCross()) continue;
            if (progress[i] >= 1f) continue;
            animateCross(i);
        }

        setContentDescription(describe());
        requestLayout();
        invalidate();
    }

    private void animateCross(final int index) {
        if (!Motion.animationsEnabled(getContext())) {
            if (index < crossProgress.length) crossProgress[index] = 1f;
            invalidate();
            return;
        }
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(Motion.MARK);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                if (index < crossProgress.length) {
                    crossProgress[index] = (Float) animation.getAnimatedValue();
                }
                invalidate();
            }
        });
        animator.start();
    }

    /** 「已完成 3 个番茄钟，还剩 2 格」——无障碍朗读用 */
    private String describe() {
        if (slots.isEmpty()) return "";
        int done = 0;
        for (Slot s : slots) {
            if (s.hasCross()) done++;
        }
        int left = slots.size() - done;
        if (done == 0) return "还剩 " + left + " 格";
        if (left == 0) return "已完成 " + done + " 个番茄钟";
        return "已完成 " + done + " 个番茄钟，还剩 " + left + " 格";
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
        for (int i = 0; i < slots.size(); i++) {
            drawSlot(canvas, slots.get(i), x, top, i);
            x += shape + gap;
        }
    }

    private void drawSlot(Canvas canvas, Slot slot, float x, float top, int index) {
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
            float p = (index < crossProgress.length) ? crossProgress[index] : 1f;
            if (p <= 0f) return;
            float inset = shape * 0.32f;
            float cx = box.centerX();
            float cy = box.centerY();
            // 150ms 内从 0.6 缩放到 1，同时透明度 0 -> 1
            float scale = 0.6f + 0.4f * p;
            float half = (box.width() / 2f - inset) * scale;
            int alpha = (int) (255 * p);
            crossPaint.setAlpha(alpha);
            canvas.drawLine(cx - half, cy - half, cx + half, cy + half, crossPaint);
            canvas.drawLine(cx + half, cy - half, cx - half, cy + half, crossPaint);
            crossPaint.setAlpha(255);
        }
    }

    /** 无障碍：朗读「已完成 3 个番茄钟，还剩 2 格」（SPEC §15.6） */
    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(SlotsView.class.getName());
        info.setContentDescription(getContentDescription());
    }
}
