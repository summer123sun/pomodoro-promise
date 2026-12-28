package com.xy.promisepromise.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 票根纸面 Drawable（PLAN-11 §1 / §3 / E1）。
 *
 * 绘制：柔和投影（多层低透明度圆角矩形近似）→ 圆角 22dp 纸面（纯色或渐变）→
 * 垂直比例 tearFraction 处左右半圆撕口（Path.op DIFFERENCE 挖空）→ 撕口之间虚线撕痕 →
 * 可选底部锯齿 → 可选顶部高光描边。所有颜色来自 R.color.* 或调用方传入的 R.color 值，
 * 透明度统一用 Paint.setAlpha 计算，禁止硬编码 hex 颜色。
 */
public class TicketDrawable extends Drawable {

    private final float density;
    private final Paint paperPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dashPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint depthPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path bodyPath = new Path();
    private final Path cutPath = new Path();
    private final RectF paperRect = new RectF();
    private final RectF tempRect = new RectF();

    private final int shadowColor;
    private final int highlightColor;
    private final int contactShadowColor;
    private final int ambientShadowColor;
    private final int ambientOuterShadowColor;
    private final int surfaceTopColor;
    private final int surfaceBottomColor;
    private final int bottomShadeColor;
    private final int bottomEdgeColor;
    private final float cornerRadiusPx;
    private final float depthBottomPadPx;
    private float tearFraction = 0.68f;
    private float tearRadiusPx;
    private float dashInsetPx;
    private float shadowPadPx;
    private float tearY = -1f;
    private boolean notchesEnabled = true;
    private boolean jagged = false;
    private boolean shadowEnabled = true;
    private boolean highlightEnabled = false;
    private boolean depthEnabled = false;
    private float liftDp = 6f;
    private LinearGradient surfaceShader;
    private LinearGradient bottomShadeShader;
    private boolean gradient = false;
    private boolean dirty = true;
    private int paperColor;
    private int gradientStart;
    private int gradientEnd;
    private int dashColor;
    private int edgeColor;
    private int alpha = 255;

    public TicketDrawable(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        cornerRadiusPx = 22f * density;
        tearRadiusPx = 9f * density;
        dashInsetPx = 14f * density;
        shadowPadPx = 3f * density;
        paperColor = ContextCompat.getColor(context, R.color.card);
        dashColor = ContextCompat.getColor(context, R.color.line_strong);
        edgeColor = ContextCompat.getColor(context, R.color.line);
        shadowColor = ContextCompat.getColor(context, R.color.glass_shadow);
        highlightColor = ContextCompat.getColor(context, R.color.glass_hi);
        int scrimColor = ContextCompat.getColor(context, R.color.scrim);
        int lineStrong = ContextCompat.getColor(context, R.color.line_strong);
        int cardColor = ContextCompat.getColor(context, R.color.card);
        int tileTomato = ContextCompat.getColor(context, R.color.tile_tomato);
        contactShadowColor = withAlpha(scrimColor, 78);
        ambientShadowColor = withAlpha(scrimColor, 44);
        ambientOuterShadowColor = withAlpha(scrimColor, 22);
        surfaceTopColor = withAlpha(cardColor, 72);
        surfaceBottomColor = withAlpha(tileTomato, 66);
        bottomShadeColor = withAlpha(lineStrong, 46);
        bottomEdgeColor = withAlpha(lineStrong, 84);
        depthBottomPadPx = 8f * density;
        paperPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setStyle(Paint.Style.FILL);
        dashPaint.setStyle(Paint.Style.STROKE);
        dashPaint.setStrokeWidth(1f * density);
        dashPaint.setPathEffect(new DashPathEffect(new float[]{ 4f * density, 4f * density }, 0f));
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStrokeWidth(1f * density);
    }

    /** 纯色纸面（参数为 ContextCompat.getColor 取得的颜色值）。 */
    public TicketDrawable setPaperColor(int color) {
        paperColor = color;
        gradient = false;
        dirty = true;
        invalidateSelf();
        return this;
    }

