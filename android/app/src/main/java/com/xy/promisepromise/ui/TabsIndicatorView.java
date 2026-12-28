// Lucian UX/UI Prompt #048 Swipe-linked underline tabs · MIT License · https://lucianlabs.dev/uxui-prompt/#048
// Lucian UX/UI Prompt #416 Tabs · MIT License · https://lucianlabs.dev/uxui-prompt/#416
package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.PathInterpolator;

import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 回顾四步选择器的下划线滑块（PLAN-18 §2 L1 升级为「液态玻璃滑块」）：
 * 选中切换时前缘 / 后缘以不同时长（0.62s : 0.38s）弹性伸展再追上（jelly），
 * 视觉层次：柔光光晕 → 玻璃胶囊体（tomato → tomato_dark 渐变）→ 顶部高光带 + 左侧镜面高光点 +
 * 底部内阴影 → on_primary 细亮边。使用框架 ValueAnimator，尊重系统「移除动画」；
 * 保留既有公开 API：bind(tabsRow, tabs) / setActive(index, animate)；onDraw 不分配对象；颜色仅既有 token。
 */
public class TabsIndicatorView extends View {

    private final float density;
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path barPath = new Path();
    private final RectF barRect = new RectF();
    private final RectF tmpRect = new RectF();
    private final Matrix unitMatrix = new Matrix();
    private final RadialGradient specShader;

    private final int colorTomato;
    private final int colorTomatoDark;
    private final int colorOnPrimary;
    private final int colorInk;
    private final int colorGlow;

    private final PathInterpolator easing = new PathInterpolator(0.3f, 1.25f, 0.45f, 1f);
    private View tabsRow;
    private View[] tabs;
    private ValueAnimator leftAnim;
    private ValueAnimator rightAnim;
    private int active = -1;
    private float left;
    private float right;
    private boolean placed;
    private LinearGradient bodyShader;

    public TabsIndicatorView(Context context) {
        this(context, null);
    }

