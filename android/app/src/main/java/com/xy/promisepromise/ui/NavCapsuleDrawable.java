package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 底部导航「连续分段玻璃条」Drawable（本轮改造 §A4，承接 SPEC §20.2 悬浮玻璃底栏）。
 *
 * 底栏没有整条通栏 Dock，也没有圆形玻璃珠指示器：4 枚导航项各自持有一段玻璃，
 * 相邻段之间不留空隙、彼此贴合，整条读作一根连续的玻璃条（用户复审意见：「把导航栏连接起来更好看」）。
 * 段的形状由 setSegment(index, total) 决定：整条玻璃条只有左右两端是胶囊圆角，
 * 段与段的接缝为直角相接，靠 1px 亮边（描边在接缝处自然形成）提示分段。
 * 本 Drawable 即这一段玻璃体，按导航项选中态在两种形态之间切换：
 *  - 磨砂态（未选中）：半透明浅色磨砂玻璃 + 1px 亮边 + 顶部高光 + 底部内阴影 + 两层柔落影；
 *    胶囊内是深色图标（ink）与次级色标签（muted_ink）。
 *  - 虹彩态（选中）：多段 LinearGradient 虹彩玻璃（deep → deep_2 → stat_text → deep_2 → deep，
 *    底色足够深，白色图标与白色标签对比度 ≥ 4.5）+ 亮边 + 外发光呼吸；胶囊内是白色图标与白色标签。
 *    胶囊整体的轻微上抬 / 放大由 MainActivity 做视图变换，本 Drawable 只负责玻璃本体。
 *
 * onDraw 不分配对象（Paint / Path / RectF / Shader 全部预建缓存，仅在 bounds 变化时重建 shader）；
 * 颜色全部取 R.color.* 既有 token + alpha 派生，无硬编码色值；
 * Motion.animationsEnabled() 关闭时外发光不做呼吸（静态终态）。
 */
public class NavCapsuleDrawable extends Drawable {

    /** 外发光呼吸周期（ms） */
    private static final long BREATH_MS = 2600L;
    /**
     * 段相对导航项 bounds 的内缩（dp）：
     *  - 上下各内缩 6dp，段本体高约 52dp（≥ 48dp 触控目标），圆角取高度一半即胶囊圆角；
     *  - 左右：整条玻璃条的最外侧保留 EDGE_INSET_DP 留边（与上一轮胶囊外缘到屏幕边 16dp 一致），
     *    段与段之间不留间隙（inset = 0），因此相邻段严格贴合。
     */
    private static final float CAPSULE_EDGE_INSET_DP = 4f;
    private static final float CAPSULE_VERTICAL_INSET_DP = 6f;

    /** 段下落影的竖直偏移（dp）与对应 alpha：沿段自身路径偏移，横向不外扩，相邻段不互相压边。 */
    private static final float[] SHADOW_DY_DP = { 1.0f, 2.2f, 3.4f, 4.6f, 5.8f };
    private static final int[] SHADOW_ALPHA = { 26, 19, 13, 8, 5 };

    private final Context appContext;
    private final float density;
    private final int colorOnPrimary;
    private final int colorInk;
    private final int colorIndigo;
    private final int colorDeep;
    private final int colorDeep2;
    private final int colorStatText;
    private final int colorGlassGlowCool;

    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF boundsRect = new RectF();
    private final RectF contentRect = new RectF();
    private final Path facePath = new Path();

    private LinearGradient frostShader;
    private LinearGradient frostGlossShader;
    private LinearGradient frostInnerShader;
    private LinearGradient frostRimShader;
    private LinearGradient irisShader;
    private LinearGradient irisGlossShader;
    private LinearGradient irisInnerShader;
    private LinearGradient irisRimShader;
    private RadialGradient specShader;

