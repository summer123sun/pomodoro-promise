// Lucian UX/UI Prompt #001 Liquid glass button · MIT License · https://lucianlabs.dev/uxui-prompt/#001
package com.xy.promisepromise.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 过渡动效工具（SPEC §15.5 / §20.2 / PLAN-9 §3）。
 *
 * 只用框架自带动画能力（ViewPropertyAnimator / ValueAnimator），**零新依赖**；
 * 并且**尊重系统「移除动画」开关**：ANIMATOR_DURATION_SCALE == 0 时一律不播。
 *
 * PLAN-9 步骤 B 新增：
 *  - enterUp3D：带 rotationX 8°→0 的 3D 卡片入场（先 setCameraDistance 防透视畸变）；
 *  - enterStagger：标题 / 卡片错峰入场（enterUp3D + 延迟）；
 *  - sheen(View)：玻璃高光单向扫过（600ms，不循环；通过 ViewOverlay 叠加，进入 / 按下触发一次）。
 */
public final class Motion {

    /** 环形进度插值时长 */
    public static final long RING = 400L;
    /** 画 X / 填方格 */
    public static final long MARK = 150L;
    /** 页面切换淡入 */
    public static final long PAGE = 120L;
    /** 列表项逐项延迟 */
    public static final long ITEM_STAGGER = 20L;
    /** 列表项进场时长 */
    public static final long ITEM = 180L;
    /** 列表项进场位移（dp） */
    public static final float ITEM_OFFSET_DP = 8f;
    /** PLAN-8：区块入场（淡入 + 上浮 + 轻微弹性缩放） */
    public static final long ENTER = 420L;
    /** PLAN-8：按压反馈 */
    public static final long PRESS = 160L;
    /** PLAN-8：底部导航指示器滑动 */
    public static final long NAV = 320L;
    /** lucian #001：玻璃按钮按下 squash 压缩（约 120ms Decelerate） */
    public static final long SQUASH_PRESS = 120L;
    /** lucian #001：玻璃按钮松开 / 取消回弹（550ms spring） */
    public static final long SQUASH_RELEASE = 550L;
    /** PLAN-9：玻璃高光单向扫过时长（不循环） */
    public static final long SHEEN = 600L;
    /** 分步引导：切屏时长（新屏淡入 + 上移） */
    public static final long STEP_PAGE = 280L;
    /** 分步引导：旧屏淡出时长（淡出 + 上移） */
    public static final long STEP_EXIT = 180L;
    /** 分步引导：屏内元素错峰入场时长 */
    public static final long STEP_ELEMENT = 220L;
    /** 分步引导：屏内元素错峰间隔（标题 → 按钮 → 说明） */
    public static final long STEP_STAGGER = 60L;
    /** 分步引导：新屏上移位移（dp） */
    public static final float STEP_OFFSET_DP = 18f;
    /** 分步引导：进度点切换缩放时长 */
    public static final long STEP_DOT = 220L;
    /** 分步引导：示例按钮呼吸扫光的循环间隔 */
    public static final long STEP_BREATH = 2600L;

    /** 入场位移 20dp / 初始缩放 0.96 / 按压缩放 0.96（PLAN-8 §20.2） */
    private static final float ENTER_OFFSET_DP = 20f;
    private static final float ENTER_SCALE = 0.96f;
    private static final float PRESS_SCALE = 0.96f;
    /** PLAN-9：3D 卡片入场初始 rotationX（度） */
    private static final float ENTER_TILT_DEG = 8f;

    private Motion() {
    }

