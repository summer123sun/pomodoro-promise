package com.xy.promisepromise.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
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
 * 统一玻璃卡材质（清单页视觉还原 §1「玻璃材质：去塑料感」）。
 *
 * 一套材质供全项目卡片复用：清单页任务卡 / 今日任务卡 / 汇总胶囊、回顾页、设置页、账号页、引导页卡片。
 * 与旧材质（GlassPanelDrawable.warmWhite）的差别：
 *  - 填充从接近纯白的不透明底改为半透明白（α 118~142，落在 45%~60% 区间），背景必须透得出来；
 *  - 冷调只留在亮边内侧一道极窄折射（glass_refract），不再整块掺进填充体；
 *  - 删除厚重的底部内阴影与「每张卡底部一条灰渐变」的统一做法；
 *  - 落影改为多层低 α 叠加（单层 α ≤ 24），偏移小、扩散大，不再是厚重灰塑料感；
 *  - 上边缘内侧补一道 1.4dp 白色高光（α 204，裁剪在卡片圆角内），形成玻璃厚度感；
 *  - 边框为 1px 半透明白（α 182~212），外侧另加一道极细暗边提轮廓，不做粗描边。
 *
 * 绘制分四步，供不同承载方式复用：
 *  落影（在卡片之下）→ 半透明填充 → 顶部高光 → 亮边。
 * GlassCardView 按「落影 → 背板模糊 → 填充 → 子内容 → 高光 → 亮边」的顺序组合；
 * 直接当 View 背景用时（其他页面）则按 draw() 的顺序一次性画完。
 *
 * 约束：颜色只取 R.color.* token；onDraw 不分配对象（Paint / Shader / Matrix / RectF 全部字段缓存）。
 */
public class GlassCardDrawable extends Drawable {

    /** 半透明填充 α：上沿 132、下沿 116（45%~60% 区间内，保证背景透得出来）。 */
    public static final int FILL_ALPHA_TOP = 132;
    public static final int FILL_ALPHA_BOTTOM = 116;
    /** 顶部内侧白色高光 α（≥ 200）。 */
    public static final int TOP_LIGHT_ALPHA = 204;
    /** 亮边 α：上沿更亮、下沿略收（1px 半透明白）。 */
    public static final int RIM_ALPHA_TOP = 212;
    public static final int RIM_ALPHA_BOTTOM = 182;
    /** 外侧极细暗边 α：只用来提轮廓，不形成描边感。 */
    public static final int OUTER_EDGE_ALPHA = 26;
    /** 亮边内侧极窄冷色折射 α。 */
    public static final int REFRACT_ALPHA = 22;

    /** 落影 6 层低 α 叠加（由内到外递减，单层均 ≤ 24）。 */
    private static final int[] SHADOW_ALPHA = { 9, 7, 5, 4, 3, 2 };
    /** 落影横向扩散（dp）。 */
    public static final float SHADOW_SPREAD_X_DP = 3f;
    /** 落影纵向扩散（dp）：扩散大。 */
    public static final float SHADOW_SPREAD_Y_DP = 4f;
    /** 落影纵向偏移（dp）：向下偏，卡片上沿不出现生硬的暗边（参考图上沿只有一道亮边）。 */
    public static final float SHADOW_OFFSET_Y_DP = 4.2f;
    /** 顶部高光带厚度（dp）：高光最亮的一段。 */
    public static final float TOP_LIGHT_DP = 1.4f;
    /** 顶部高光渐隐长度（dp）。 */
    private static final float TOP_LIGHT_FADE_DP = 6f;
    /** 底部留白：落影扩散 + 偏移合计需要的高度（dp）。 */
    public static final float SHADOW_PAD_BOTTOM_DP = SHADOW_SPREAD_Y_DP + SHADOW_OFFSET_Y_DP + 1f;

    private final float density;
    private final int fillColor;
    private final int topLightColor;
    private final int rimColor;
    private final int outerEdgeColor;
    private final int refractColor;
    private final int shadowColor;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint topLightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outerEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint refractPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF tmpRect = new RectF();
    private final Matrix shaderMatrix = new Matrix();
    /** 卡片圆角轮廓路径：顶部高光裁剪在它内部，避免圆角之外露出矩形白带。 */
    private final Path facePath = new Path();

    private final LinearGradient fillShader;
    private final LinearGradient topLightShader;
    private final LinearGradient rimShader;

    private float cornerRadiusPx;
    private int alpha = 255;

