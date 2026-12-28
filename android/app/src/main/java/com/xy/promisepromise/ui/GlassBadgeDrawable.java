package com.xy.promisepromise.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 行前纸感圆徽章（设置页行首图标底）。
 *
 * 层次：地面柔影 → 淡色圆底（强调色低 α，像纸面上的淡色印记）→ 底部内阴影 → 亮边（强调色细圈）→
 * 左上高光点 → 外柔光环（随 breath 呼吸）。
 *
 * 与旧版「3D 玻璃圆徽章」的区别：不再是厚底玻璃球，而是贴合纸色体系的平面淡色印记，
 * 避免与纸面卡片产生「玻璃叠纸」的违和感；颜色全部由既有 token 与强调色 alpha 派生；
 * onDraw 不分配对象（Paint / Path / RectF / Shader 字段复用）；无自带 ticker（呼吸由页面单 ambient 驱动 setBreath）。
 */
public class GlassBadgeDrawable extends Drawable {

    private final float density;
    private final int colorInk;
    private final int colorOnPrimary;

    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint facePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF ovalRect = new RectF();
    private final RectF faceRect = new RectF();
    private final Path facePath = new Path();
    private final RadialGradient glossShader;

    private RadialGradient faceShader;
    private LinearGradient shadeShader;
    private int accentColor;
    private float breath = 0.5f;
    private float cx;
    private float cy;
    private float radiusPx;
    private boolean shadersReady;
    private int alpha = 255;

    public GlassBadgeDrawable(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        colorInk = ContextCompat.getColor(context, R.color.ink);
        colorOnPrimary = ContextCompat.getColor(context, R.color.on_primary);
        accentColor = ContextCompat.getColor(context, R.color.tomato);
        shadowPaint.setStyle(Paint.Style.FILL);
        facePaint.setStyle(Paint.Style.FILL);
        shadePaint.setStyle(Paint.Style.FILL);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setStyle(Paint.Style.STROKE);
        markPaint.setStyle(Paint.Style.FILL);
        glossShader = new RadialGradient(0f, 0f, 1f,
                new int[]{ withAlpha(colorOnPrimary, 235), withAlpha(colorOnPrimary, 110), withAlpha(colorOnPrimary, 0) },
                new float[]{ 0f, 0.55f, 1f }, Shader.TileMode.CLAMP);
    }

    public void setAccentColor(int color) {
        int opaque = color | 0xFF000000;
        if (accentColor == opaque) return;
        accentColor = opaque;
        rebuild();
        invalidateSelf();
    }

    /** 待机呼吸值（0~1）：由页面单 ambient 动画驱动，调制圆底浓度与亮边 / 外光环。 */
    public void setBreath(float value) {
        float next = Math.max(0f, Math.min(1f, value));
        if (Math.abs(next - breath) < 0.008f) return;
        breath = next;
        invalidateSelf();
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        rebuild();
    }