    private float radiusPx;
    /** 段位置：0 = 最左段，total - 1 = 最右段，其余为中段。 */
    private int segmentIndex;
    private int segmentTotal = 1;
    /**
     * 段路径的角半径（Path.addRoundRect 需要 8 个值：每个角的 x 半径与 y 半径，
     * 顺序为左上 / 右上 / 右下 / 左下）。
     */
    private final float[] cornerRadii = new float[8];
    private boolean dirty = true;
    private boolean selected;
    private boolean animationsOn;
    private boolean visible;
    private int alpha = 255;

    private ValueAnimator ticker;
    private float breath = 0.5f;

    public NavCapsuleDrawable(Context context) {
        appContext = context.getApplicationContext();
        density = context.getResources().getDisplayMetrics().density;
        animationsOn = Motion.animationsEnabled(appContext);
        colorOnPrimary = ContextCompat.getColor(context, R.color.on_primary);
        colorInk = ContextCompat.getColor(context, R.color.ink);
        colorIndigo = ContextCompat.getColor(context, R.color.indigo);
        colorDeep = ContextCompat.getColor(context, R.color.deep);
        colorDeep2 = ContextCompat.getColor(context, R.color.deep_2);
        colorStatText = ContextCompat.getColor(context, R.color.stat_text);
        colorGlassGlowCool = ContextCompat.getColor(context, R.color.glass_glow_cool);
        shadowPaint.setStyle(Paint.Style.FILL);
        fillPaint.setStyle(Paint.Style.FILL);
        glossPaint.setStyle(Paint.Style.FILL);
        innerPaint.setStyle(Paint.Style.FILL);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeJoin(Paint.Join.ROUND);
        rimPaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setStyle(Paint.Style.FILL);
        specPaint.setStyle(Paint.Style.FILL);
    }

    /**
     * 设置本段在玻璃条中的位置：决定该段哪一侧是胶囊圆角、哪一侧与相邻段贴合。
     * index = 0 为最左段（左侧圆角），index = total - 1 为最右段（右侧圆角），其余为中段（两侧直角）。
     */
    public void setSegment(int index, int total) {
        int t = Math.max(1, total);
        int i = Math.max(0, Math.min(index, t - 1));
        if (segmentIndex == i && segmentTotal == t) return;
        segmentIndex = i;
        segmentTotal = t;
        dirty = true;
        invalidateSelf();
    }

    /** 切换胶囊形态：true = 虹彩选中态，false = 磨砂未选中态。 */
    public void setSelected(boolean value) {
        if (selected == value) return;
        selected = value;
        invalidateSelf();
    }

    public boolean isSelected() {
        return selected;
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        dirty = true;
        invalidateSelf();
    }