    /** 渐变纸面（如 deep → deep_2），角度为左上到右下。 */
    public TicketDrawable setGradient(int startColor, int endColor) {
        gradientStart = startColor;
        gradientEnd = endColor;
        gradient = true;
        dirty = true;
        invalidateSelf();
        return this;
    }

    public TicketDrawable setTearFraction(float fraction) {
        if (fraction != tearFraction) {
            tearFraction = fraction;
            dirty = true;
            invalidateSelf();
        }
        return this;
    }

    public TicketDrawable setTearRadiusDp(float dp) {
        tearRadiusPx = Math.max(0f, dp) * density;
        dirty = true;
        invalidateSelf();
        return this;
    }

    public TicketDrawable setDashInsetDp(float dp) {
        dashInsetPx = Math.max(0f, dp) * density;
        invalidateSelf();
        return this;
    }

    public TicketDrawable setDashColor(int color) {
        dashColor = color;
        invalidateSelf();
        return this;
    }

    public TicketDrawable setEdgeColor(int color) {
        edgeColor = color;
        invalidateSelf();
        return this;
    }

    public TicketDrawable setNotchesEnabled(boolean enabled) {
        notchesEnabled = enabled;
        dirty = true;
        invalidateSelf();
        return this;
    }

    public TicketDrawable setJagged(boolean enabled) {
        jagged = enabled;
        dirty = true;
        invalidateSelf();
        return this;
    }

    public TicketDrawable setShadowEnabled(boolean enabled) {
        shadowEnabled = enabled;
        dirty = true;
        invalidateSelf();
        return this;
    }

    public TicketDrawable setHighlightEnabled(boolean enabled) {
        highlightEnabled = enabled;
        invalidateSelf();
        return this;
    }

    /**
     * PLAN-14 §1.2：启用深度纸面（近距 contact + 远距 ambient 两层投影 + 纸面垂直渐变 +
     * 顶部 1dp 内高光 + 底部纸厚边缘线）。默认关闭，保持其他页面既有观感。
     * 深度模式纸面左右 / 顶部内边距维持 3dp（纸宽与标题位置不变），底部内边距扩大到 8dp
     * 容纳投影（纸面底边略上移，投影全部画在视图边界内，不会被父容器裁切）。
     */
    public TicketDrawable setDepthEnabled(boolean enabled) {
        if (depthEnabled != enabled) {
            depthEnabled = enabled;
            dirty = true;
            invalidateSelf();
        }
        return this;
    }

    public boolean isDepthEnabled() {
        return depthEnabled;
    }

    /** 深度模式悬浮高度（dp，2~6.5dp）：控制远距 ambient 投影偏移，默认 6dp。 */
    public TicketDrawable setLift(float dp) {
        float next = Math.max(2f, Math.min(6.5f, dp));
        if (liftDp != next) {
            liftDp = next;
            invalidateSelf();
        }
        return this;
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        rebuild();
    }

    private void rebuild() {
        dirty = false;
        Rect b = getBounds();
        if (b == null || b.isEmpty()) {
            bodyPath.reset();
            tearY = -1f;
            return;
        }
        float pad = shadowEnabled ? shadowPadPx : 0f;
        float bottomPad = shadowEnabled ? (depthEnabled ? depthBottomPadPx : shadowPadPx) : 0f;
        paperRect.set(b.left + pad, b.top + pad, b.right - pad, b.bottom - bottomPad);
        bodyPath.reset();
        surfaceShader = null;
        bottomShadeShader = null;
        tearY = -1f;
        if (paperRect.width() <= 0f || paperRect.height() <= 0f) return;
        bodyPath.addRoundRect(paperRect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW);
        if (notchesEnabled && tearFraction > 0f && tearFraction < 1f) {
            tearY = paperRect.top + paperRect.height() * tearFraction;
            cutPath.reset();
            cutPath.addCircle(paperRect.left, tearY, tearRadiusPx, Path.Direction.CW);
            cutPath.addCircle(paperRect.right, tearY, tearRadiusPx, Path.Direction.CW);
            bodyPath.op(cutPath, Path.Op.DIFFERENCE);
        }
        if (jagged) {
            float toothW = 8f * density;
            float toothH = 4f * density;
            int count = Math.max(1, Math.round(paperRect.width() / toothW));
            float step = paperRect.width() / count;
            float bottom = paperRect.bottom;
            cutPath.reset();
            for (int i = 0; i < count; i++) {
                float x0 = paperRect.left + step * i;
                float x1 = x0 + step * 0.5f;
                float x2 = x0 + step;
                cutPath.moveTo(x0, bottom + density);
                cutPath.lineTo(x1, bottom - toothH);
                cutPath.lineTo(x2, bottom + density);
                cutPath.close();
            }
            bodyPath.op(cutPath, Path.Op.DIFFERENCE);
        }
        if (depthEnabled && paperRect.width() > 0f && paperRect.height() > 0f) {
            surfaceShader = new LinearGradient(paperRect.left, paperRect.top, paperRect.left, paperRect.bottom,
                    new int[]{ surfaceTopColor, withAlpha(surfaceTopColor, 0), surfaceBottomColor },
                    new float[]{ 0f, 0.46f, 1f }, Shader.TileMode.CLAMP);
            bottomShadeShader = new LinearGradient(0f, paperRect.bottom - 4f * density, 0f, paperRect.bottom,
                    withAlpha(bottomShadeColor, 0), bottomShadeColor, Shader.TileMode.CLAMP);
        }
    }

