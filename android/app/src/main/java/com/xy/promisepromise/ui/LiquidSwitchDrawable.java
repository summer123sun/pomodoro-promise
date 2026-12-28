package com.xy.promisepromise.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 设置页「后台响铃」液态开关 Drawable（PLAN-18 §3 L2）。
 *
 * Track：48~50dp 胶囊滑轨——关闭态为米色凹槽（line 渐变 + 内阴影 + 细边），
 * 打开态叠加番茄→琥珀液态渐变 + 顶部高光 + 柔光外晕，切换时 220ms 渐变过渡。
 * Thumb：28dp 3D 玻璃球拇指——落影 + 白色玻璃径向渐变 + 顶部椭圆高光 + 高光点 + 底部内阴影 +
 * 关闭态 line_strong 细边 / 打开态 tomato 亮边 + tomato 柔光，切换时 300ms 弹性 Q 弹放大。
 * 两者均遵守 Motion.animationsEnabled()（关闭动画时直接落到终态）、setVisible / stop 清理瞬态动画器；
 * onDraw 不分配对象；颜色仅既有 R.color.* token + alpha / 混色派生。
 */
public final class LiquidSwitchDrawable {

    private static final long TRACK_ANIM_MS = 220L;
    private static final long THUMB_ANIM_MS = 220L;
    private static final long THUMB_POP_MS = 300L;

    private LiquidSwitchDrawable() {
    }

    // ---------------- 滑轨 ----------------

    public static final class Track extends Drawable {

        private final Context appContext;
        private final float density;
        private final int cTomato;
        private final int cAmber;
        private final int cLine;
        private final int cLineStrong;
        private final int cOnPrimary;
        private final int cInk;

        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint innerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final RectF rect = new RectF();
        private final RectF tempRect = new RectF();
        private final Path capsulePath = new Path();

        private LinearGradient offShader;
        private LinearGradient onShader;
        private LinearGradient glossShader;
        private LinearGradient innerShader;
        private boolean shadersReady;

        private boolean checked;
        private boolean stateInitialized;
        private float checkedValue;
        private boolean animationsOn;
        private boolean visible = true;
        private ValueAnimator stateAnim;
        private int alpha = 255;

        public Track(Context context) {
            appContext = context.getApplicationContext();
            density = context.getResources().getDisplayMetrics().density;
            animationsOn = Motion.animationsEnabled(appContext);
            cTomato = ContextCompat.getColor(context, R.color.tomato);
            cAmber = ContextCompat.getColor(context, R.color.amber);
            cLine = ContextCompat.getColor(context, R.color.line);
            cLineStrong = ContextCompat.getColor(context, R.color.line_strong);
            cOnPrimary = ContextCompat.getColor(context, R.color.on_primary);
            cInk = ContextCompat.getColor(context, R.color.ink);
            fillPaint.setStyle(Paint.Style.FILL);
            glossPaint.setStyle(Paint.Style.FILL);
            innerPaint.setStyle(Paint.Style.FILL);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeJoin(Paint.Join.ROUND);
            rimPaint.setStrokeCap(Paint.Cap.ROUND);
            glowPaint.setStyle(Paint.Style.STROKE);
        }

        @Override
        public int getIntrinsicWidth() {
            return Math.round(dp(50f));
        }

