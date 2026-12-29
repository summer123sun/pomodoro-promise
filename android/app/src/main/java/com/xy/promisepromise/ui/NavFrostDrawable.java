package com.xy.promisepromise.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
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
 * 底栏毛玻璃层（本轮视觉收敛 · 需求 A）。
 *
 * 形状：通栏圆角矩形。面板在视图内左右各内缩 nav_frost_inset（14dp），贴系统导航条上方；
 * 顶部圆角 24dp、底部圆角 30dp（底部略大）。层序由后到前：
 *   柔和外落影（3 层低 α 叠）→ 半透明浅色玻璃填充（白 + 极淡蓝微染，保持通透，底栏下方内容隐约可见）
 *   → 磨砂颗粒（128px tile + BitmapShader，ink / line_strong 约 2~5% α，与 PageBackdropDrawable 共用同一份 tile 实现）
 *   → 顶部内高光 → 底部内阴影 → 1px 亮边 → 左右边缘折射细亮线（模拟玻璃厚度）。
 *
 * 模糊：真实模糊由 ui/NavBlurBackdropView 提供——它把底栏正后方的页面内容抓成一条位图并模糊，
 * 本层只负责在模糊底图之上叠 tint、颗粒、高光边、内阴影与落影，两者合成后是通透白玻璃而不是半透明灰板。
 *
 * 静态绘制，无动画与 ticker（系统关闭动画时即为同一终态）；onDraw 不分配对象（Paint / Path / RectF / Shader 字段缓存）；
 * 颜色全部取 R.color.* token + alpha 派生，无硬编码色值。
 */
public class NavFrostDrawable extends Drawable {

    /** 面板顶部圆角（dp） */
    private static final float CORNER_TOP_DP = 24f;
    /** 面板底部圆角（dp）：略大于顶部圆角 */
    private static final float CORNER_BOTTOM_DP = 30f;
    /** 亮边宽度（dp） */
    private static final float RIM_WIDTH_DP = 1f;
    /** 面板上方内缩（dp）：给落影留出扩散空间 */
    private static final float PANEL_INSET_TOP_DP = 3f;
    /** 面板下方内缩（dp）：给落影留出扩散空间 */
    private static final float PANEL_INSET_BOTTOM_DP = 5f;
    /** 外落影 3 层 α（相对暖调落影基色 glass_shadow_warm） */
    private static final float[] SHADOW_ALPHA = { 30f, 18f, 10f };
    /** 磨砂颗粒最小 α（0~255）与抖动幅度：合计约 2~5% */
    private static final int GRAIN_BASE_ALPHA = 6;
    private static final int GRAIN_ALPHA_SPAN = 6;

    private final float density;
    private final int colorGlassWarm;
    private final int colorInk;
    private final int colorOnPrimary;
    /** 暖调落影基色（glass_shadow_warm）：与卡片同一套暖白材质。 */
    private final int colorShadowWarm;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grainPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint refractionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path shapePath = new Path();
    private final Path layerPath = new Path();
    private final RectF boundsRect = new RectF();
    private final RectF panelRect = new RectF();
    private final RectF layerRect = new RectF();
    private final float[] radii = new float[8];
    private final float[] shadowRadii = new float[8];

    private final BitmapShader grainShader;

    private LinearGradient fillShader;
    private LinearGradient highlightShader;
    private LinearGradient innerShadowShader;
    private LinearGradient rimShader;
    private LinearGradient refractionShader;

    private float topRadiusPx;
    private float bottomRadiusPx;
    private boolean shadersReady;
    private int alpha = 255;