    /** 仅在 bounds 变化时重建 shader 与几何（onDraw 路径不分配）。 */
    private void rebuild() {
        dirty = false;
        Rect b = getBounds();
        if (b == null || b.isEmpty()) return;
        boundsRect.set(b);
        float insetY = dp(CAPSULE_VERTICAL_INSET_DP);
        boolean first = segmentIndex <= 0;
        boolean last = segmentTotal <= 1 || segmentIndex >= segmentTotal - 1;
        float insetLeft = first ? dp(CAPSULE_EDGE_INSET_DP) : 0f;
        float insetRight = last ? dp(CAPSULE_EDGE_INSET_DP) : 0f;
        contentRect.set(boundsRect.left + insetLeft, boundsRect.top + insetY,
                boundsRect.right - insetRight, boundsRect.bottom - insetY);
        if (contentRect.width() <= 0f || contentRect.height() <= 0f) return;
        radiusPx = contentRect.height() / 2f;
        // 整条玻璃条只有左右两端是胶囊圆角；段与段之间直角相接（接缝由 1px 亮边提示）
        float rLeft = first ? radiusPx : 0f;
        float rRight = last ? radiusPx : 0f;
        cornerRadii[0] = rLeft;
        cornerRadii[1] = rLeft;
        cornerRadii[2] = rRight;
        cornerRadii[3] = rRight;
        cornerRadii[4] = rRight;
        cornerRadii[5] = rRight;
        cornerRadii[6] = rLeft;
        cornerRadii[7] = rLeft;
        facePath.reset();
        facePath.addRoundRect(contentRect, cornerRadii, Path.Direction.CW);

        // 磨砂玻璃：顶部近白 → 中段透亮 → 底部微沉（页面背景可微微透出）
        int frostTop = withAlpha(colorOnPrimary, 236);
        int frostMid = withAlpha(colorOnPrimary, 208);
        int frostBottom = withAlpha(blend(colorOnPrimary, colorIndigo, 0.10f), 182);
        frostShader = new LinearGradient(0f, contentRect.top, 0f, contentRect.bottom,
                new int[]{ frostTop, frostMid, frostBottom },
                new float[]{ 0f, 0.52f, 1f }, Shader.TileMode.CLAMP);
        frostGlossShader = new LinearGradient(0f, contentRect.top, 0f,
                contentRect.top + contentRect.height() * 0.52f,
                new int[]{ withAlpha(colorOnPrimary, 156), withAlpha(colorOnPrimary, 48), withAlpha(colorOnPrimary, 0) },
                new float[]{ 0f, 0.46f, 1f }, Shader.TileMode.CLAMP);
        frostInnerShader = new LinearGradient(0f, contentRect.bottom - contentRect.height() * 0.30f,
                0f, contentRect.bottom,
                new int[]{ withAlpha(colorInk, 0), withAlpha(colorInk, 30) },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        frostRimShader = new LinearGradient(contentRect.left, contentRect.top,
                contentRect.right, contentRect.bottom,
                new int[]{ withAlpha(colorOnPrimary, 248), withAlpha(colorOnPrimary, 150), withAlpha(colorOnPrimary, 224) },
                new float[]{ 0f, 0.52f, 1f }, Shader.TileMode.CLAMP);

        // 虹彩玻璃：深蓝紫多段渐变（底色足够深，白色图标 / 标签对比度 ≥ 4.5）
        irisShader = new LinearGradient(contentRect.left, contentRect.top,
                contentRect.right, contentRect.bottom,
                new int[]{ withAlpha(colorDeep, 252), withAlpha(colorDeep2, 248),
                        withAlpha(colorStatText, 246), withAlpha(colorDeep2, 248), withAlpha(colorDeep, 252) },
                new float[]{ 0f, 0.28f, 0.5f, 0.74f, 1f }, Shader.TileMode.CLAMP);
        irisGlossShader = new LinearGradient(0f, contentRect.top, 0f,
                contentRect.top + contentRect.height() * 0.46f,
                new int[]{ withAlpha(colorOnPrimary, 126), withAlpha(colorOnPrimary, 36), withAlpha(colorOnPrimary, 0) },
                new float[]{ 0f, 0.42f, 1f }, Shader.TileMode.CLAMP);
        irisInnerShader = new LinearGradient(0f, contentRect.bottom - contentRect.height() * 0.30f,
                0f, contentRect.bottom,
                new int[]{ withAlpha(colorInk, 0), withAlpha(colorInk, 46) },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        irisRimShader = new LinearGradient(contentRect.left, contentRect.top,
                contentRect.right, contentRect.bottom,
                new int[]{ withAlpha(colorOnPrimary, 255),
                        withAlpha(blend(colorOnPrimary, colorIndigo, 0.45f), 188),
                        withAlpha(colorOnPrimary, 238) },
                new float[]{ 0f, 0.56f, 1f }, Shader.TileMode.CLAMP);
        specShader = new RadialGradient(0f, 0f, 1f,
                new int[]{ withAlpha(colorOnPrimary, 230), withAlpha(colorOnPrimary, 70), withAlpha(colorOnPrimary, 0) },
                new float[]{ 0f, 0.55f, 1f }, Shader.TileMode.CLAMP);
    }

    @Override
    public void draw(Canvas canvas) {
        if (dirty) rebuild();
        if (contentRect.isEmpty() || facePath.isEmpty()) return;
        if (selected) {
            drawIris(canvas);
        } else {
            drawFrost(canvas);
        }
    }

    /**
     * 段下方柔落影：沿段自身路径竖直偏移绘制，横向不外扩，
     * 因此相邻段之间不会互相压边（整条玻璃条保持连续，只有底部一条统一落影）。
     */
    private void drawSegmentShadow(Canvas canvas) {
        shadowPaint.setShader(null);
        for (int i = 0; i < SHADOW_DY_DP.length; i++) {
            shadowPaint.setColor(withAlpha(colorInk, SHADOW_ALPHA[i]));
            canvas.save();
            canvas.translate(0f, dp(SHADOW_DY_DP[i]));
            canvas.drawPath(facePath, shadowPaint);
            canvas.restore();
        }
    }

    /** 磨砂玻璃体：柔落影 → 半透明浅玻璃 → 顶部高光 + 底部内阴影 → 1px 亮边。 */
    private void drawFrost(Canvas canvas) {
        drawSegmentShadow(canvas);

        fillPaint.setShader(frostShader);
        fillPaint.setAlpha(alpha);
        canvas.drawPath(facePath, fillPaint);
        fillPaint.setShader(null);

        int save = canvas.save();
        canvas.clipPath(facePath);
        glossPaint.setShader(frostGlossShader);
        glossPaint.setAlpha(alpha);
        canvas.drawRect(contentRect.left, contentRect.top, contentRect.right,
                contentRect.top + contentRect.height() * 0.52f, glossPaint);
        innerPaint.setShader(frostInnerShader);
        innerPaint.setAlpha(alpha);
        canvas.drawRect(contentRect.left, contentRect.bottom - contentRect.height() * 0.30f,
                contentRect.right, contentRect.bottom, innerPaint);
        innerPaint.setShader(null);
        canvas.restoreToCount(save);

        rimPaint.setShader(frostRimShader);
        rimPaint.setStrokeWidth(dp(1f));
        rimPaint.setAlpha(alpha);
        canvas.drawPath(facePath, rimPaint);
        rimPaint.setShader(null);
    }

    /** 虹彩玻璃体：呼吸外发光 → 落影 → 多段虹彩渐变 → 高光 / 内阴影 → 镜面高光 → 亮边。 */
    private void drawIris(Canvas canvas) {
        // 外发光（两圈：冷调虹彩 + 透明白），沿段路径描边，内半被虹彩填充盖住，只留外侧柔晕
        glowPaint.setShader(null);
        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeJoin(Paint.Join.ROUND);
        glowPaint.setStrokeWidth(dp(7f));
        glowPaint.setColor(withAlpha(colorIndigo, Math.round(24f + 20f * breath)));
        canvas.drawPath(facePath, glowPaint);
        glowPaint.setStrokeWidth(dp(3.4f));
        glowPaint.setColor(withAlpha(colorGlassGlowCool, Math.round(34f + 22f * breath)));
        canvas.drawPath(facePath, glowPaint);
        glowPaint.setStyle(Paint.Style.FILL);

        drawSegmentShadow(canvas);

        fillPaint.setShader(irisShader);
        fillPaint.setAlpha(alpha);
        canvas.drawPath(facePath, fillPaint);
        fillPaint.setShader(null);

        int save = canvas.save();
        canvas.clipPath(facePath);
        glossPaint.setShader(irisGlossShader);
        glossPaint.setAlpha(alpha);
        canvas.drawRect(contentRect.left, contentRect.top, contentRect.right,
                contentRect.top + contentRect.height() * 0.46f, glossPaint);
        innerPaint.setShader(irisInnerShader);
        innerPaint.setAlpha(alpha);
        canvas.drawRect(contentRect.left, contentRect.bottom - contentRect.height() * 0.30f,
                contentRect.right, contentRect.bottom, innerPaint);
        innerPaint.setShader(null);
        if (specShader != null) {
            canvas.save();
            canvas.translate(contentRect.left + contentRect.width() * 0.30f,
                    contentRect.top + contentRect.height() * 0.30f);
            canvas.scale(contentRect.width() * 0.34f, contentRect.height() * 0.18f);
            specPaint.setShader(specShader);
            specPaint.setAlpha(Math.round(96f + 40f * breath));
            canvas.drawCircle(0f, 0f, 1f, specPaint);
            canvas.restore();
        }
        canvas.restoreToCount(save);

        rimPaint.setShader(irisRimShader);
        rimPaint.setStrokeWidth(dp(1.2f));
        rimPaint.setAlpha(alpha);
        canvas.drawPath(facePath, rimPaint);
        rimPaint.setShader(null);
    }

    // ---------------- 呼吸 ticker / 生命周期 ----------------

    @Override
    public boolean setVisible(boolean visible, boolean restart) {
        boolean changed = super.setVisible(visible, restart);
        this.visible = visible;
        animationsOn = Motion.animationsEnabled(appContext);
        if (visible && animationsOn) {
            startTicker();
        } else {
            stopTicker();
        }
        if (changed) invalidateSelf();
        return changed;
    }

    private void startTicker() {
        if (ticker != null) return;
        ticker = ValueAnimator.ofFloat(0f, 1f);
        ticker.setDuration(BREATH_MS);
        ticker.setRepeatMode(ValueAnimator.REVERSE);
        ticker.setRepeatCount(ValueAnimator.INFINITE);
        ticker.setInterpolator(new LinearInterpolator());
        ticker.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                breath = (Float) animation.getAnimatedValue();
                invalidateSelf();
            }
        });
        ticker.start();
    }

    private void stopTicker() {
        if (ticker == null) return;
        ticker.cancel();
        ticker = null;
        breath = 0.5f;
    }

    @Override
    protected boolean onStateChange(int[] stateSet) {
        boolean checked = false;
        if (stateSet != null) {
            for (int i = 0; i < stateSet.length; i++) {
                if (stateSet[i] == android.R.attr.state_checked
                        || stateSet[i] == android.R.attr.state_selected) {
                    checked = true;
                    break;
                }
            }
        }
        setSelected(checked);
        return true;
    }

    @Override
    public void getOutline(@NonNull Outline outline) {
        // 段路径本身就是真实外形（中段为直角），直接用路径做轮廓，阴影 / 抬升不会溢出接缝
        if (!facePath.isEmpty()) {
            outline.setPath(facePath);
            return;
        }
        Rect b = getBounds();
        if (b != null && !b.isEmpty()) {
            outline.setRoundRect(b.left, b.top, b.right, b.bottom, b.height() / 2f);
        }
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
        shadowPaint.setColorFilter(colorFilter);
        fillPaint.setColorFilter(colorFilter);
        glossPaint.setColorFilter(colorFilter);
        innerPaint.setColorFilter(colorFilter);
        rimPaint.setColorFilter(colorFilter);
        glowPaint.setColorFilter(colorFilter);
        specPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    // ---------------- 工具 ----------------

    private float dp(float value) {
        return value * density;
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(clampAlpha(alpha), Color.red(color), Color.green(color), Color.blue(color));
    }

    private static int clampAlpha(int value) {
        return Math.max(0, Math.min(255, value));
    }

    /** 两个 token 色通道线性混合（ratio 0 = a，1 = b），均带不透明 alpha。 */
    private static int blend(int a, int b, float ratio) {
        float t = Math.max(0f, Math.min(1f, ratio));
        int r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = Math.round(Color.blue(b) - (Color.blue(b) - Color.blue(a)) * t);
        return Color.argb(255, r, g, bl);
    }
}
