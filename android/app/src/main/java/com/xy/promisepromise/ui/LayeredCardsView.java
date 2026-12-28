// Lucian UX/UI Prompt #053 Swipeable card stack · MIT License · https://lucianlabs.dev/uxui-prompt/#053
package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.widget.FrameLayout;

import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 3D 层叠卡外观（PLAN-9 §3 / 步骤 B；改编 lucian #053 的层叠几何，零新依赖）。
 *
 * 子 View 0 = 前景卡（XML 里放在本容器内、bottomMargin 预留约 28dp 给后卡露出）；
 * onDraw 在前景卡背后画两张浅色后卡：
 *   近层：缩放 0.95 / 绕底边中点旋转 -3° / 下移 7dp / 满透明度；
 *   远层：缩放 0.90×0.98 / 旋转 +4.2° / 下移 14dp / 190 alpha。
 * 两张后卡颜色由 setBackColors(near, far) 指定（走 @color/tile_* token）。
 * playStackIn()：入场时后卡从收拢（fan 0.55）弹性展开到 1（≈480ms spring），尊重系统「移除动画」。
 * 仅负责展示层叠外观，不拦截触摸（点击由前景卡内的按钮 / 整卡监听处理）。
 */
public class LayeredCardsView extends FrameLayout {

    private final Paint backPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF layerRect = new RectF();
    private final float density;

    private int nearColorRes = R.color.tile_indigo;
    private int farColorRes = R.color.tile_teal;
    /** 后卡展开程度：0 = 完全收拢，1 = 展开到设计位置（可动画） */
    private float fan = 1f;
    private ValueAnimator fanAnimator;

    public LayeredCardsView(Context context) {
        this(context, null);
    }

    public LayeredCardsView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
        backPaint.setStyle(Paint.Style.FILL);
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStrokeWidth(Math.max(1f, density));
        edgePaint.setColor(ContextCompat.getColor(context, R.color.glass_stroke));
    }

    /** 两层层叠后卡的颜色（近层 / 远层，@color/tile_* token）。 */
    public void setBackColors(int nearRes, int farRes) {
        this.nearColorRes = nearRes;
        this.farColorRes = farRes;
        invalidate();
    }

    /** 设置后卡展开程度（0~1）。 */
    public void setFan(float value) {
        fan = Math.max(0f, Math.min(1f, value));
        invalidate();
    }

    /** 层叠卡入场：后卡从收拢弹性展开，只播一次；系统关闭动画时直接落位。 */
    public void playStackIn() {
        if (!Motion.animationsEnabled(getContext())) {
            fan = 1f;
            invalidate();
            return;
        }
        if (fanAnimator != null) {
            fanAnimator.cancel();
        }
        fan = 0.55f;
        fanAnimator = ValueAnimator.ofFloat(0.55f, 1f);
        fanAnimator.setDuration(480L);
        fanAnimator.setInterpolator(Motion.springInterpolator());
        fanAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                fan = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        fanAnimator.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (fanAnimator != null) {
            fanAnimator.cancel();
            fanAnimator = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getChildCount() == 0) return;
        View fg = getChildAt(0);
        if (fg == null || fg.getWidth() <= 0 || fg.getHeight() <= 0) return;
        layerRect.set(fg.getLeft(), fg.getTop(), fg.getRight(), fg.getBottom());
        final float cx = layerRect.centerX();
        final float baseY = layerRect.bottom;
        final float radius = 24f * density;
        // 远层（+4.2°，缩 0.90，下移 14dp，略透明）
        drawLayer(canvas, cx, baseY, radius, farColorRes, 0.90f, 0.98f, 4.2f, 14f, 190);
        // 近层（-3°，缩 0.95，下移 7dp）
        drawLayer(canvas, cx, baseY, radius, nearColorRes, 0.95f, 1.0f, -3.0f, 7f, 255);
    }

    private void drawLayer(Canvas canvas, float cx, float baseY, float radius, int colorRes,
                           float targetScaleX, float targetScaleY, float targetRotDeg,
                           float offsetDp, int alpha) {
        float scaleX = 1f - (1f - targetScaleX) * fan;
        float scaleY = 1f - (1f - targetScaleY) * fan;
        backPaint.setColor(ContextCompat.getColor(getContext(), colorRes));
        backPaint.setAlpha(alpha);
        canvas.save();
        canvas.translate(0f, offsetDp * density * fan);
        canvas.rotate(targetRotDeg * fan, cx, baseY);
        canvas.scale(scaleX, scaleY, cx, baseY);
        canvas.drawRoundRect(layerRect, radius, radius, backPaint);
        canvas.drawRoundRect(layerRect, radius, radius, edgePaint);
        canvas.restore();
    }
}
