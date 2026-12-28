package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 计时页氛围层（PLAN-19 §5，本轮复审收口）。
 *
 * 用户复审意见：「计时页的水效果看着不好看，换掉」。上一轮叠在计时页上的
 * 极光旋转光环、同心涟漪、玻璃水泡与水光焦散光带相互叠加，视觉上读成流动的水纹，
 * 与圆环这一唯一焦点抢注意力，因此本轮整体移除。
 *
 * 当前只保留两层，都极安静：
 *  1) 跟随圆环焦点的柔和径向背光：以焦点 (fx,fy) 为中心、半径 R×1.55 的径向柔光
 *     （on_primary 峰值 α 84 → α 26 → 0），让圆环从暖纸底色上浮起而不形成任何纹路；
 *  2) 少量上浮光尘：8 枚柔光点自底部缓慢上浮（6~11dp/s，横向 sin 摇摆 6~14dp，
 *     尺寸 1.4~2.6dp，amber / tomato / teal 轮换，α 峰值 ≤ 24），运行态略亮、暂停态减半。
 *
 * 已移除的绘制层（不保留死代码）：极光旋转光环（SweepGradient）、同心涟漪、
 * 玻璃水泡、水光焦散光带、草坡与草叶、流云、星芒、前景虚化光斑（MODE_FRONT），
 * 以及随之失效的 setMode / MODE_FRONT 分支与前景实例（ambient_front）。
 *
 * 接口：
 *  - setFocus(cxPx, cyPx, outerRadiusPx)：ring 中心与环外半径（坐标相对 today_root）；
 *  - setTimerState(state, urgent)：0 空闲 / 1 运行 / 2 暂停，urgent = 运行且剩 ≤10s；
 *  - setScrollOffset(dy)：滚动视差（背光与光尘按不同系数反向缓移）。
 *
 * 动效与生命周期：单一 ValueAnimator ticker（仅 invalidate，相位由 SystemClock 机时计算）；
 * onAttachedToWindow / onVisibilityChanged / onWindowVisibilityChanged / onDetachedFromWindow 启停；
 * 尊重 Motion.animationsEnabled()（关闭时画静态终态 t=0，不启动 ticker）；
 * 纯装饰层：不可点击 / 不可聚焦 / importantForAccessibility=no，onTouchEvent 恒返回 false，触摸穿透到下层。
 *
 * 缓存：Paint / Matrix / RectF / Shader 全部字段复用，onDraw 不分配对象；
 * 所有径向渐变均为单位半径 RadialGradient + Matrix 缩放平移；颜色全部取自 R.color.* 既有 token + alpha 派生，无硬编码色值。
 */
public class TimerAmbientView extends View {

    private static final int STATE_IDLE = 0;
    private static final int STATE_RUNNING = 1;
    private static final int STATE_PAUSED = 2;

    private static final float TWO_PI = (float) (Math.PI * 2.0);
    private static final float FOCUS_FALLBACK_R_FRAC = 0.36f;
    private static final float FOCUS_FALLBACK_Y_FRAC = 0.42f;

    // ---- 径向背光 ----
    /** 背光半径相对环外半径的倍数 */
    private static final float BACKLIGHT_R_FACTOR = 1.55f;
    /** 背光峰值 α（较上一轮 150 明显下调，避免在暖纸底色上形成光斑） */
    private static final float BACKLIGHT_HI_ALPHA = 84f;
    private static final float BACKLIGHT_MID_ALPHA = 26f;
    private static final float BACKLIGHT_MID_STOP = 0.55f;