    private void drawDepthShadow(Canvas canvas, int a) {
        int save = canvas.save();
        canvas.clipRect(getBounds());
        float liftPx = liftDp * density;
        float remaining = Math.max(0.6f * density, depthBottomPadPx - liftPx);
        float ambientGrow = Math.min(1.8f * density, remaining);
        float innerGrow = ambientGrow * 0.55f;
        float innerDy = liftPx * 0.9f;
        float contactGrow = 1.0f * density;
        float contactDy = Math.min(2.0f * density, liftPx * 0.34f);

        shadowPaint.setColor(contactShadowColor);
        shadowPaint.setAlpha(clampAlpha(Math.round(Color.alpha(contactShadowColor) * (a / 255f))));
        tempRect.set(paperRect.left - contactGrow, paperRect.top - contactGrow * 0.3f + contactDy,
                paperRect.right + contactGrow, paperRect.bottom + contactGrow + contactDy);
        canvas.drawRoundRect(tempRect, cornerRadiusPx + contactGrow, cornerRadiusPx + contactGrow, shadowPaint);

        shadowPaint.setColor(ambientShadowColor);
        shadowPaint.setAlpha(clampAlpha(Math.round(Color.alpha(ambientShadowColor) * (a / 255f))));
        tempRect.set(paperRect.left - innerGrow, paperRect.top - innerGrow * 0.25f + innerDy,
                paperRect.right + innerGrow, paperRect.bottom + innerGrow + innerDy);
        canvas.drawRoundRect(tempRect, cornerRadiusPx + innerGrow, cornerRadiusPx + innerGrow, shadowPaint);

        shadowPaint.setColor(ambientOuterShadowColor);
        shadowPaint.setAlpha(clampAlpha(Math.round(Color.alpha(ambientOuterShadowColor) * (a / 255f))));
        tempRect.set(paperRect.left - ambientGrow, paperRect.top - ambientGrow * 0.25f + liftPx,
                paperRect.right + ambientGrow, paperRect.bottom + ambientGrow + liftPx);
        canvas.drawRoundRect(tempRect, cornerRadiusPx + ambientGrow, cornerRadiusPx + ambientGrow, shadowPaint);
        canvas.restoreToCount(save);
    }

    private void drawDepthSurface(Canvas canvas, int a) {
        if (surfaceShader == null) return;
        int save = canvas.save();
        canvas.clipPath(bodyPath);
        depthPaint.setShader(surfaceShader);
        depthPaint.setAlpha(a);
        canvas.drawRect(paperRect, depthPaint);
        if (bottomShadeShader != null) {
            depthPaint.setShader(bottomShadeShader);
            depthPaint.setAlpha(Math.round(a * 0.9f));
            canvas.drawRect(paperRect.left, paperRect.bottom - 4f * density, paperRect.right, paperRect.bottom, depthPaint);
        }
        depthPaint.setShader(null);
        depthPaint.setColor(bottomEdgeColor);
        depthPaint.setAlpha(Math.round(a * 0.9f));
        depthPaint.setStrokeWidth(1.2f * density);
        float edgeInset = cornerRadiusPx * 0.55f;
        canvas.drawLine(paperRect.left + edgeInset, paperRect.bottom - 1.1f * density,
                paperRect.right - edgeInset, paperRect.bottom - 1.1f * density, depthPaint);
        canvas.restoreToCount(save);
    }