    public NavFrostDrawable(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        colorGlassWarm = ContextCompat.getColor(context, R.color.glass_warm);
        colorInk = ContextCompat.getColor(context, R.color.ink);
        colorOnPrimary = ContextCompat.getColor(context, R.color.on_primary);
        colorShadowWarm = ContextCompat.getColor(context, R.color.glass_shadow_warm);
        fillPaint.setStyle(Paint.Style.FILL);
        grainPaint.setStyle(Paint.Style.FILL);
        highlightPaint.setStyle(Paint.Style.FILL);
        innerPaint.setStyle(Paint.Style.FILL);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeJoin(Paint.Join.ROUND);
        refractionPaint.setStyle(Paint.Style.STROKE);
        refractionPaint.setStrokeCap(Paint.Cap.ROUND);
        shadowPaint.setStyle(Paint.Style.FILL);
        // 磨砂颗粒复用 PageBackdropDrawable 的 tile 实现（同一份确定性 LCG 颗粒，避免两套颗粒材质）
        Bitmap grain = PageBackdropDrawable.buildGrain(colorInk,
                ContextCompat.getColor(context, R.color.line_strong), GRAIN_BASE_ALPHA, GRAIN_ALPHA_SPAN);
        grainShader = new BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        grainPaint.setShader(grainShader);
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        if (bounds == null || bounds.isEmpty()) {
            shadersReady = false;
            return;
        }
        boundsRect.set(bounds);
        // 面板：左右贴视图边缘（外缩由 nav_frost 的布局边距给出），上下留出落影扩散空间
        panelRect.set(boundsRect.left, boundsRect.top + dp(PANEL_INSET_TOP_DP),
                boundsRect.right, boundsRect.bottom - dp(PANEL_INSET_BOTTOM_DP));
        float w = panelRect.width();
        float h = panelRect.height();
        if (w <= 0f || h <= 0f) {
            shadersReady = false;
            return;
        }
        topRadiusPx = Math.min(dp(CORNER_TOP_DP), Math.min(w, h) / 2f);
        bottomRadiusPx = Math.min(dp(CORNER_BOTTOM_DP), Math.min(w, h) / 2f);
        // 毛玻璃 tint：暖白半透明，底部按暖调略压深，不掺冷调色；
        // α 取得比纯色玻璃更低，好让下方的真实模糊底图透出来
        fillShader = new LinearGradient(0f, panelRect.top, 0f, panelRect.bottom,
                new int[]{ withAlpha(colorGlassWarm, 190), withAlpha(colorGlassWarm, 178),
                        withAlpha(blend(colorGlassWarm, colorShadowWarm, 0.07f), 168) },
                new float[]{ 0f, 0.52f, 1f }, Shader.TileMode.CLAMP);
        // 顶部内高光：上沿一条柔光带
        highlightShader = new LinearGradient(0f, panelRect.top, 0f, panelRect.top + h * 0.46f,
                new int[]{ withAlpha(colorOnPrimary, 104), withAlpha(colorOnPrimary, 26),
                        withAlpha(colorOnPrimary, 0) },
                new float[]{ 0f, 0.45f, 1f }, Shader.TileMode.CLAMP);
        // 底部内阴影：贴近系统导航条一侧压一层暗影，玻璃厚度感来自这里
        innerShadowShader = new LinearGradient(0f, panelRect.bottom - h * 0.34f, 0f, panelRect.bottom,
                new int[]{ withAlpha(colorInk, 0), withAlpha(colorInk, 12), withAlpha(colorInk, 22) },
                new float[]{ 0f, 0.6f, 1f }, Shader.TileMode.CLAMP);
        // 亮边：上缘最亮，向下渐弱
        rimShader = new LinearGradient(0f, panelRect.top, 0f, panelRect.bottom,
                new int[]{ withAlpha(colorOnPrimary, 208), withAlpha(colorOnPrimary, 150),
                        withAlpha(colorOnPrimary, 118) },
                new float[]{ 0f, 0.45f, 1f }, Shader.TileMode.CLAMP);
        // 边缘折射：左右两道细亮线，中段最亮
        refractionShader = new LinearGradient(0f, panelRect.top, 0f, panelRect.bottom,
                new int[]{ withAlpha(colorOnPrimary, 0), withAlpha(colorOnPrimary, 150),
                        withAlpha(colorOnPrimary, 96), withAlpha(colorOnPrimary, 0) },
                new float[]{ 0f, 0.28f, 0.62f, 1f }, Shader.TileMode.CLAMP);
        buildShape();
        shadersReady = true;
    }

    /**
     * 毛玻璃面板的圆角轮廓路径（供上层把真实模糊底图裁进同一形状用）。
     * 路径对象在本 Drawable 内部复用，调用方只读不修改。
     */
    public Path panelPath() {
        return shadersReady ? shapePath : null;
    }

