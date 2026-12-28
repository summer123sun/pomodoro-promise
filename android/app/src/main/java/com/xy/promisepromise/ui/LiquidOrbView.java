package com.xy.promisepromise.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 番茄液面球（PLAN-13 G2）：圆形玻璃容器内两层正弦波液面（高度按 已完成/总数 比例缓慢上升/起伏）
 * + 上升小气泡 + 顶部玻璃高光 + 外圈进度弧。中心数字由 RollingNumberView 叠加显示。
 * 尊重 Motion.animationsEnabled()：关闭动画时直接落到目标液面并停止波浪 ticker；detach 时取消动画。
 */
public class LiquidOrbView extends View {

    private static final float SUGGESTED_SIZE_DP = 104f;
    private static final float ARC_STROKE_DP = 5f;
    /** 无进度时底部保留的浅液面比例（避免 0/0 时球内空白死圈）。 */
    private static final float REST_LEVEL = 0.07f;

    private final float density;
    private final Paint glassFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glassHiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint waveBackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint waveFrontPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubblePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimHiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint crestPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final Path wavePath = new Path();
    private final RectF arcOval = new RectF();

    private float cx;
    private float cy;
    private float orbR;
    private float arcR;
    private float targetLevel = 0f;
    private float level = 0f;
    private ValueAnimator levelAnim;
    private ValueAnimator ticker;
    private long startMs;

    public LiquidOrbView(Context context) {
        this(context, null);
    }

