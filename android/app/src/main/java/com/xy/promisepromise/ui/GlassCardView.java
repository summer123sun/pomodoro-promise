package com.xy.promisepromise.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.widget.FrameLayout;

/**
 * 玻璃卡片容器（§1「玻璃材质」+ §1.2「真实背板模糊」）。
 *
 * 绘制顺序：落影 → 背板磨砂（整页唯一一份模糊背板，按卡片圆角裁切采样）→ 半透明填充 →
 * 子内容 → 顶部高光 → 亮边。
 * 背板与填充都夹在卡片圆角内，文字始终压在最上层，不会被背景装饰遮挡。
 *
 * 与 GlassCardDrawable 的关系：材质参数全部来自 GlassCardDrawable，本类只负责
 * 「先画背板、再画内容、最后压高光与亮边」的层次顺序，以及把背板采样接进来。
 *
 * 约束：onDraw 不分配对象（Path / RectF 全部字段缓存）；动画尊重 Motion.animationsEnabled()（本类无自主动画）。
 */
public class GlassCardView extends FrameLayout {

    private final GlassCardDrawable material;
    private final RectF faceRect = new RectF();
    private final Path facePath = new Path();
    private float radiusPx;

    private GlassBackdropProvider provider;

    public GlassCardView(Context context) {
        this(context, null);
    }

    public GlassCardView(Context context, AttributeSet attrs) {
        super(context, attrs);
        material = new GlassCardDrawable(context);
        radiusPx = material.cornerRadiusPx();
        setWillNotDraw(false);
        // 落影扩散预留：左右与下沿留出扩散空间，阴影不被父容器裁掉；
        // 上沿只留 2dp——落影整体下移，卡片上沿只保留一道亮边，不出现生硬暗边。
        float d = getResources().getDisplayMetrics().density;
        setPadding(Math.round(GlassCardDrawable.SHADOW_SPREAD_X_DP * d),
                Math.round(2f * d),
                Math.round(GlassCardDrawable.SHADOW_SPREAD_X_DP * d),
                Math.round(GlassCardDrawable.SHADOW_PAD_BOTTOM_DP * d));
    }

    /** 圆角半径（dp）。 */
    public void setCornerRadiusDp(float dp) {
        float px = dp * getResources().getDisplayMetrics().density;
        if (radiusPx != px) {
            radiusPx = px;
            material.setCornerRadiusDp(dp);
            updateFace();
            invalidate();
        }
    }

    /** 绑定共享背板模糊源。 */
    public void setBackdropProvider(GlassBackdropProvider provider) {
        if (this.provider == provider) return;
        if (this.provider != null) this.provider.unregister(this);
        this.provider = provider;
        if (provider != null) provider.register(this);
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (provider != null) provider.register(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (provider != null) provider.unregister(this);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateFace();
    }

    /** 计算卡片可视矩形（视图内容区）与圆角路径。 */
    private void updateFace() {
        faceRect.set(getPaddingLeft(), getPaddingTop(),
                getWidth() - getPaddingRight(), getHeight() - getPaddingBottom());
        facePath.reset();
        if (faceRect.width() > 0 && faceRect.height() > 0) {
            facePath.addRoundRect(faceRect, radiusPx, radiusPx, Path.Direction.CW);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        updateFace();
        if (faceRect.width() <= 0 || faceRect.height() <= 0) return;
        // 1) 落影：在卡片之下，多层低 α
        material.drawShadow(canvas, faceRect, radiusPx);
        // 2) 真实背板磨砂：整页唯一一份模糊背板，按本卡圆角裁切采样
        if (provider != null) {
            int save = canvas.save();
            canvas.clipPath(facePath);
            provider.drawBackdrop(canvas, this, faceRect);
            canvas.restoreToCount(save);
        }
        // 3) 半透明玻璃填充（背景透得出来）
        material.drawFill(canvas, faceRect, radiusPx);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (faceRect.width() <= 0 || faceRect.height() <= 0) return;
        // 4) 顶部内侧白色高光 + 亮边：压在内容之上，形成玻璃厚度感
        material.drawTopLight(canvas, faceRect, radiusPx);
        material.drawRim(canvas, faceRect, radiusPx);
    }

    @Override
    public void setPressed(boolean pressed) {
        super.setPressed(pressed);
        material.setAlpha(pressed ? 234 : 255);
        invalidate();
    }
}