        @Override
        public int getIntrinsicHeight() {
            return Math.round(dp(28f));
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            super.onBoundsChange(bounds);
            if (bounds == null || bounds.isEmpty()) {
                shadersReady = false;
                return;
            }
            float inset = dp(0.8f);
            rect.set(bounds.left + inset, bounds.top + inset, bounds.right - inset, bounds.bottom - inset);
            if (rect.width() <= 0f || rect.height() <= 0f) {
                shadersReady = false;
                return;
            }
            float rad = rect.height() / 2f;
            capsulePath.reset();
            capsulePath.addRoundRect(rect, rad, rad, Path.Direction.CW);
            offShader = new LinearGradient(rect.left, rect.top, rect.left, rect.bottom,
                    new int[]{ blend(cLine, cOnPrimary, 0.34f), cLine, blend(cLine, cLineStrong, 0.48f) },
                    new float[]{ 0f, 0.52f, 1f }, Shader.TileMode.CLAMP);
            onShader = new LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                    new int[]{ cTomato, blend(cTomato, cAmber, 0.55f), cAmber },
                    new float[]{ 0f, 0.5f, 1f }, Shader.TileMode.CLAMP);
            glossShader = new LinearGradient(rect.left, rect.top, rect.left, rect.top + rect.height() * 0.62f,
                    new int[]{ cOnPrimary, withAlpha(cOnPrimary, 110), withAlpha(cOnPrimary, 0) },
                    new float[]{ 0f, 0.45f, 1f }, Shader.TileMode.CLAMP);
            innerShader = new LinearGradient(0f, rect.bottom - rect.height() * 0.46f, 0f, rect.bottom,
                    new int[]{ withAlpha(cInk, 0), cInk },
                    new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
            shadersReady = true;
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            if (!shadersReady || alpha <= 0) return;
            final float aScale = alpha / 255f;
            final float v = Math.max(0f, Math.min(1f, checkedValue));

            // 1) 打开态外柔光
            if (v > 0.01f) {
                glowPaint.setColor(withAlpha(cTomato, clampAlpha(Math.round(34f * v * aScale))));
                glowPaint.setStrokeWidth(dp(2.0f));
                tempRect.set(rect.left - dp(0.6f), rect.top - dp(0.6f),
                        rect.right + dp(0.6f), rect.bottom + dp(0.6f));
                canvas.drawRoundRect(tempRect, tempRect.height() / 2f, tempRect.height() / 2f, glowPaint);
            }

            // 2) 凹槽底（关闭态）
            fillPaint.setShader(offShader);
            fillPaint.setAlpha(alpha);
            canvas.drawPath(capsulePath, fillPaint);

            // 3) 液态滑轨（打开态叠加）
            if (v > 0.001f) {
                fillPaint.setShader(onShader);
                fillPaint.setAlpha(clampAlpha(Math.round(255f * v * aScale)));
                canvas.drawPath(capsulePath, fillPaint);
            }
            fillPaint.setShader(null);

            // 4) 裁剪在胶囊内：顶部高光 + 底部内阴影
            canvas.save();
            canvas.clipPath(capsulePath);
            glossPaint.setShader(glossShader);
            glossPaint.setAlpha(clampAlpha(Math.round((120f + 100f * v) * aScale)));
            canvas.drawRect(rect.left, rect.top, rect.right, rect.top + rect.height() * 0.62f, glossPaint);
            glossPaint.setShader(null);
            innerPaint.setShader(innerShader);
            innerPaint.setAlpha(clampAlpha(Math.round((58f + 34f * v) * aScale)));
            canvas.drawRect(rect.left, rect.bottom - rect.height() * 0.46f, rect.right, rect.bottom, innerPaint);
            innerPaint.setShader(null);
            canvas.restore();

            // 5) 细边（关闭态 line_strong 轮廓 + 打开态白色亮边）
            rimPaint.setStrokeWidth(dp(1.0f));
            rimPaint.setColor(withAlpha(cLineStrong, clampAlpha(Math.round(104f * (1f - v) * aScale))));
            canvas.drawPath(capsulePath, rimPaint);
            rimPaint.setStrokeWidth(dp(1.1f));
            rimPaint.setColor(withAlpha(cOnPrimary, clampAlpha(Math.round((96f + 84f * v) * aScale))));
            canvas.drawPath(capsulePath, rimPaint);
        }