    private static int clampAlpha(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (getBounds().isEmpty()) return;
        if (dirty) rebuild();
        if (bodyPath.isEmpty()) return;
        final int a = alpha;
        if (depthEnabled) {
            drawDepthShadow(canvas, a);
        } else if (shadowEnabled) {
            shadowPaint.setColor(shadowColor);
            int baseAlpha = Color.alpha(shadowColor);
            float dy = 1.5f * density;
            for (int i = 0; i < 3; i++) {
                float grow = (0.5f + i * 1.6f) * density;
                tempRect.set(paperRect.left - grow, paperRect.top - grow * 0.25f + dy,
                        paperRect.right + grow, paperRect.bottom + grow * 0.55f + dy);
                int layerAlpha = Math.round(baseAlpha * (a / 255f) * (0.85f / (i + 1.2f)));
                shadowPaint.setAlpha(Math.max(0, Math.min(255, layerAlpha)));
                canvas.drawRoundRect(tempRect, cornerRadiusPx + grow, cornerRadiusPx + grow, shadowPaint);
            }
        }
        if (gradient) {
            paperPaint.setShader(new LinearGradient(paperRect.left, paperRect.top,
                    paperRect.right, paperRect.bottom, gradientStart, gradientEnd, Shader.TileMode.CLAMP));
        } else {
            paperPaint.setShader(null);
            paperPaint.setColor(paperColor);
        }
        paperPaint.setAlpha(a);
        canvas.drawPath(bodyPath, paperPaint);
        paperPaint.setShader(null);
        if (depthEnabled) {
            drawDepthSurface(canvas, a);
        }

        if (tearY > 0f) {
            float startX = paperRect.left + tearRadiusPx + dashInsetPx;
            float endX = paperRect.right - tearRadiusPx - dashInsetPx;
            if (endX > startX) {
                dashPaint.setColor(dashColor);
                dashPaint.setAlpha(Math.round(a * 0.85f));
                canvas.drawLine(startX, tearY, endX, tearY, dashPaint);
            }
        }
        if (highlightEnabled) {
            edgePaint.setColor(highlightColor);
            edgePaint.setAlpha(Math.round(a * (depthEnabled ? 0.85f : 0.7f)));
            canvas.save();
            canvas.clipPath(bodyPath);
            float inset = (depthEnabled ? 1f : 1.5f) * density;
            canvas.drawLine(paperRect.left + cornerRadiusPx, paperRect.top + inset,
                    paperRect.right - cornerRadiusPx, paperRect.top + inset, edgePaint);
            canvas.restore();
        }
        edgePaint.setColor(edgeColor);
        edgePaint.setAlpha(a);
        canvas.drawPath(bodyPath, edgePaint);
    }

    @Override
    public void getOutline(@NonNull Outline outline) {
        if (depthEnabled && !paperRect.isEmpty()) {
            outline.setRoundRect(Math.round(paperRect.left), Math.round(paperRect.top),
                    Math.round(paperRect.right), Math.round(paperRect.bottom), cornerRadiusPx);
            return;
        }
        Rect b = getBounds();
        outline.setRoundRect(b.left, b.top, b.right, b.bottom, cornerRadiusPx);
    }

    @Override
    public void setAlpha(int alpha) {
        this.alpha = Math.max(0, Math.min(255, alpha));
        invalidateSelf();
    }

    @Override
    public int getAlpha() {
        return alpha;
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paperPaint.setColorFilter(colorFilter);
        dashPaint.setColorFilter(colorFilter);
        edgePaint.setColorFilter(colorFilter);
        depthPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
