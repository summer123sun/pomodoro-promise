package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 清单页顶部插画带（清单页重排 · 本轮 §C）：暖粉奶油渐变天幕 + 柔光太阳 + 一株两片叶的幼苗 + 飘落小叶。
 *
 * 版面依据参考图「今日任务」卡之上的插画带：
 *  - 天幕：自上而下 暖粉（hero_rose）→ 奶油（hero_cream）→ 透明，底端溶进页面背景，不与下方内容抢视觉；
 *  - 太阳：大号柔光圆（两层 RadialGradient：外圈柔光 + 内芯），圆心偏右上；
 *  - 幼苗：复用既有矢量 deco_sprout（两片叶 + 茎），贴在太阳下方；
 *  - 飘叶：3 枚既有矢量 deco_float_leaf，缓慢飘落 + 轻摆。
 *
 * 「向上渐隐」：太阳上缘再罩一层同色系的柔光霞（hero_rose 的 RadialGradient），
 * 让太阳顶部溶进粉色天幕；天幕自身向页面底端淡出，两头都不与内容抢视觉。
 *
 * 约束：
 *  - 颜色只取 R.color.* token（hero_rose / hero_cream / hero_sun / hero_sun_core），无硬编码色值；
 *  - onDraw 不分配对象：Paint / Shader / RectF / Drawable 全部字段缓存，位置尺寸在 onSizeChanged 一次算好；
 *  - 动画尊重 Motion.animationsEnabled()：关闭动画时静态落位，不启动 ticker；
 *  - 页面滚动时由 ListFragment 调用 setAnimationsPaused(true) 降频 / 暂停；
 *  - 装饰层不参与无障碍，也不接管触摸事件。
 */
public class ListHeroView extends View {

    /** 装饰层刷新间隔（ms）：约 24fps，肉眼柔和且省电 */
    private static final long FRAME_MS = 42L;
    /** 飘叶数量（参考图上半部装饰较密，5 枚） */
    private static final int LEAF_COUNT = 5;

    private final float density;
    private final Paint bandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sunHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sunCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sunHazePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint leafPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bandRect = new RectF();

    private LinearGradient bandShader;
    private RadialGradient sunHaloShader;
    private RadialGradient sunCoreShader;
    private RadialGradient sunHazeShader;

    private Drawable sprout;
    private final Drawable[] leafDrawable = new Drawable[LEAF_COUNT];
    private final float[] leafCx = new float[LEAF_COUNT];
    private final float[] leafCy = new float[LEAF_COUNT];
    private final float[] leafSize = new float[LEAF_COUNT];
    private final float[] leafPhase = new float[LEAF_COUNT];
    private final int[] leafTint = new int[LEAF_COUNT];

    private float sunCx;
    private float sunCy;
    private float sunR;
    private float sproutLeft;
    private float sproutTop;
    private float sproutW;
    private float sproutH;

    private ValueAnimator ticker;
    private long startMs;
    private long lastFrameMs;
    private boolean paused;

    public ListHeroView(Context context) {
        this(context, null);
    }