        @Override
        public boolean onStateChange(int[] stateSet) {
            boolean now = false;
            if (stateSet != null) {
                for (int i = 0; i < stateSet.length; i++) {
                    if (stateSet[i] == android.R.attr.state_checked) {
                        now = true;
                        break;
                    }
                }
            }
            if (!stateInitialized) {
                stateInitialized = true;
                checked = now;
                checkedValue = now ? 1f : 0f;
                invalidateSelf();
                return true;
            }
            if (now != checked) {
                checked = now;
                animateTo(now ? 1f : 0f);
            }
            return true;
        }

        private void animateTo(float target) {
            if (stateAnim != null) {
                stateAnim.cancel();
                stateAnim = null;
            }
            if (!animationsOn) {
                checkedValue = target;
                invalidateSelf();
                return;
            }
            stateAnim = ValueAnimator.ofFloat(checkedValue, target);
            stateAnim.setDuration(TRACK_ANIM_MS);
            stateAnim.setInterpolator(new DecelerateInterpolator());
            stateAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    checkedValue = (Float) animation.getAnimatedValue();
                    invalidateSelf();
                }
            });
            stateAnim.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    stateAnim = null;
                }
            });
            stateAnim.start();
        }

        @Override
        public boolean setVisible(boolean visible, boolean restart) {
            boolean changed = super.setVisible(visible, restart);
            this.visible = visible;
            animationsOn = Motion.animationsEnabled(appContext);
            if (!visible) {
                cancelAnim();
                checkedValue = checked ? 1f : 0f;
            }
            if (changed) invalidateSelf();
            return changed;
        }

        /** 清理瞬态动画器（不可见 / 页面停止）。 */
        public void stop() {
            cancelAnim();
            checkedValue = checked ? 1f : 0f;
            invalidateSelf();
        }

        private void cancelAnim() {
            if (stateAnim != null) {
                stateAnim.cancel();
                stateAnim = null;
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
            // 仅使用既有 token，无外部滤镜
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        private float dp(float value) {
            return value * density;
        }

        private static int blend(int c1, int c2, float ratio) {
            return LiquidSwitchDrawable.blend(c1, c2, ratio);
        }
    }

    // ---------------- 3D 玻璃球拇指 ----------------

    public static final class Thumb extends Drawable {

        private final Context appContext;
        private final float density;
        private final int cOnPrimary;
        private final int cCard;
        private final int cLine;
        private final int cLineStrong;
        private final int cTomato;
        private final int cInk;

        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint facePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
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
        private float cx;
        private float cy;
        private float radiusPx;
        private boolean shadersReady;

        private boolean checked;
        private boolean stateInitialized;
        private float checkedValue;
        private float pop;
        private boolean animationsOn;
        private boolean visible = true;
        private ValueAnimator stateAnim;
        private ValueAnimator popAnim;
        private int alpha = 255;

        public Thumb(Context context) {
            appContext = context.getApplicationContext();
            density = context.getResources().getDisplayMetrics().density;
            animationsOn = Motion.animationsEnabled(appContext);
            cOnPrimary = ContextCompat.getColor(context, R.color.on_primary);
            cCard = ContextCompat.getColor(context, R.color.card);
            cLine = ContextCompat.getColor(context, R.color.line);
            cLineStrong = ContextCompat.getColor(context, R.color.line_strong);
            cTomato = ContextCompat.getColor(context, R.color.tomato);
            cInk = ContextCompat.getColor(context, R.color.ink);
            shadowPaint.setStyle(Paint.Style.FILL);
            facePaint.setStyle(Paint.Style.FILL);
            glossPaint.setStyle(Paint.Style.FILL);
            shadePaint.setStyle(Paint.Style.FILL);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeCap(Paint.Cap.ROUND);
            glowPaint.setStyle(Paint.Style.STROKE);
            markPaint.setStyle(Paint.Style.FILL);
            glossShader = new RadialGradient(0f, 0f, 1f,
                    new int[]{ cOnPrimary, withAlpha(cOnPrimary, 120), withAlpha(cOnPrimary, 0) },
                    new float[]{ 0f, 0.55f, 1f }, Shader.TileMode.CLAMP);
        }

        @Override
        public int getIntrinsicWidth() {
            return Math.round(dp(28f));
        }

        @Override
        public int getIntrinsicHeight() {
            return Math.round(dp(28f));
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            super.onBoundsChange(bounds);
            if (bounds == null || bounds.isEmpty()) {
                shadersReady = false;
                return;
            }
            cx = bounds.exactCenterX();
            cy = bounds.exactCenterY() - dp(0.4f);
            radiusPx = Math.min(bounds.width(), bounds.height()) / 2f - dp(2.0f);
            if (radiusPx <= dp(2f)) {
                shadersReady = false;
                return;
            }
            faceRect.set(cx - radiusPx, cy - radiusPx, cx + radiusPx, cy + radiusPx);
            facePath.reset();
            facePath.addCircle(cx, cy, radiusPx, Path.Direction.CW);
            faceShader = new RadialGradient(cx - radiusPx * 0.36f, cy - radiusPx * 0.42f, radiusPx * 1.65f,
                    new int[]{ cOnPrimary, blend(cCard, cLine, 0.20f), blend(cCard, cLineStrong, 0.34f) },
                    new float[]{ 0f, 0.55f, 1f }, Shader.TileMode.CLAMP);
            shadeShader = new LinearGradient(0f, cy + radiusPx * 0.25f, 0f, cy + radiusPx,
                    new int[]{ withAlpha(cInk, 0), cInk },
                    new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
            shadersReady = true;
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            if (!shadersReady || alpha <= 0) return;
            final float aScale = alpha / 255f;
            final float r = radiusPx;
            final float v = Math.max(0f, Math.min(1f, checkedValue));
            final float popScale = 1f + 0.14f * (float) Math.sin(Math.PI * Math.max(0f, Math.min(1f, pop)));

            // 1) 落影（不随 pop 缩放，贴地更稳）
            shadowPaint.setColor(withAlpha(cInk, clampAlpha(Math.round(40f * aScale))));
            ovalRect.set(cx - r * 0.84f, cy + r * 0.36f, cx + r * 0.84f, cy + r * 0.98f);
            canvas.drawOval(ovalRect, shadowPaint);

            canvas.save();
            canvas.scale(popScale, popScale, cx, cy);

            // 2) 打开态柔光晕
            if (v > 0.01f) {
                glowPaint.setColor(withAlpha(cTomato, clampAlpha(Math.round(48f * v * aScale))));
                glowPaint.setStrokeWidth(dp(1.8f));
                canvas.drawCircle(cx, cy, r + dp(1.1f), glowPaint);
            }

            // 3) 白色玻璃球面
            facePaint.setShader(faceShader);
            facePaint.setAlpha(alpha);
            canvas.drawCircle(cx, cy, r, facePaint);
            facePaint.setShader(null);

            // 4) 底部内阴影（裁剪在球内）
            canvas.save();
            canvas.clipPath(facePath);
            shadePaint.setShader(shadeShader);
            shadePaint.setAlpha(clampAlpha(Math.round(34f * aScale)));
            canvas.drawRect(faceRect.left, cy + r * 0.20f, faceRect.right, faceRect.bottom, shadePaint);
            shadePaint.setShader(null);
            canvas.restore();

            // 5) 顶部椭圆高光
            canvas.save();
            canvas.translate(cx - r * 0.28f, cy - r * 0.50f);
            float gr = r * 0.72f;
            canvas.scale(gr, gr * 0.56f);
            glossPaint.setShader(glossShader);
            glossPaint.setAlpha(clampAlpha(Math.round((188f + 34f * v) * aScale)));
            canvas.drawCircle(0f, 0f, 1f, glossPaint);
            glossPaint.setShader(null);
            canvas.restore();

            // 6) 亮边（关闭态 line_strong / 打开态 tomato）
            rimPaint.setStrokeWidth(dp(1.0f));
            rimPaint.setColor(withAlpha(cLineStrong, clampAlpha(Math.round(138f * (1f - v) * aScale))));
            canvas.drawCircle(cx, cy, r - dp(0.5f), rimPaint);
            rimPaint.setStrokeWidth(dp(1.15f));
            rimPaint.setColor(withAlpha(cTomato, clampAlpha(Math.round(190f * v * aScale))));
            canvas.drawCircle(cx, cy, r - dp(0.5f), rimPaint);

            // 7) 高光点
            markPaint.setColor(withAlpha(cOnPrimary, clampAlpha(Math.round(230f * aScale))));
            canvas.drawCircle(cx - r * 0.34f, cy - r * 0.42f, r * 0.14f, markPaint);

            canvas.restore();
        }

        @Override
        public boolean onStateChange(int[] stateSet) {
            boolean now = false;
            if (stateSet != null) {
                for (int i = 0; i < stateSet.length; i++) {
                    if (stateSet[i] == android.R.attr.state_checked) {
                        now = true;
                        break;
                    }
                }
            }
            if (!stateInitialized) {
                stateInitialized = true;
                checked = now;
                checkedValue = now ? 1f : 0f;
                invalidateSelf();
                return true;
            }
            if (now != checked) {
                checked = now;
                animateChecked(now ? 1f : 0f);
                startPop();
            }
            return true;
        }

        private void animateChecked(float target) {
            if (stateAnim != null) {
                stateAnim.cancel();
                stateAnim = null;
            }
            if (!animationsOn) {
                checkedValue = target;
                invalidateSelf();
                return;
            }
            stateAnim = ValueAnimator.ofFloat(checkedValue, target);
            stateAnim.setDuration(THUMB_ANIM_MS);
            stateAnim.setInterpolator(new DecelerateInterpolator());
            stateAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    checkedValue = (Float) animation.getAnimatedValue();
                    invalidateSelf();
                }
            });
            stateAnim.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    stateAnim = null;
                }
            });
            stateAnim.start();
        }

        private void startPop() {
            if (popAnim != null) {
                popAnim.cancel();
                popAnim = null;
            }
            if (!animationsOn) {
                pop = 0f;
                return;
            }
            popAnim = ValueAnimator.ofFloat(0f, 1f);
            popAnim.setDuration(THUMB_POP_MS);
            popAnim.setInterpolator(new LinearInterpolator());
            popAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    pop = (Float) animation.getAnimatedValue();
                    invalidateSelf();
                }
            });
            popAnim.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    pop = 0f;
                    popAnim = null;
                    invalidateSelf();
                }
            });
            popAnim.start();
        }

        @Override
        public boolean setVisible(boolean visible, boolean restart) {
            boolean changed = super.setVisible(visible, restart);
            this.visible = visible;
            animationsOn = Motion.animationsEnabled(appContext);
            if (!visible) {
                cancelAnims();
                checkedValue = checked ? 1f : 0f;
                pop = 0f;
            }
            if (changed) invalidateSelf();
            return changed;
        }

        /** 清理瞬态动画器（不可见 / 页面停止）。 */
        public void stop() {
            cancelAnims();
            checkedValue = checked ? 1f : 0f;
            pop = 0f;
            invalidateSelf();
        }

        private void cancelAnims() {
            if (stateAnim != null) {
                stateAnim.cancel();
                stateAnim = null;
            }
            if (popAnim != null) {
                popAnim.cancel();
                popAnim = null;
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
            // 仅使用既有 token，无外部滤镜
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        private float dp(float value) {
            return value * density;
        }

        private static int blend(int c1, int c2, float ratio) {
            return LiquidSwitchDrawable.blend(c1, c2, ratio);
        }
    }

    // ---------------- 共用工具 ----------------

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
