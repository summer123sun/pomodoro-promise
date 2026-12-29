// Lucian UX/UI Prompt #014 To-do checklist · MIT License · https://lucianlabs.dev/uxui-prompt/#014
package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.util.AttributeSet;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 清单行勾选圆（改编 lucian #014 To-do checklist）：
 * 未选中 = 细线圆圈；勾选时 tomato 圆填满（450ms 回弹），随后对勾 350ms 描出（延迟 120ms）。
 * 触控目标由布局给足 48dp；自身实现 Checkable 与无障碍朗读；系统移除动画时直接到位。
 */
public class TodoCheckView extends View implements android.widget.Checkable {

    public interface OnCheckedChangeListener {
        void onCheckedChanged(TodoCheckView view, boolean isChecked);
    }

    private static final long FILL_MS = 450L;
    private static final long CHECK_MS = 350L;
    private static final long CHECK_DELAY = 120L;

    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint checkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path checkPath = new Path();
    private final Path partialPath = new Path();
    private final PathMeasure measure = new PathMeasure();
    private final float density;
    private final float checkLength;

    private boolean checked;
    private float fillProgress;
    private float checkProgress;
    private ValueAnimator fillAnimator;
    private ValueAnimator checkAnimator;
    private OnCheckedChangeListener listener;

    /**
     * 勾选配色覆盖（-1 表示沿用主题默认）。
     * 清单页任务卡按状态改配色：已完成绿底白勾、未完成浅描边空心圈（见 ListFragment.bindTaskRow）。
     */
    private int fillColorOverride = -1;
    private int ringColorOverride = -1;
    private int checkColorOverride = -1;

    public TodoCheckView(Context context) {
        this(context, null);
    }

    public TodoCheckView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public TodoCheckView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;
        setClickable(true);
        setFocusable(true);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(1.6f * density);
        fillPaint.setStyle(Paint.Style.FILL);
        checkPaint.setStyle(Paint.Style.STROKE);
        checkPaint.setStrokeWidth(2.2f * density);
        checkPaint.setStrokeCap(Paint.Cap.ROUND);
        checkPaint.setStrokeJoin(Paint.Join.ROUND);
        // 对勾路径取自 #014 的 26x26 viewBox：M7.5 13.5 l3.8 3.8 l7.4 -8
        checkPath.moveTo(7.5f, 13.5f);
        checkPath.lineTo(11.3f, 17.3f);
        checkPath.lineTo(18.7f, 9.3f);
        measure.setPath(checkPath, false);
        checkLength = Math.max(1f, measure.getLength());
        applyThemeColors();
    }

    private void applyThemeColors() {
        Context c = getContext();
        if (c == null) return;
        // 覆盖色以 -1 表示「沿用主题默认」：颜色值带 alpha 时有符号为负，
        // 因此这里用 != -1 判断，不能用 >= 0（否则带 alpha 的覆盖色会被忽略）
        ringPaint.setColor(ringColorOverride != -1
                ? ringColorOverride : ContextCompat.getColor(c, R.color.line_strong));
        fillPaint.setColor(fillColorOverride != -1
                ? fillColorOverride : ContextCompat.getColor(c, R.color.tomato));
        checkPaint.setColor(checkColorOverride != -1
                ? checkColorOverride : ContextCompat.getColor(c, R.color.on_primary));
    }

    /**
     * 自定义勾选配色：填充（已选中的实心圆）/ 描边（外圈线）/ 对勾。
     * 传 -1 的项沿用主题默认；设置后立即生效（含刚 attach 的情况）。
     */
    public void setCheckedColors(int fill, int ring, int check) {
        fillColorOverride = fill;
        ringColorOverride = ring;
        checkColorOverride = check;
        applyThemeColors();
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        applyThemeColors();
    }

    public void setOnCheckedChangeListener(OnCheckedChangeListener listener) {
        this.listener = listener;
    }

    @Override
    public boolean isChecked() {
        return checked;
    }

    @Override
    public void setChecked(boolean checked) {
        setChecked(checked, false);
    }

    /** 设置勾选状态；animate 为 true 且系统允许动画时播放填充 / 打勾过渡。 */
    public void setChecked(boolean checked, boolean animate) {
        if (this.checked == checked) {
            if (!animate) {
                cancelAnimators();
                fillProgress = checked ? 1f : 0f;
                checkProgress = checked ? 1f : 0f;
                invalidate();
            }
            return;
        }
        this.checked = checked;
        cancelAnimators();
        if (!animate || !Motion.animationsEnabled(getContext())) {
            fillProgress = checked ? 1f : 0f;
            checkProgress = checked ? 1f : 0f;
            invalidate();
            return;
        }
        final float target = checked ? 1f : 0f;
        fillAnimator = ValueAnimator.ofFloat(fillProgress, target);
        fillAnimator.setDuration(checked ? FILL_MS : 200L);
        fillAnimator.setInterpolator(checked
                ? new OvershootInterpolator(1.6f) : new DecelerateInterpolator());
        fillAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                fillProgress = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        checkAnimator = ValueAnimator.ofFloat(checkProgress, target);
        checkAnimator.setDuration(checked ? CHECK_MS : 150L);
        checkAnimator.setInterpolator(new DecelerateInterpolator());
        if (checked) {
            checkAnimator.setStartDelay(CHECK_DELAY);
        }
        checkAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                checkProgress = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        fillAnimator.start();
        checkAnimator.start();
    }

    @Override
    public void toggle() {
        setChecked(!checked, true);
    }

    @Override
    public boolean performClick() {
        toggle();
        boolean handled = super.performClick();
        if (listener != null) {
            listener.onCheckedChanged(this, checked);
        }
        return handled;
    }

    private void cancelAnimators() {
        if (fillAnimator != null) {
            fillAnimator.cancel();
            fillAnimator = null;
        }
        if (checkAnimator != null) {
            checkAnimator.cancel();
            checkAnimator = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAnimators();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float radius = 12f * density;
        float stroke = ringPaint.getStrokeWidth();
        float ringRadius = radius - stroke / 2f;

        canvas.drawCircle(cx, cy, ringRadius, ringPaint);

        float fill = Math.max(0f, Math.min(1f, fillProgress));
        if (fill > 0f) {
            canvas.drawCircle(cx, cy, ringRadius * fill, fillPaint);
            float draw = Math.max(0f, Math.min(1f, checkProgress));
            if (draw > 0f) {
                float scale = (radius * 2f) / 26f;
                canvas.save();
                canvas.translate(cx - 13f * scale, cy - 13f * scale);
                canvas.scale(scale, scale);
                partialPath.reset();
                measure.getSegment(0f, checkLength * draw, partialPath, true);
                canvas.drawPath(partialPath, checkPaint);
                canvas.restore();
            }
        }
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.CheckBox");
        info.setCheckable(true);
        info.setChecked(checked);
    }
}