    // ---- 上浮光尘 ----
    private static final int DUST_COUNT = 8;
    private static final int[] DUST_COLOR_RES = { R.color.amber, R.color.tomato, R.color.teal, R.color.amber };
    private static final int[] DUST_PAL = { 0, 2, 1, 3, 0, 2, 3, 1 };
    private static final float[] DUST_SIZE_DP = { 1.8f, 2.4f, 1.6f, 2.2f, 2.6f, 1.4f, 2.0f, 2.4f };
    private static final float[] DUST_SPEED_DP = { 6.5f, 9f, 7.5f, 11f, 8f, 6f, 10f, 9.5f };
    private static final float[] DUST_SWAY_DP = { 8f, 12f, 6f, 14f, 10f, 7f, 11f, 9f };
    private static final float[] DUST_X_FRAC = { 0.14f, 0.26f, 0.38f, 0.52f, 0.64f, 0.74f, 0.84f, 0.92f };
    private static final float[] DUST_PHASE = { 0.0f, 0.37f, 0.11f, 0.53f, 0.78f, 0.29f, 0.91f, 0.62f };
    private static final float[] DUST_PEAK = { 20f, 24f, 16f, 22f, 18f, 24f, 20f, 18f };
    private static final float DUST_MAX_ALPHA = 24f;
    private static final float DUST_PARALLAX = 0.05f;
    private static final float DUST_TRAVEL_EXTRA_DP = 30f;
    private static final float DUST_BOTTOM_EXTRA_DP = 14f;

    private final float density;
    private final int colorOnPrimary;
    private final int[] dustColors = new int[DUST_COUNT];

    private final Paint backlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dustPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dustRect = new RectF();
    private final Matrix unitMatrix = new Matrix();

    private RadialGradient backlightShader;

    private float focusX;
    private float focusY;
    private float focusRadius;
    private float scrollOffset;

    private int timerState = STATE_IDLE;
    private boolean urgent;

    private boolean animationsOn;
    private ValueAnimator ticker;
    private long tickBaseMs;
    private float seconds;
    private float secBase;

    public TimerAmbientView(Context context) {
        this(context, null);
    }

    public TimerAmbientView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        animationsOn = Motion.animationsEnabled(context);
        colorOnPrimary = ContextCompat.getColor(context, R.color.on_primary);
        for (int i = 0; i < DUST_COUNT; i++) {
            dustColors[i] = ContextCompat.getColor(context, DUST_COLOR_RES[DUST_PAL[i]]);
        }
        backlightPaint.setStyle(Paint.Style.FILL);
        dustPaint.setStyle(Paint.Style.FILL);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** 圆环焦点：中心坐标与环外半径（相对 today_root）。 */
    public void setFocus(float cx, float cy, float outerRadiusPx) {
        if (focusX == cx && focusY == cy && focusRadius == outerRadiusPx) return;
        focusX = cx;
        focusY = cy;
        focusRadius = outerRadiusPx;
        rebuildBacklight();
        invalidate();
    }

    /** 计时状态：0 空闲 / 1 运行 / 2 暂停；urgent = 运行且剩 ≤10s。 */
    public void setTimerState(int state, boolean urgent) {
        if (timerState == state && this.urgent == urgent) return;
        timerState = state;
        this.urgent = urgent;
        invalidate();
    }

    /** 滚动视差（today_scroll 的 scrollY）。 */
    public void setScrollOffset(int dy) {
        if (scrollOffset == dy) return;
        scrollOffset = dy;
        invalidate();
    }

    /** 仅在焦点变化时重建径向背光 shader（onDraw 路径不分配）。 */
    private void rebuildBacklight() {
        if (focusRadius <= 0f) {
            backlightShader = null;
            return;
        }
        backlightShader = new RadialGradient(0f, 0f, 1f,
                new int[]{ withAlpha(colorOnPrimary, Math.round(BACKLIGHT_HI_ALPHA)),
                        withAlpha(colorOnPrimary, Math.round(BACKLIGHT_MID_ALPHA)),
                        withAlpha(colorOnPrimary, 0) },
                new float[]{ 0f, BACKLIGHT_MID_STOP, 1f }, Shader.TileMode.CLAMP);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        if (focusRadius <= 0f) {
            // 焦点未就绪时用屏幕中心兜底，保证首帧即有柔和背光
            focusX = w * 0.5f;
            focusY = h * FOCUS_FALLBACK_Y_FRAC;
            focusRadius = Math.min(w, h) * FOCUS_FALLBACK_R_FRAC;
        }
        rebuildBacklight();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final int w = getWidth();
        final int h = getHeight();
        if (w <= 0 || h <= 0) return;
        final float t = (animationsOn && ticker != null) ? seconds : 0f;

        // 1) 跟随圆环焦点的柔和径向背光
        if (backlightShader != null) {
            float radius = Math.max(1f, focusRadius * BACKLIGHT_R_FACTOR);
            unitMatrix.reset();
            unitMatrix.setScale(radius, radius);
            unitMatrix.postTranslate(focusX, focusY - scrollOffset * 0.02f);
            backlightShader.setLocalMatrix(unitMatrix);
            backlightPaint.setShader(backlightShader);
            backlightPaint.setAlpha(stateAlpha());
            canvas.drawCircle(focusX, focusY - scrollOffset * 0.02f, radius, backlightPaint);
            backlightPaint.setShader(null);
        }

        // 2) 少量上浮光尘
        drawDust(canvas, w, h, t);
    }