    public TabsIndicatorView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        colorTomato = ContextCompat.getColor(context, R.color.tomato);
        colorTomatoDark = ContextCompat.getColor(context, R.color.tomato_dark);
        colorOnPrimary = ContextCompat.getColor(context, R.color.on_primary);
        colorInk = ContextCompat.getColor(context, R.color.ink);
        colorGlow = colorTomato;
        glowPaint.setStyle(Paint.Style.FILL);
        bodyPaint.setStyle(Paint.Style.FILL);
        hiPaint.setStyle(Paint.Style.FILL);
        specPaint.setStyle(Paint.Style.FILL);
        shadePaint.setStyle(Paint.Style.FILL);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(0.8f * density);
        specShader = new RadialGradient(0f, 0f, 1f,
                new int[]{ withAlpha(colorOnPrimary, 235), withAlpha(colorOnPrimary, 110), withAlpha(colorOnPrimary, 0) },
                new float[]{ 0f, 0.55f, 1f }, Shader.TileMode.CLAMP);
        setWillNotDraw(false);
        setAlpha(0f);
    }

    /** 绑定 Tab 行与四个 Tab 按钮（坐标基准与滑块同一父容器）。 */
    public void bind(View tabsRow, View[] tabs) {
        this.tabsRow = tabsRow;
        this.tabs = tabs;
    }

    /** 选中第 index 个 Tab；index < 0 隐藏滑块。 */
    public void setActive(final int index, final boolean animate) {
        if (tabs == null || index < 0 || index >= tabs.length) {
            cancel();
            active = -1;
            setAlpha(0f);
            return;
        }
        final View tab = tabs[index];
        if (getWidth() == 0 || tab.getWidth() == 0) {
            post(new Runnable() {
                @Override
                public void run() {
                    setActive(index, animate);
                }
            });
            return;
        }
        float inset = Math.min(dp(12), tab.getWidth() * 0.18f);
        float base = tabsRow == null ? 0f : tabsRow.getLeft();
        float targetLeft = base + tab.getLeft() + inset;
        float targetRight = base + tab.getRight() - inset;

        boolean canAnimate = animate && placed && Motion.animationsEnabled(getContext()) && active >= 0;
        cancel();
        if (!canAnimate) {
            left = targetLeft;
            right = targetRight;
            placed = true;
            active = index;
            setAlpha(1f);
            invalidate();
            return;
        }
        int dir = index > active ? 1 : -1;
        final float startLeft = left;
        final float startRight = right;
        leftAnim = ValueAnimator.ofFloat(0f, 1f);
        rightAnim = ValueAnimator.ofFloat(0f, 1f);
        leftAnim.setDuration(dir > 0 ? 620L : 380L);
        rightAnim.setDuration(dir > 0 ? 380L : 620L);
        leftAnim.setInterpolator(easing);
        rightAnim.setInterpolator(easing);
        leftAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float f = (Float) animation.getAnimatedValue();
                left = startLeft + (targetLeft - startLeft) * f;
                invalidate();
            }
        });
        rightAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float f = (Float) animation.getAnimatedValue();
                right = startRight + (targetRight - startRight) * f;
                invalidate();
            }
        });
        active = index;
        setAlpha(1f);
        leftAnim.start();
        rightAnim.start();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (h <= 0) return;
        int lightTop = blend(colorTomato, colorOnPrimary, 0.30f);
        bodyShader = new LinearGradient(0f, 0f, 0f, h,
                new int[]{ withAlpha(lightTop, 255), withAlpha(colorTomato, 255), withAlpha(colorTomatoDark, 255) },
                new float[]{ 0f, 0.42f, 1f }, Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (right <= left) return;
        final int h = getHeight();
        if (h <= 0) return;
        final float barH = Math.min(h, Math.max(dp(3.4f), h - dp(2.2f)));
        final float barTop = (h - barH) / 2f;
        final float barBottom = barTop + barH;
        final float radius = barH / 2f;
        final float barW = right - left;
        barRect.set(left, barTop, right, barBottom);

        // 柔光光晕（两层扩散胶囊）
        glowPaint.setColor(withAlpha(colorGlow, 20));
        tmpRect.set(left - dp(2.2f), barTop - dp(1.2f), right + dp(2.2f), barBottom + dp(1.2f));
        canvas.drawRoundRect(tmpRect, radius + dp(1.2f), radius + dp(1.2f), glowPaint);
        glowPaint.setColor(withAlpha(colorGlow, 34));
        tmpRect.set(left - dp(1.1f), barTop - dp(0.6f), right + dp(1.1f), barBottom + dp(0.6f));
        canvas.drawRoundRect(tmpRect, radius + dp(0.6f), radius + dp(0.6f), glowPaint);

        // 玻璃胶囊体
        barPath.reset();
        barPath.addRoundRect(barRect, radius, radius, Path.Direction.CW);
        bodyPaint.setShader(bodyShader);
        bodyPaint.setAlpha(255);
        canvas.drawPath(barPath, bodyPaint);
        bodyPaint.setShader(null);

        canvas.save();
        canvas.clipPath(barPath);
        // 顶部高光带
        hiPaint.setColor(withAlpha(colorOnPrimary, 148));
        tmpRect.set(left + radius * 0.55f, barTop + dp(0.45f), right - radius * 0.55f,
                barTop + dp(0.45f) + barH * 0.42f);
        canvas.drawRoundRect(tmpRect, barH * 0.21f, barH * 0.21f, hiPaint);
        // 左侧镜面高光点
        canvas.save();
        canvas.translate(left + barW * 0.20f, barTop + barH * 0.34f);
        canvas.scale(Math.max(1f, barW * 0.14f), Math.max(1f, barH * 0.32f));
        specPaint.setShader(specShader);
        specPaint.setAlpha(175);
        canvas.drawCircle(0f, 0f, 1f, specPaint);
        canvas.restore();
        // 底部内阴影
        shadePaint.setColor(withAlpha(colorInk, 52));
        tmpRect.set(left + radius * 0.4f, barBottom - barH * 0.34f, right - radius * 0.4f, barBottom);
        canvas.drawRoundRect(tmpRect, barH * 0.17f, barH * 0.17f, shadePaint);
        canvas.restore();

        // 细亮边
        rimPaint.setColor(withAlpha(colorOnPrimary, 128));
        canvas.drawPath(barPath, rimPaint);
    }

    private void cancel() {
        if (leftAnim != null) {
            leftAnim.cancel();
            leftAnim = null;
        }
        if (rightAnim != null) {
            rightAnim.cancel();
            rightAnim = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancel();
        super.onDetachedFromWindow();
    }

    private float dp(int value) {
        return value * density;
    }

    private float dp(float value) {
        return value * density;
    }

    private static int withAlpha(int color, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    private static int blend(int a, int b, float ratio) {
        float t = Math.max(0f, Math.min(1f, ratio));
        int r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.argb(255, r, g, bl);
    }
}