    public ListHeroView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setClickable(false);
        setFocusable(false);
        sprout = ContextCompat.getDrawable(context, R.drawable.deco_sprout);
        for (int i = 0; i < LEAF_COUNT; i++) {
            leafDrawable[i] = ContextCompat.getDrawable(context, R.drawable.deco_float_leaf);
        }
        leafTint[0] = ContextCompat.getColor(context, R.color.ok_text);
        leafTint[1] = ContextCompat.getColor(context, R.color.warn_text);
        leafTint[2] = ContextCompat.getColor(context, R.color.ok);
        leafTint[3] = ContextCompat.getColor(context, R.color.tomato_text);
        leafTint[4] = ContextCompat.getColor(context, R.color.ok_text);
    }

    /** 滚动 / 页面不可见时暂停飘叶动效 */
    public void setAnimationsPaused(boolean value) {
        if (paused == value) return;
        paused = value;
        updateTicker();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        bandRect.set(0f, 0f, w, h);

        int rose = ContextCompat.getColor(getContext(), R.color.hero_rose);
        int cream = ContextCompat.getColor(getContext(), R.color.hero_cream);
        int sunCore = ContextCompat.getColor(getContext(), R.color.hero_sun_core);

        // 天幕：暖粉 → 奶油 → 透明（底端溶进页面背景）。
        // 整层半透明：页面氛围层的珊瑚粉环境光与植物装饰能透上来，
        // 插画带因此不是一块死板色块，底栏与卡片背后的背景也保持同一套暖色。
        bandShader = new LinearGradient(0f, 0f, 0f, h,
                new int[]{ withAlpha(rose, 228), withAlpha(cream, 142), withAlpha(cream, 0) },
                new float[]{ 0f, 0.52f, 1f }, Shader.TileMode.CLAMP);
        bandPaint.setShader(bandShader);

        sunCx = w * 0.66f;
        sunCy = h * 0.26f;
        sunR = Math.min(w * 0.19f, h * 0.48f);
        // 太阳：柔粉光晕 + 极淡内芯（参考图里太阳是一团柔光，不是艳橙圆盘）
        sunHaloShader = new RadialGradient(sunCx, sunCy, sunR * 0.66f,
                new int[]{ withAlpha(rose, 104), withAlpha(rose, 44), withAlpha(rose, 0) },
                new float[]{ 0f, 0.52f, 1f }, Shader.TileMode.CLAMP);
        sunHaloPaint.setShader(sunHaloShader);
        sunCoreShader = new RadialGradient(sunCx, sunCy, sunR * 0.30f,
                new int[]{ withAlpha(sunCore, 232), withAlpha(sunCore, 176),
                        withAlpha(sunCore, 92), withAlpha(sunCore, 0) },
                new float[]{ 0f, 0.62f, 0.86f, 1f }, Shader.TileMode.CLAMP);
        sunCorePaint.setShader(sunCoreShader);
        // 太阳上缘的柔光霞：让太阳顶部向上渐隐（溶进粉色天幕）
        sunHazeShader = new RadialGradient(sunCx, sunCy - sunR * 0.66f, sunR * 0.62f,
                new int[]{ withAlpha(rose, 108), withAlpha(rose, 40), withAlpha(rose, 0) },
                new float[]{ 0f, 0.55f, 1f }, Shader.TileMode.CLAMP);
        sunHazePaint.setShader(sunHazeShader);

        // 幼苗：底端与插画带下沿相接，下半截被「今日任务」卡压住，
        // 于是该卡背后的磨砂背板里能透出被虚化的植物（§1.2 的关键效果）。
        sproutW = Math.min(dp(86f), w * 0.26f);
        sproutH = sproutW * 72f / 108f;
        sproutLeft = w * 0.56f;
        sproutTop = h - dp(4f) - sproutH;

        // 飘叶：确定性落位（固定比例），每帧只做位移与旋转
        leafCx[0] = w * 0.17f;
        leafCy[0] = h * 0.20f;
        leafSize[0] = dp(13f);
        leafPhase[0] = 0.15f;
        leafCx[1] = w * 0.33f;
        leafCy[1] = h * 0.52f;
        leafSize[1] = dp(10f);
        leafPhase[1] = 0.55f;
        leafCx[2] = w * 0.88f;
        leafCy[2] = h * 0.34f;
        leafSize[2] = dp(15f);
        leafPhase[2] = 0.82f;
        leafCx[3] = w * 0.47f;
        leafCy[3] = h * 0.11f;
        leafSize[3] = dp(9f);
        leafPhase[3] = 0.36f;
        leafCx[4] = w * 0.05f;
        leafCy[4] = h * 0.64f;
        leafSize[4] = dp(11f);
        leafPhase[4] = 0.66f;
    }

    /** 装饰不接管触摸事件 */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return false;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateTicker();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopTicker();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        updateTicker();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updateTicker();
    }

    // ---------------- 动画 ----------------

    private void updateTicker() {
        boolean shouldRun = isAttachedToWindow()
                && getWindowVisibility() == VISIBLE
                && getVisibility() == VISIBLE
                && !paused
                && Motion.animationsEnabled(getContext());
        if (shouldRun) {
            startTicker();
        } else {
            stopTicker();
        }
    }

    private void startTicker() {
        if (ticker != null) return;
        if (!Motion.animationsEnabled(getContext())) return;
        if (startMs == 0L) startMs = SystemClock.uptimeMillis();
        lastFrameMs = 0L;
        ticker = ValueAnimator.ofFloat(0f, 1f);
        ticker.setDuration(1000L);
        ticker.setRepeatCount(ValueAnimator.INFINITE);
        ticker.setInterpolator(new LinearInterpolator());
        ticker.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                long now = SystemClock.uptimeMillis();
                if (now - lastFrameMs < FRAME_MS) return;
                lastFrameMs = now;
                invalidate();
            }
        });
        ticker.start();
    }

    private void stopTicker() {
        if (ticker == null) return;
        ticker.removeAllUpdateListeners();
        ticker.cancel();
        ticker = null;
    }

    // ---------------- 绘制 ----------------

    @Override
    protected void onDraw(Canvas canvas) {
        if (bandShader == null || bandRect.isEmpty()) return;
        final float t = (SystemClock.uptimeMillis() - startMs) / 1000f;

        // 1) 天幕
        canvas.drawRect(bandRect, bandPaint);

        // 2) 太阳：外圈柔光 + 内芯
        canvas.drawCircle(sunCx, sunCy, sunR * 0.62f, sunHaloPaint);
        canvas.drawCircle(sunCx, sunCy, sunR * 0.30f, sunCorePaint);

        // 3) 幼苗
        if (sprout != null) {
            sprout.setBounds(Math.round(sproutLeft), Math.round(sproutTop),
                    Math.round(sproutLeft + sproutW), Math.round(sproutTop + sproutH));
            sprout.draw(canvas);
        }

        // 4) 飘叶：缓慢下落 + 轻摆
        for (int i = 0; i < LEAF_COUNT; i++) {
            Drawable d = leafDrawable[i];
            if (d == null) continue;
            float size = leafSize[i];
            float phase = leafPhase[i];
            float driftY = (float) Math.sin((t * 0.42f + phase) * 6.2832f) * dp(5f);
            float driftX = (float) Math.cos((t * 0.31f + phase) * 6.2832f) * dp(3.5f);
            float rotate = (float) Math.sin((t * 0.55f + phase) * 6.2832f) * 12f;
            int save = canvas.save();
            canvas.translate(leafCx[i] + driftX, leafCy[i] + driftY);
            canvas.rotate(rotate);
            d.setBounds(Math.round(-size / 2f), Math.round(-size / 2f),
                    Math.round(size / 2f), Math.round(size / 2f));
            d.setTint(leafTint[i]);
            d.setAlpha(215);
            d.draw(canvas);
            canvas.restoreToCount(save);
        }

        // 5) 太阳上缘的柔光霞（向上渐隐）：画在太阳之上，把太阳顶部溶进天幕
        canvas.drawCircle(sunCx, sunCy - sunR * 0.66f, sunR * 0.62f, sunHazePaint);
    }

    private float dp(float value) {
        return value * density;
    }

    private static int withAlpha(int color, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (color & 0x00FFFFFF) | (a << 24);
    }
}