    /** 上浮光尘：自底部缓慢上浮 + 横向轻摆，α 峰值受 DUST_MAX_ALPHA 约束。 */
    private void drawDust(Canvas canvas, int w, int h, float t) {
        final float travel = h + dp(DUST_BOTTOM_EXTRA_DP + DUST_TRAVEL_EXTRA_DP);
        final float shift = scrollOffset * DUST_PARALLAX;
        final float alphaScale = stateAlpha() / 255f;
        for (int i = 0; i < DUST_COUNT; i++) {
            float raw = t / (26f + i * 1.7f) + DUST_PHASE[i];
            float p = raw - (float) Math.floor(raw);
            float fade = (float) Math.sin(Math.PI * p);
            if (fade <= 0.02f) continue;
            float r = DUST_SIZE_DP[i] * density;
            float x = DUST_X_FRAC[i] * w
                    + (float) Math.sin(t * 0.42f + DUST_PHASE[i] * TWO_PI) * DUST_SWAY_DP[i] * density;
            float y = h + dp(DUST_BOTTOM_EXTRA_DP) - p * travel + shift;
            if (y < -dp(30f) || y > h + dp(30f)) continue;
            int a = clampAlpha(Math.round(Math.min(DUST_MAX_ALPHA, DUST_PEAK[i]) * fade * alphaScale));
            if (a <= 2) continue;
            dustPaint.setColor(withAlpha(dustColors[i], a));
            dustRect.set(x - r, y - r, x + r, y + r);
            canvas.drawOval(dustRect, dustPaint);
        }
    }

    /** 状态对强度的影响：运行最亮、暂停减半、空闲略收。 */
    private int stateAlpha() {
        switch (timerState) {
            case STATE_RUNNING:
                return 255;
            case STATE_PAUSED:
                return 150;
            default:
                return urgent ? 235 : 215;
        }
    }

    // ---------------- 生命周期 / ticker ----------------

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
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updateTicker();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        updateTicker();
    }

    /** 只有「已挂载 + 可见 + 系统允许动画」时才跑 ticker。 */
    private void updateTicker() {
        animationsOn = Motion.animationsEnabled(getContext());
        boolean visible = isAttachedToWindow() && getWindowVisibility() == VISIBLE
                && getVisibility() == VISIBLE && isShown();
        if (visible && animationsOn) {
            startTicker();
        } else {
            stopTicker();
        }
    }

    private void startTicker() {
        if (ticker != null) return;
        tickBaseMs = SystemClock.uptimeMillis();
        seconds = secBase;
        ticker = ValueAnimator.ofFloat(0f, 1f);
        ticker.setDuration(1000L);
        ticker.setRepeatCount(ValueAnimator.INFINITE);
        ticker.setInterpolator(new LinearInterpolator());
        ticker.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                seconds = secBase + (SystemClock.uptimeMillis() - tickBaseMs) / 1000f;
                invalidate();
            }
        });
        ticker.start();
    }

    private void stopTicker() {
        if (ticker == null) return;
        secBase = secBase + (SystemClock.uptimeMillis() - tickBaseMs) / 1000f;
        seconds = secBase;
        ticker.cancel();
        ticker = null;
    }

    // ---------------- 纯装饰层：触摸穿透 ----------------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return false;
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
}