    public GlassCardDrawable(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        fillColor = ContextCompat.getColor(context, R.color.glass_warm);
        topLightColor = ContextCompat.getColor(context, R.color.glass_hi);
        rimColor = ContextCompat.getColor(context, R.color.glass_hi);
        outerEdgeColor = ContextCompat.getColor(context, R.color.glass_shadow_warm);
        refractColor = ContextCompat.getColor(context, R.color.glass_refract);
        shadowColor = ContextCompat.getColor(context, R.color.glass_shadow_warm);
        cornerRadiusPx = dp(22f);
        fillShader = new LinearGradient(0f, 0f, 0f, 1f,
                new int[]{ withAlpha(fillColor, FILL_ALPHA_TOP), withAlpha(fillColor, FILL_ALPHA_BOTTOM) },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        // 高光：最亮的一段只有 1.4dp，其后 5dp 平滑淡出，避免在卡面上留下一条生硬白线
        topLightShader = new LinearGradient(0f, 0f, 0f, 1f,
                new int[]{ withAlpha(topLightColor, TOP_LIGHT_ALPHA),
                        withAlpha(topLightColor, 104), withAlpha(topLightColor, 0) },
                new float[]{ 0f, 0.26f, 1f }, Shader.TileMode.CLAMP);
        rimShader = new LinearGradient(0f, 0f, 0f, 1f,
                new int[]{ withAlpha(rimColor, RIM_ALPHA_TOP), withAlpha(rimColor, RIM_ALPHA_BOTTOM) },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        fillPaint.setStyle(Paint.Style.FILL);
        topLightPaint.setStyle(Paint.Style.FILL);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeJoin(Paint.Join.ROUND);
        outerEdgePaint.setStyle(Paint.Style.STROKE);
        refractPaint.setStyle(Paint.Style.STROKE);
        shadowPaint.setStyle(Paint.Style.FILL);
    }

    /** 圆角半径（dp）。 */
    public GlassCardDrawable setCornerRadiusDp(float dp) {
        float px = Math.max(0f, dp) * density;
        if (cornerRadiusPx != px) {
            cornerRadiusPx = px;
            invalidateSelf();
        }
        return this;
    }

    public float cornerRadiusPx() {
        return cornerRadiusPx;
    }

    /**
     * 落影：多层低 α 叠加，由内到外逐层扩散变淡（单层 α ≤ 24，偏移 1.5dp，扩散 4dp）。
     */
    public void drawShadow(Canvas canvas, RectF face, float radius) {
        float ox = dp(SHADOW_SPREAD_X_DP);
        float oy = dp(SHADOW_SPREAD_Y_DP);
        float dy = dp(SHADOW_OFFSET_Y_DP);
        for (int i = SHADOW_ALPHA.length - 1; i >= 0; i--) {
            float t = (i + 1f) / SHADOW_ALPHA.length;
            float ex = ox * t;
            float ey = oy * t;
            tmpRect.set(face.left - ex, face.top - ey + dy, face.right + ex, face.bottom + ey + dy);
            shadowPaint.setColor(withAlpha(shadowColor, Math.round(SHADOW_ALPHA[i] * alphaScale())));
            canvas.drawRoundRect(tmpRect, radius + ex, radius + ey, shadowPaint);
        }
    }

    /** 半透明填充：暖白玻璃体，冷调不掺进填充体。 */
    public void drawFill(Canvas canvas, RectF face, float radius) {
        shaderMatrix.reset();
        shaderMatrix.setScale(1f, Math.max(1f, face.height()));
        shaderMatrix.postTranslate(face.left, face.top);
        fillShader.setLocalMatrix(shaderMatrix);
        fillPaint.setShader(fillShader);
        fillPaint.setAlpha(alpha);
        canvas.drawRoundRect(face, radius, radius, fillPaint);
        fillPaint.setShader(null);
    }

    /**
     * 顶部内侧一道白色高光（最亮 1.4dp，α 204，其后平滑淡出），形成玻璃厚度感。
     *
     * 高光带只有 6dp 高，若直接用卡片级圆角半径（22dp）走 drawRoundRect，系统会把半径夹到
     * 高度的一半（≈3dp），高光带于是变成一个矩形，在卡片顶部圆角之外露出一条白色横带。
     * 这里改为先按圆角半径构造裁剪路径，裁剪到圆角内部后再用 drawRect 画高光带。
     */
    public void drawTopLight(Canvas canvas, RectF face, float radius) {
        float fade = dp(TOP_LIGHT_FADE_DP);
        shaderMatrix.reset();
        shaderMatrix.setScale(1f, fade);
        shaderMatrix.postTranslate(face.left, face.top);
        topLightShader.setLocalMatrix(shaderMatrix);
        topLightPaint.setShader(topLightShader);
        topLightPaint.setAlpha(alpha);
        facePath.reset();
        facePath.addRoundRect(face, radius, radius, Path.Direction.CW);
        int save = canvas.save();
        canvas.clipPath(facePath);
        tmpRect.set(face.left, face.top, face.right, face.top + fade);
        canvas.drawRect(tmpRect, topLightPaint);
        canvas.restoreToCount(save);
        topLightPaint.setShader(null);
    }

    /** 亮边（1px 半透明白）+ 外侧极细暗边 + 内侧极窄冷色折射。 */
    public void drawRim(Canvas canvas, RectF face, float radius) {
        // 外侧极细暗边：落在圆角轮廓外侧 0.5dp，只提轮廓
        float edgeOut = dp(0.5f);
        outerEdgePaint.setColor(withAlpha(outerEdgeColor, Math.round(OUTER_EDGE_ALPHA * alphaScale())));
        outerEdgePaint.setStrokeWidth(dp(1f));
        tmpRect.set(face.left - edgeOut, face.top - edgeOut, face.right + edgeOut, face.bottom + edgeOut);
        canvas.drawRoundRect(tmpRect, radius + edgeOut, radius + edgeOut, outerEdgePaint);

        // 亮边：顶边最亮、下沿略收
        shaderMatrix.reset();
        shaderMatrix.setScale(1f, Math.max(1f, face.height()));
        shaderMatrix.postTranslate(face.left, face.top);
        rimShader.setLocalMatrix(shaderMatrix);
        rimPaint.setShader(rimShader);
        rimPaint.setStrokeWidth(dp(1f));
        rimPaint.setAlpha(alpha);
        canvas.drawRoundRect(face, radius, radius, rimPaint);
        rimPaint.setShader(null);

        // 亮边内侧一道极窄冷色折射（冷调只留在边缘）
        refractPaint.setColor(withAlpha(refractColor, Math.round(REFRACT_ALPHA * alphaScale())));
        refractPaint.setStrokeWidth(dp(2f));
        tmpRect.set(face.left + dp(1f), face.top + dp(1f), face.right - dp(1f), face.bottom - dp(1f));
        canvas.drawRoundRect(tmpRect, Math.max(1f, radius - dp(1f)), Math.max(1f, radius - dp(1f)),
                refractPaint);
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        tmpRect.set(b.left + dp(SHADOW_SPREAD_X_DP), b.top + dp(SHADOW_SPREAD_Y_DP),
                b.right - dp(SHADOW_SPREAD_X_DP), b.bottom - dp(SHADOW_PAD_BOTTOM_DP));
        float radius = cornerRadiusPx;
        drawShadow(canvas, tmpRect, radius);
        drawFill(canvas, tmpRect, radius);
        drawTopLight(canvas, tmpRect, radius);
        drawRim(canvas, tmpRect, radius);
    }

    /** 落影扩散在四边预留的空白（dp）：作为 View 背景时由系统按 Drawable padding 让出。 */
    public int getPaddingLeft() {
        return Math.round(dp(SHADOW_SPREAD_X_DP));
    }

    public int getPaddingTop() {
        return Math.round(dp(SHADOW_SPREAD_Y_DP));
    }

    public int getPaddingRight() {
        return Math.round(dp(SHADOW_SPREAD_X_DP));
    }

    public int getPaddingBottom() {
        return Math.round(dp(SHADOW_PAD_BOTTOM_DP));
    }

    @Override
    public boolean getPadding(Rect outRect) {
        if (outRect == null) return false;
        outRect.set(getPaddingLeft(), getPaddingTop(), getPaddingRight(), getPaddingBottom());
        return true;
    }

    @Override
    public void setAlpha(int alpha) {
        int next = Math.max(0, Math.min(255, alpha));
        if (this.alpha == next) return;
        this.alpha = next;
        invalidateSelf();
    }

    @Override
    public int getAlpha() {
        return alpha;
    }

    @Override
    public void setColorFilter(android.graphics.ColorFilter colorFilter) {
        fillPaint.setColorFilter(colorFilter);
        topLightPaint.setColorFilter(colorFilter);
        rimPaint.setColorFilter(colorFilter);
        outerEdgePaint.setColorFilter(colorFilter);
        refractPaint.setColorFilter(colorFilter);
        shadowPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    private float alphaScale() {
        return alpha / 255f;
    }

    private float dp(float value) {
        return value * density;
    }

    private static int withAlpha(int color, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (color & 0x00FFFFFF) | (a << 24);
    }
}