    /**
     * 系统「移除动画」开关是否关闭。
     * Settings.Global.ANIMATOR_DURATION_SCALE == 0 表示用户要求去掉所有动画。
     */
    public static boolean animationsEnabled(Context context) {
        if (context == null) return true;
        try {
            float scale = Settings.Global.getFloat(
                    context.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            return scale > 0f;
        } catch (Exception e) {
            // 读不到就按「有动画」处理，不因异常影响功能
            return true;
        }
    }

    /** 弹性过冲插值（cubic-bezier 0.34, 1.56, 0.64, 1）：回弹 / 指示器滑动（PLAN-8 §20.2）。 */
    public static Interpolator springInterpolator() {
        return new PathInterpolator(0.34f, 1.56f, 0.64f, 1f);
    }

    /** 更明显的弹簧回弹（cubic-bezier 0.22, 1.82, 0.48, 1）：PLAN-14 §1.3 票扇选中切换。 */
    public static Interpolator springStrongInterpolator() {
        return new PathInterpolator(0.22f, 1.82f, 0.48f, 1f);
    }

    /** 列表项进场：淡入 + 8dp 位移，逐项 stagger 20ms（from 之前的项不动）。 */
    public static void staggerIn(ViewGroup container, int from) {
        if (container == null) return;
        if (!animationsEnabled(container.getContext())) return;
        float density = container.getResources().getDisplayMetrics().density;
        int count = container.getChildCount();
        for (int i = Math.max(0, from); i < count; i++) {
            View child = container.getChildAt(i);
            if (child == null) continue;
            child.setAlpha(0f);
            child.setTranslationY(ITEM_OFFSET_DP * density);
            child.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(ITEM)
                    .setStartDelay((i - Math.max(0, from)) * ITEM_STAGGER)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

    /** 页面切换：120ms 淡入。 */
    public static void fadeIn(View view) {
        if (view == null) return;
        if (!animationsEnabled(view.getContext())) return;
        view.setAlpha(0f);
        view.animate().alpha(1f).setDuration(PAGE).start();
    }

    /**
     * 区块入场（PLAN-8 §20.2）：淡入 + 20dp 上浮 + 0.96 → 1 弹性缩放，可延迟（错峰）。
     * 系统关闭动画时直接落到终态，不做任何动画。
     */
    public static void enterUp(View view, long delayMs) {
        if (view == null) return;
        if (!animationsEnabled(view.getContext())) {
            resetEnterTransform(view);
            return;
        }
        float density = view.getResources().getDisplayMetrics().density;
        view.setAlpha(0f);
        view.setTranslationY(ENTER_OFFSET_DP * density);
        view.setScaleX(ENTER_SCALE);
        view.setScaleY(ENTER_SCALE);
        view.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(ENTER)
                .setStartDelay(Math.max(0L, delayMs))
                .setInterpolator(springInterpolator())
                .start();
    }

    /**
     * 3D 卡片入场（PLAN-9 §3）：淡入 + 20dp 上浮 + 0.96 → 1 弹性缩放 + rotationX 8° → 0。
     * 先 setCameraDistance（8000dp 等效像素）避免透视畸变；系统关闭动画时直接落到终态。
     */
    public static void enterUp3D(View view, long delayMs) {
        enterUp3D(view, delayMs, ENTER_OFFSET_DP, ENTER_SCALE, ENTER_TILT_DEG, ENTER);
    }

    /**
     * 可定制 3D 卡片入场（PLAN-14 §1.3）：淡入 + offsetDp 上浮 + scaleFrom → 1 + rotationX tiltDeg → 0。
     * 先 setCameraDistance（8000dp 等效像素）避免透视畸变；系统关闭动画时直接落到终态。
     */
    public static void enterUp3D(View view, long delayMs, float offsetDp, float scaleFrom,
                                 float tiltDeg, long durationMs) {
        if (view == null) return;
        if (!animationsEnabled(view.getContext())) {
            resetEnterTransform(view);
            return;
        }
        float density = view.getResources().getDisplayMetrics().density;
        view.setCameraDistance(8000f * density);
        view.setAlpha(0f);
        view.setTranslationY(offsetDp * density);
        view.setScaleX(scaleFrom);
        view.setScaleY(scaleFrom);
        view.setRotationX(tiltDeg);
        view.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .rotationX(0f)
                .setDuration(Math.max(1L, durationMs))
                .setStartDelay(Math.max(0L, delayMs))
                .setInterpolator(springInterpolator())
                .start();
    }

    /** 错峰入场：第 i 个视图延迟 i * stepMs，逐个 3D 上浮淡入（标题 → 卡片 → 按钮）。 */
    public static void enterStagger(long stepMs, View... views) {
        if (views == null) return;
        long step = Math.max(0L, stepMs);
        for (int i = 0; i < views.length; i++) {
            View v = views[i];
            if (v == null) continue;
            enterUp3D(v, i * step);
        }
    }

    // ---------------- 分步引导：切屏 / 元素错峰 / 进度点 ----------------

    /**
     * 分步引导切屏：旧屏淡出 + 轻微上移（STEP_EXIT）。
     * 系统关闭动画时直接落位（alpha 1 / 位移 0），不播任何动画。
     */
    public static void stepExit(View page) {
        if (page == null) return;
        if (!animationsEnabled(page.getContext())) {
            page.setAlpha(1f);
            page.setTranslationY(0f);
            return;
        }
        float density = page.getResources().getDisplayMetrics().density;
        page.animate().cancel();
        page.animate()
                .alpha(0f)
                .translationY(-STEP_OFFSET_DP / 2f * density)
                .setDuration(STEP_EXIT)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    /**
     * 分步引导切屏：新屏淡入 + 上移进场（STEP_PAGE，弹簧插值）。
     * 屏内元素再按 elementEnter 错峰入场；系统关闭动画时直接落位。
     */
    public static void stepEnter(View page) {
        if (page == null) return;
        if (!animationsEnabled(page.getContext())) {
            resetStepTransform(page);
            return;
        }
        float density = page.getResources().getDisplayMetrics().density;
        page.animate().cancel();
        page.setAlpha(0f);
        page.setTranslationY(STEP_OFFSET_DP * density);
        page.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(STEP_PAGE)
                .setInterpolator(springInterpolator())
                .start();
    }

    /** 分步引导屏内元素错峰入场：淡入 + 10dp 上移；系统关闭动画时直接落位。 */
    public static void elementEnter(View view, long delayMs) {
        if (view == null) return;
        if (!animationsEnabled(view.getContext())) {
            view.setAlpha(1f);
            view.setTranslationY(0f);
            return;
        }
        float density = view.getResources().getDisplayMetrics().density;
        view.animate().cancel();
        view.setAlpha(0f);
        view.setTranslationY(STEP_OFFSET_DP / 2f * density);
        view.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(STEP_ELEMENT)
                .setStartDelay(Math.max(0L, delayMs))
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    /** 进度点切换：当前点放大到 1，其余缩到 0.68；系统关闭动画时直接落位。 */
    public static void dotState(View dot, boolean active) {
        if (dot == null) return;
        float target = active ? 1f : 0.68f;
        if (!animationsEnabled(dot.getContext())) {
            dot.setScaleX(target);
            dot.setScaleY(target);
            return;
        }
        dot.animate().cancel();
        dot.animate()
                .scaleX(target)
                .scaleY(target)
                .setDuration(STEP_DOT)
                .setInterpolator(springInterpolator())
                .start();
    }

    /** 分步引导：把页面及其子元素的动画状态归位（系统关闭动画、或切屏前复位时用）。 */
    public static void resetStepTransform(View view) {
        if (view == null) return;
        view.setAlpha(1f);
        view.setTranslationY(0f);
    }

    /**
     * 示例按钮的「呼吸高光」：每隔 periodMs 在目标上扫过一次玻璃高光，循环直到 sheenLoopStop。
     * 复用既有 sheen 实现（ViewOverlay 叠加，不改视图层级）；系统关闭动画时不启动。
     */
    public static void sheenLoop(final View target, final float radiusDp, final long periodMs) {
        if (target == null) return;
        sheenLoopStop(target);
        if (!animationsEnabled(target.getContext())) return;
        final long period = Math.max(600L, periodMs);
        final Runnable[] holder = new Runnable[1];
        holder[0] = new Runnable() {
            @Override
            public void run() {
                if (!target.isAttachedToWindow()) return;
                sheen(target, radiusDp);
                target.postDelayed(holder[0], period);
            }
        };
        target.setTag(R.id.tag_sheen_loop, holder[0]);
        target.postDelayed(holder[0], 200L);
    }

    /** 停掉示例按钮的呼吸高光（离开该屏时调用）。 */
    public static void sheenLoopStop(View target) {
        if (target == null) return;
        Object task = target.getTag(R.id.tag_sheen_loop);
        if (task instanceof Runnable) {
            target.removeCallbacks((Runnable) task);
            target.setTag(R.id.tag_sheen_loop, null);
        }
    }

    private static void resetEnterTransform(View view) {
        view.setAlpha(1f);
        view.setTranslationY(0f);
        view.setScaleX(1f);
        view.setScaleY(1f);
        view.setRotationX(0f);
    }

    /**
     * 按压缩放反馈（PLAN-8 §20.2）：按下缩到 0.96（PRESS 时长），松开 / 取消回弹 1.0（弹性插值）。
     * 不拦截点击（onTouch 返回 false）；用 tag 防止重复绑定；尊重系统动画开关。
     */
    public static void pressScale(final View view) {
        if (view == null) return;
        if (Boolean.TRUE.equals(view.getTag(R.id.tag_press_scale))) return;
        view.setTag(R.id.tag_press_scale, Boolean.TRUE);
        view.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (!v.isEnabled()) return false;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        if (animationsEnabled(v.getContext())) {
                            v.animate().cancel();
                            v.animate().scaleX(PRESS_SCALE).scaleY(PRESS_SCALE)
                                    .setDuration(PRESS)
                                    .setInterpolator(new DecelerateInterpolator())
                                    .start();
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (animationsEnabled(v.getContext())) {
                            v.animate().cancel();
                            v.animate().scaleX(1f).scaleY(1f)
                                    .setDuration(PRESS + 100L)
                                    .setInterpolator(springInterpolator())
                                    .start();
                        } else {
                            v.setScaleX(1f);
                            v.setScaleY(1f);
                        }
                        break;
                    default:
                        break;
                }
                return false;
            }
        });
    }

    /**
     * 按下 squash（lucian #001 Liquid glass button）：按下 120ms Decelerate 缩放到 scale(1.03, 0.92)，
     * 松开 / 取消 550ms 弹性回弹到 1, 1。onTouch 返回 false 不拦截点击；tag 防重复绑定；尊重系统动画开关。
     */
    public static void pressSquash(final View view) {
        if (view == null) return;
        if (Boolean.TRUE.equals(view.getTag(R.id.tag_press_squash))) return;
        view.setTag(R.id.tag_press_squash, Boolean.TRUE);
        view.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (!v.isEnabled()) return false;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        if (animationsEnabled(v.getContext())) {
                            v.animate().cancel();
                            v.animate().scaleX(1.03f).scaleY(0.92f)
                                    .setDuration(SQUASH_PRESS)
                                    .setInterpolator(new DecelerateInterpolator())
                                    .start();
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (animationsEnabled(v.getContext())) {
                            v.animate().cancel();
                            v.animate().scaleX(1f).scaleY(1f)
                                    .setDuration(SQUASH_RELEASE)
                                    .setInterpolator(springInterpolator())
                                    .start();
                        } else {
                            v.setScaleX(1f);
                            v.setScaleY(1f);
                        }
                        break;
                    default:
                        break;
                }
                return false;
            }
        });
    }

    // ---------------- 玻璃高光扫过（sheen） ----------------

    /** 玻璃高光单向扫过：默认 24dp 圆角裁切（卡片圆角）。系统关闭动画时不播。 */
    public static void sheen(View target) {
        sheen(target, 24f);
    }

    /**
     * 玻璃高光单向扫过：在目标视图上叠加一条低透明高光带，600ms 从左上斜向扫到右下，只播一次、不循环。
     * 通过 ViewOverlay 叠加（不改视图层级）；结束自动移除；尊重系统动画开关。
     *
     * @param radiusDp 裁切圆角（卡片 24 / 胶囊 28 / 面板 28）
     */
    public static void sheen(final View target, final float radiusDp) {
        sheen(target, radiusDp, 255, 0f, 0f, 0f, 0f);
    }

    /** 低 α 高光扫过（PLAN-14 §1.3）：maxAlpha 0~255 控制高光带最大不透明度，不循环。 */
    public static void sheen(final View target, final float radiusDp, final int maxAlpha) {
        sheen(target, radiusDp, maxAlpha, 0f, 0f, 0f, 0f);
    }

    /**
     * 可指定裁切内边距的玻璃高光单向扫过（PLAN-14 §1.3）：高光带限制在 (insetLeft, insetTop) -
     * (宽 - insetRight, 高 - insetBottom) 的圆角矩形内（票根卡纸面内边距），只播一次、不循环。
     */
    public static void sheen(final View target, final float radiusDp, final int maxAlpha,
                             final float insetLeftDp, final float insetTopDp,
                             final float insetRightDp, final float insetBottomDp) {
        if (target == null) return;
        if (target.getWidth() <= 0 || target.getHeight() <= 0) {
            target.post(new Runnable() {
                @Override
                public void run() {
                    sheen(target, radiusDp, maxAlpha, insetLeftDp, insetTopDp, insetRightDp, insetBottomDp);
                }
            });
            return;
        }
        if (!animationsEnabled(target.getContext())) return;
        final SheenDrawable drawable = new SheenDrawable(target, radiusDp, maxAlpha,
                insetLeftDp, insetTopDp, insetRightDp, insetBottomDp);
        drawable.setBounds(drawable.insetLeft, drawable.insetTop,
                target.getWidth() - drawable.insetRight, target.getHeight() - drawable.insetBottom);
        if (drawable.getBounds().isEmpty()) return;
        try {
            target.getOverlay().add(drawable);
        } catch (Exception e) {
            return;
        }
        drawable.start();
    }

    /** 高光带 Drawable：斜向 18°、宽度 = 视图宽 38%、从左侧外扫到右侧外。 */
    private static final class SheenDrawable extends Drawable {
        private final View target;
        private final float radiusPx;
        private final float density;
        private final int highlight;
        private final int maxAlpha;
        final int insetLeft;
        final int insetTop;
        final int insetRight;
        final int insetBottom;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();
        private final RectF rect = new RectF();
        private float progress;
        private ValueAnimator animator;

        SheenDrawable(View target, float radiusDp, int maxAlpha,
                      float insetLeftDp, float insetTopDp, float insetRightDp, float insetBottomDp) {
            this.target = target;
            this.density = target.getResources().getDisplayMetrics().density;
            this.radiusPx = Math.max(0f, radiusDp) * density;
            this.highlight = ContextCompat.getColor(target.getContext(), R.color.glass_hi);
            this.maxAlpha = Math.max(0, Math.min(255, maxAlpha));
            this.insetLeft = Math.round(Math.max(0f, insetLeftDp) * density);
            this.insetTop = Math.round(Math.max(0f, insetTopDp) * density);
            this.insetRight = Math.round(Math.max(0f, insetRightDp) * density);
            this.insetBottom = Math.round(Math.max(0f, insetBottomDp) * density);
            paint.setStyle(Paint.Style.FILL);
        }

        void start() {
            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(SHEEN);
            animator.setInterpolator(new DecelerateInterpolator(1.4f));
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    progress = (Float) animation.getAnimatedValue();
                    invalidateSelf();
                }
            });
            animator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    try {
                        target.getOverlay().remove(SheenDrawable.this);
                    } catch (Exception ignored) {
                    }
                }
            });
            animator.start();
        }

        @Override
        public void draw(Canvas canvas) {
            int w = getBounds().width();
            int h = getBounds().height();
            if (w <= 0 || h <= 0) return;
            rect.set(getBounds());
            clip.reset();
            clip.addRoundRect(rect, radiusPx, radiusPx, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);
            final float bandW = w * 0.38f;
            final float travel = w + bandW * 2f;
            final float left = -bandW + travel * progress;
            canvas.rotate(-18f, w / 2f, h / 2f);
            paint.setShader(new LinearGradient(left, 0f, left + bandW, 0f,
                    new int[]{ Color.TRANSPARENT, highlight, Color.TRANSPARENT },
                    new float[]{ 0f, 0.5f, 1f }, Shader.TileMode.CLAMP));
            paint.setAlpha(maxAlpha);
            canvas.drawRect(left, -h, left + bandW, h * 2f, paint);
            canvas.restore();
            paint.setShader(null);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