    private void rebuild() {
        Rect b = getBounds();
        if (b == null || b.isEmpty()) {
            shadersReady = false;
            return;
        }
        cx = b.exactCenterX();
        cy = b.exactCenterY();
        radiusPx = Math.min(b.width(), b.height()) / 2f - dp(1.6f);
        if (radiusPx <= dp(2f)) {
            shadersReady = false;
            return;
        }
        faceRect.set(cx - radiusPx, cy - radiusPx, cx + radiusPx, cy + radiusPx);
        facePath.reset();
        facePath.addCircle(cx, cy, radiusPx, Path.Direction.CW);
        // 圆底：强调色向白色提亮 0.72，落在纸面上像一枚淡色印记
        int face = blend(accentColor, colorOnPrimary, 0.72f);
        faceShader = new RadialGradient(cx - radiusPx * 0.32f, cy - radiusPx * 0.38f, radiusPx * 1.8f,
                new int[]{ withAlpha(face, 255), withAlpha(face, 255), withAlpha(blend(face, colorInk, 0.10f), 255) },
                new float[]{ 0f, 0.58f, 1f }, Shader.TileMode.CLAMP);
        shadeShader = new LinearGradient(0f, cy + radiusPx * 0.18f, 0f, cy + radiusPx,
                new int[]{ withAlpha(colorInk, 0), withAlpha(colorInk, 255) },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        shadersReady = true;
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (!shadersReady) return;
        if (alpha <= 0) return;
        final float aScale = alpha / 255f;
        final float r = radiusPx;
        final float bh = Math.max(0f, Math.min(1f, breath));

        // 1) 地面柔影
        shadowPaint.setColor(withAlpha(colorInk, clampAlpha(Math.round(22f * aScale))));
        ovalRect.set(cx - r * 0.86f, cy + r * 0.46f, cx + r * 0.86f, cy + r * 1.02f);
        canvas.drawOval(ovalRect, shadowPaint);

        // 2) 淡色圆底（浓度随呼吸微变）
        facePaint.setShader(faceShader);
        facePaint.setAlpha(clampAlpha(Math.round((228f + 22f * bh) * aScale)));
        canvas.drawCircle(cx, cy, r, facePaint);
        facePaint.setShader(null);

        // 3) 底部内阴影（裁剪在圆内）
        canvas.save();
        canvas.clipPath(facePath);
        shadePaint.setShader(shadeShader);
        shadePaint.setAlpha(clampAlpha(Math.round(30f * aScale)));
        canvas.drawRect(faceRect.left, cy + r * 0.18f, faceRect.right, faceRect.bottom, shadePaint);
        shadePaint.setShader(null);
        canvas.restore();

        // 4) 亮边：强调色细圈（呼吸时更亮）
        rimPaint.setStrokeWidth(dp(1.1f));
        rimPaint.setColor(withAlpha(blend(accentColor, colorInk, 0.22f),
                clampAlpha(Math.round((78f + 44f * bh) * aScale))));
        canvas.drawCircle(cx, cy, r - dp(0.55f), rimPaint);

        // 5) 左上高光点
        markPaint.setColor(withAlpha(colorOnPrimary, clampAlpha(Math.round(190f * aScale))));
        canvas.drawCircle(cx - r * 0.34f, cy - r * 0.36f, r * 0.13f, markPaint);
        markPaint.setColor(withAlpha(colorOnPrimary, clampAlpha(Math.round(120f * aScale))));
        canvas.drawCircle(cx - r * 0.14f, cy - r * 0.50f, r * 0.065f, markPaint);

        // 6) 外柔光环（随呼吸）
        glowPaint.setStrokeWidth(dp(2.0f));
        glowPaint.setColor(withAlpha(accentColor, clampAlpha(Math.round((6f + 26f * bh) * aScale))));
        canvas.drawCircle(cx, cy + dp(0.4f), r + dp(1.1f), glowPaint);
    }

    @Override
    public void setAlpha(int alpha) {
        int next = clampAlpha(alpha);
        if (this.alpha == next) return;
        this.alpha = next;
        invalidateSelf();
    }

    @Override
    public int getAlpha() {
        return alpha;
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        // 仅使用自身 token 混色，不接受外部滤镜
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    @Override
    public int getIntrinsicWidth() {
        return Math.round(dp(36f));
    }

    @Override
    public int getIntrinsicHeight() {
        return Math.round(dp(36f));
    }

    private float dp(float value) {
        return value * density;
    }

    private static int blend(int c1, int c2, float ratio) {
        float t = Math.max(0f, Math.min(1f, ratio));
        int r = Math.round(Color.red(c1) * (1f - t) + Color.red(c2) * t);
        int g = Math.round(Color.green(c1) * (1f - t) + Color.green(c2) * t);
        int b = Math.round(Color.blue(c1) * (1f - t) + Color.blue(c2) * t);
        return Color.rgb(r, g, b);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (clampAlpha(alpha) << 24);
    }

    private static int clampAlpha(int value) {
        return Math.max(0, Math.min(255, value));
    }
}