    /** 圆角矩形轮廓（顶部与底部圆角不同）。 */
    private void buildShape() {
        radii[0] = topRadiusPx;
        radii[1] = topRadiusPx;
        radii[2] = topRadiusPx;
        radii[3] = topRadiusPx;
        radii[4] = bottomRadiusPx;
        radii[5] = bottomRadiusPx;
        radii[6] = bottomRadiusPx;
        radii[7] = bottomRadiusPx;
        shapePath.reset();
        shapePath.addRoundRect(panelRect, radii, Path.Direction.CW);
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (!shadersReady || alpha <= 0) return;
        final float aScale = alpha / 255f;
        final float w = panelRect.width();
        final float h = panelRect.height();

        // 1) 柔和外落影（3 层低 α 叠，向下偏移）
        for (int i = 0; i < SHADOW_ALPHA.length; i++) {
            float ex = (0.6f + i * 1.9f) * density;
            float dy = (1.1f + i * 1.5f) * density;
            layerRect.set(panelRect.left - ex * 0.5f, panelRect.top - ex * 0.15f + dy,
                    panelRect.right + ex * 0.5f, panelRect.bottom + ex * 0.5f + dy);
            float rTop = topRadiusPx + ex;
            float rBottom = bottomRadiusPx + ex;
            shadowRadii[0] = rTop;
            shadowRadii[1] = rTop;
            shadowRadii[2] = rTop;
            shadowRadii[3] = rTop;
            shadowRadii[4] = rBottom;
            shadowRadii[5] = rBottom;
            shadowRadii[6] = rBottom;
            shadowRadii[7] = rBottom;
            layerPath.reset();
            layerPath.addRoundRect(layerRect, shadowRadii, Path.Direction.CW);
            shadowPaint.setColor(withAlpha(colorShadowWarm,
                    clampAlpha(Math.round(SHADOW_ALPHA[i] * aScale))));
            canvas.drawPath(layerPath, shadowPaint);
        }

        // 2) 半透明浅色玻璃填充
        fillPaint.setShader(fillShader);
        fillPaint.setAlpha(alpha);
        canvas.drawPath(shapePath, fillPaint);
        fillPaint.setShader(null);

        // 3~5) 磨砂颗粒 + 顶部内高光 + 底部内阴影（裁剪在圆角内）
        canvas.save();
        canvas.clipPath(shapePath);
        grainPaint.setAlpha(alpha);
        canvas.drawRect(panelRect.left, panelRect.top, panelRect.right, panelRect.bottom, grainPaint);
        highlightPaint.setShader(highlightShader);
        highlightPaint.setAlpha(alpha);
        canvas.drawRect(panelRect.left, panelRect.top, panelRect.right, panelRect.top + h * 0.46f,
                highlightPaint);
        highlightPaint.setShader(null);
        innerPaint.setShader(innerShadowShader);
        innerPaint.setAlpha(alpha);
        canvas.drawRect(panelRect.left, panelRect.bottom - h * 0.34f, panelRect.right, panelRect.bottom,
                innerPaint);
        innerPaint.setShader(null);

        // 6) 边缘折射高光：左右各一道细亮线
        refractionPaint.setShader(refractionShader);
        refractionPaint.setAlpha(alpha);
        refractionPaint.setStrokeWidth(dp(1.1f));
        float inset = dp(1.4f);
        canvas.drawLine(panelRect.left + inset, panelRect.top + h * 0.16f,
                panelRect.left + inset, panelRect.bottom - h * 0.16f, refractionPaint);
        canvas.drawLine(panelRect.right - inset, panelRect.top + h * 0.16f,
                panelRect.right - inset, panelRect.bottom - h * 0.16f, refractionPaint);
        refractionPaint.setShader(null);
        canvas.restore();

        // 7) 1px 亮边
        rimPaint.setShader(rimShader);
        rimPaint.setStrokeWidth(dp(RIM_WIDTH_DP));
        rimPaint.setAlpha(alpha);
        canvas.drawPath(shapePath, rimPaint);
        rimPaint.setShader(null);
    }

    private float dp(float value) {
        return value * density;
    }

    private static int clampAlpha(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (clampAlpha(alpha) << 24);
    }

    /** 两个 token 色通道线性混合（ratio 0 = a，1 = b），均带不透明 alpha。 */
    private static int blend(int a, int b, float ratio) {
        float t = Math.max(0f, Math.min(1f, ratio));
        int r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.argb(255, r, g, bl);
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
        fillPaint.setColorFilter(colorFilter);
        grainPaint.setColorFilter(colorFilter);
        highlightPaint.setColorFilter(colorFilter);
        innerPaint.setColorFilter(colorFilter);
        rimPaint.setColorFilter(colorFilter);
        refractionPaint.setColorFilter(colorFilter);
        shadowPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