    public LiquidOrbView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        initPaints(context);
    }

    private void initPaints(Context context) {
        int card = ContextCompat.getColor(context, R.color.card);
        int paper = ContextCompat.getColor(context, R.color.paper);
        int tomato = ContextCompat.getColor(context, R.color.tomato);
        int lineStrong = ContextCompat.getColor(context, R.color.line_strong);
        int glassHi = ContextCompat.getColor(context, R.color.glass_hi);

        glassFillPaint.setStyle(Paint.Style.FILL);
        glassFillPaint.setColor(paper);
        glassHiPaint.setStyle(Paint.Style.FILL);
        waveBackPaint.setStyle(Paint.Style.FILL);
        waveBackPaint.setColor(withAlpha(tomato, 88));
        waveFrontPaint.setStyle(Paint.Style.FILL);
        waveFrontPaint.setColor(withAlpha(tomato, 196));
        bubblePaint.setStyle(Paint.Style.FILL);
        bubblePaint.setColor(withAlpha(card, 120));
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(ARC_STROKE_DP * density);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setColor(withAlpha(lineStrong, 82));
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeWidth(ARC_STROKE_DP * density);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setColor(tomato);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(1.2f * density);
        rimPaint.setColor(withAlpha(lineStrong, 78));
        rimHiPaint.setStyle(Paint.Style.STROKE);
        rimHiPaint.setStrokeWidth(1.6f * density);
        rimHiPaint.setStrokeCap(Paint.Cap.ROUND);
        rimHiPaint.setColor(withAlpha(glassHi, 230));
        crestPaint.setStyle(Paint.Style.STROKE);
        crestPaint.setStrokeWidth(1.6f * density);
        crestPaint.setStrokeCap(Paint.Cap.ROUND);
        crestPaint.setStrokeJoin(Paint.Join.ROUND);
        crestPaint.setColor(withAlpha(glassHi, 214));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        cx = w / 2f;
        cy = h / 2f;
        float minDim = Math.min(w, h);
        arcR = minDim / 2f - 2f * density - ARC_STROKE_DP * density / 2f;
        orbR = Math.max(1f, arcR - ARC_STROKE_DP * density / 2f - 3f * density);
        int card = ContextCompat.getColor(getContext(), R.color.card);
        glassHiPaint.setShader(new RadialGradient(
                cx - orbR * 0.32f, cy - orbR * 0.38f, orbR * 1.5f,
                withAlpha(card, 180), withAlpha(card, 0), Shader.TileMode.CLAMP));
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int preferred = Math.round(SUGGESTED_SIZE_DP * density);
        int w = resolveSize(preferred, widthMeasureSpec);
        int h = resolveSize(preferred, heightMeasureSpec);
        int size = Math.min(w, h);
        setMeasuredDimension(size, size);
    }

    /** 设置目标液面 / 进度弧比例（0~1）；数值变化时平滑上升（尊重动画开关）。 */
    public void setLevel(float value) {
        float target = Math.max(0f, Math.min(1f, value));
        if (Math.abs(target - targetLevel) < 0.001f) return;
        targetLevel = target;
        cancelLevelAnim();
        if (!Motion.animationsEnabled(getContext())) {
            level = target;
            invalidate();
            return;
        }
        levelAnim = ValueAnimator.ofFloat(level, target);
        levelAnim.setDuration(780L);
        levelAnim.setInterpolator(Motion.springInterpolator());
        levelAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                level = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        levelAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (levelAnim == animation) {
                    levelAnim = null;
                    level = targetLevel;
                    invalidate();
                }
            }
        });
        levelAnim.start();
    }

    private void cancelLevelAnim() {
        if (levelAnim != null) {
            ValueAnimator a = levelAnim;
            levelAnim = null;
            a.cancel();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (orbR <= 0f) return;
        float t = (ticker != null) ? (SystemClock.uptimeMillis() - startMs) / 1000f : 0f;

        // 1) 玻璃容器底
        canvas.drawCircle(cx, cy, orbR, glassFillPaint);

        // 2) 液面（裁剪到球内）
        int save = canvas.save();
        clipPath.reset();
        clipPath.addCircle(cx, cy, orbR, Path.Direction.CW);
        canvas.clipPath(clipPath);

        // 无进度时保留底部浅液面（REST_LEVEL），比例越高液面越高
        float waveLevel = Math.max(level, REST_LEVEL);
        float surfaceY = cy + orbR - waveLevel * 2f * orbR;
        float amp = orbR * 0.055f * (0.65f + 0.35f * waveLevel);
        waveBackPaint.setAlpha(Math.round(64 + 24 * level));
        waveFrontPaint.setAlpha(Math.round(128 + 68 * level));
        drawWave(canvas, surfaceY, amp, 0.9f, 0f, 1.5f, t, waveBackPaint);
        drawWave(canvas, surfaceY + amp * 0.25f, amp * 0.85f, 1f, 0f, -2.1f, t + 1.1f, waveFrontPaint);
        // 液面顶部浪尖高光（玻璃反光边）
        drawCrest(canvas, surfaceY + amp * 0.25f, amp * 0.85f, 1f, 0f, -2.1f, t + 1.1f);
        if (level > 0.001f) drawBubbles(canvas, surfaceY, t);
        // 3) 球内顶部玻璃高光
        canvas.drawCircle(cx, cy, orbR, glassHiPaint);
        canvas.restoreToCount(save);

        // 4) 球边 + 左上高光弧
        canvas.drawCircle(cx, cy, orbR, rimPaint);
        arcOval.set(cx - orbR + density, cy - orbR + density, cx + orbR - density, cy + orbR - density);
        canvas.drawArc(arcOval, 205f, 62f, false, rimHiPaint);

        // 5) 外圈进度弧
        canvas.drawCircle(cx, cy, arcR, trackPaint);
        if (level > 0.001f) {
            arcOval.set(cx - arcR, cy - arcR, cx + arcR, cy + arcR);
            canvas.drawArc(arcOval, -90f, 360f * level, false, arcPaint);
        }
    }

    private void drawWave(Canvas canvas, float baseY, float amp, float ampScale, float offset,
                          float phaseShift, float t, Paint paint) {
        buildWavePath(baseY, amp, ampScale, offset, phaseShift, t, true);
        canvas.drawPath(wavePath, paint);
    }

    /** 液面顶部浪尖高光：与前景波同相位的开放曲线，描边玻璃高光色。 */
    private void drawCrest(Canvas canvas, float baseY, float amp, float ampScale, float offset,
                           float phaseShift, float t) {
        buildWavePath(baseY, amp, ampScale, offset, phaseShift, t, false);
        canvas.drawPath(wavePath, crestPaint);
    }

    private void buildWavePath(float baseY, float amp, float ampScale, float offset,
                               float phaseShift, float t, boolean closed) {
        wavePath.rewind();
        float left = cx - orbR - density;
        float right = cx + orbR + density;
        float step = Math.max(2f * density, orbR / 18f);
        float k = (float) (2.0 * Math.PI / (orbR * 1.5f));
        float phase = t * 1.55f + phaseShift;
        float bottom = cy + orbR + density;
        if (closed) wavePath.moveTo(left, bottom);
        boolean first = !closed;
        for (float x = left; x <= right + step; x += step) {
            float y = baseY + offset
                    + (float) (Math.sin(x * k + phase) * amp * ampScale
                    + Math.sin(x * k * 0.55f - phase * 0.8f) * amp * 0.35f);
            if (first) {
                wavePath.moveTo(x, y);
                first = false;
            } else {
                wavePath.lineTo(x, y);
            }
        }
        if (closed) {
            wavePath.lineTo(right + step, bottom);
            wavePath.close();
        }
    }

    private void drawBubbles(Canvas canvas, float surfaceY, float t) {
        float bottom = cy + orbR;
        float span = bottom - surfaceY;
        if (span < orbR * 0.25f) return;
        for (int i = 0; i < 3; i++) {
            float speed = 0.16f + i * 0.035f;
            float phase = ((t * speed + i * 0.37f) % 1.0f + 1.0f) % 1.0f;
            float r = orbR * (0.045f + 0.015f * (i % 2));
            float y = bottom - phase * span;
            if (y - r < surfaceY + r) continue;
            float bx = cx + orbR * ((i == 0) ? -0.42f : (i == 1 ? 0.34f : 0.04f));
            bx += (float) Math.sin(t * 1.4f + i * 1.7f) * orbR * 0.05f;
            canvas.drawCircle(bx, y, r, bubblePaint);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (Motion.animationsEnabled(getContext())) startTicker();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopTicker();
        cancelLevelAnim();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == View.VISIBLE && isAttachedToWindow()) {
            if (Motion.animationsEnabled(getContext())) startTicker();
        } else {
            stopTicker();
        }
        invalidate();
    }

    private void startTicker() {
        if (ticker != null) return;
        if (!Motion.animationsEnabled(getContext())) return;
        startMs = SystemClock.uptimeMillis();
        ticker = ValueAnimator.ofFloat(0f, 1f);
        ticker.setDuration(4000L);
        ticker.setRepeatCount(ValueAnimator.INFINITE);
        ticker.setRepeatMode(ValueAnimator.RESTART);
        ticker.setInterpolator(new LinearInterpolator());
        ticker.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                invalidate();
            }
        });
        ticker.start();
    }

    private void stopTicker() {
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }
}
