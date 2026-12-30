package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;

/**
 * 底栏真模糊背板（需求 B）：把底栏正后方的页面内容抓成一条位图并模糊，作为底栏毛玻璃的真实底图。
 *
 * 结构（自下而上）：
 *  模糊图层（BlurLayer，画条带位图）→ 毛玻璃 tint + 亮边 + 细颗粒 + 柔和落影（复用 ui/NavFrostDrawable）。
 *
 * 抓取范围：只有底栏玻璃层所占的那一条（与本 View 同尺寸，1080×300 量级），
 * 抓取源是页面内容容器（MainActivity 的 container），导航自身与底栏不在抓取源内，不会被画进自己的背景。
 *
 * 抓取方式：以半分辨率（CAPTURE_SCALE）把抓取源画进条带位图——
 * 抓取源的原点要落在「底栏条带原点」上，即位移量取「抓取源窗口坐标 − 本 View 窗口坐标」；
 * 位图最终要被模糊，半分辨率足够，抓取开销降为四分之一，滚动时不再明显掉帧。
 *
 * 模糊算法：
 *  API 31+ 用 RenderEffect.createBlurEffect（GPU 模糊，半径 56px）；
 *  低版本（minSdk 30）用降采样模糊兜底（全图 → 1/8 → 1/2 → 全尺寸，两级双线性放大得到柔和盒式模糊）；
 *  位图创建失败时保留毛玻璃 tint，退化为「半透明玻璃」表现。
 *
 * 刷新时机：滚动（ViewTreeObserver 的滚动回调，节流 ≥120ms）、切 Tab、页面数据刷新（全局布局回调）、
 * 窗口尺寸变化；页面不可见时停止抓取。
 *
 * 性能：抓取与模糊都不在每帧执行（节流 + 只抓一条），onDraw 不分配对象；
 * 尊重 Motion.animationsEnabled()：关闭动画时新模糊底图直接切换，不做交叉淡入。
 */
public class NavBlurBackdropView extends FrameLayout {

    /** 抓取与模糊的最小间隔（ms）：滚动时节流，避免每帧重绘整页。 */
    private static final long MIN_INTERVAL_MS = 120L;
    /** 交叉淡入时长（ms）：新旧模糊底图之间的过渡。 */
    private static final long FADE_MS = 140L;
    /** API 31+ 的 GPU 模糊半径（px）：1080 宽屏约 20dp，足以把文字虚化成柔和色块。 */
    private static final float RENDER_EFFECT_RADIUS = 56f;
    /** 抓取分辨率比例：条带位图按半分辨率抓取，抓取开销降为四分之一。 */
    private static final float CAPTURE_SCALE = 0.5f;
    /** 模糊带顶缘渐隐高度（dp）：底栏上沿的模糊由淡到浓过渡，不留硬切边。 */
    private static final float FADE_TOP_DP = 12f;
    /** 低版本降采样模糊的降采样比例（1/8）。 */
    private static final int DOWNSAMPLE_DIV = 8;

    private final NavFrostDrawable frost;
    private final BlurLayer blurLayer;
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Rect srcRect = new Rect();
    private final Rect dstRect = new Rect();
    private final boolean animationsOn;

    /** 抓取源：页面内容容器（导航在其外部，不会被画进自己的背景）。 */
    private View sourceView;
    /** 当前显示的模糊底图。 */
    private Bitmap displayBitmap;
    /** 交叉淡入中的新底图。 */
    private Bitmap incomingBitmap;
    private float fade = 1f;
    private ValueAnimator fadeAnim;

    private boolean active = true;
    private boolean pending;
    private boolean capturing;
    private long lastCaptureMs;

    private final Runnable refreshTask = new Runnable() {
        @Override
        public void run() {
            long now = SystemClock.uptimeMillis();
            long wait = lastCaptureMs + MIN_INTERVAL_MS - now;
            if (wait > 0) {
                postDelayed(this, wait);
                return;
            }
            pending = false;
            doRefresh();
        }
    };

    public NavBlurBackdropView(Context context) {
        super(context);
        animationsOn = Motion.animationsEnabled(context);
        frost = new NavFrostDrawable(context);
        blurLayer = new BlurLayer(context);
        addView(blurLayer, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            blurLayer.setRenderEffect(RenderEffect.createBlurEffect(
                    RENDER_EFFECT_RADIUS, RENDER_EFFECT_RADIUS, Shader.TileMode.CLAMP));
        }
    }

    /** 设定抓取源（页面内容容器）。 */
    public void setSourceView(@Nullable View source) {
        sourceView = source;
    }

    /** 页面可见性：不可见时停止抓取，可见时补一次刷新。 */
    public void setActive(boolean value) {
        if (active == value) return;
        active = value;
        if (!value) {
            removeCallbacks(refreshTask);
            pending = false;
        } else {
            requestRefresh();
        }
    }

    /** 请求刷新（内部按 MIN_INTERVAL_MS 节流）。 */
    public void requestRefresh() {
        if (!active || pending) return;
        pending = true;
        post(refreshTask);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        frost.setBounds(0, 0, w, h);
    }

    /**
     * 模糊底图裁剪在毛玻璃的圆角轮廓内，随后再叠毛玻璃 tint 与亮边。
     * 裁剪放在绘制子层之前，保证「先模糊、后裁形、最后压玻璃」。
     */
    @Override
    protected void dispatchDraw(Canvas canvas) {
        int save = canvas.save();
        Path panel = frost.panelPath();
        if (panel != null && !panel.isEmpty()) {
            canvas.clipPath(panel);
        }
        super.dispatchDraw(canvas);
        canvas.restoreToCount(save);
        frost.draw(canvas);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(refreshTask);
        pending = false;
        if (fadeAnim != null) {
            fadeAnim.cancel();
            fadeAnim = null;
        }
        recycle(displayBitmap);
        recycle(incomingBitmap);
        displayBitmap = null;
        incomingBitmap = null;
        super.onDetachedFromWindow();
    }

    // ---------------- 抓取与模糊 ----------------

    /** 抓取底栏正后方的一条内容并模糊，切换到底图。 */
    private void doRefresh() {
        View src = sourceView;
        if (src == null || !active || capturing) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        capturing = true;
        Bitmap prepared = null;
        try {
            int cw = Math.max(1, Math.round(w * CAPTURE_SCALE));
            int ch = Math.max(1, Math.round(h * CAPTURE_SCALE));
            Bitmap strip = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(strip);
            canvas.scale(CAPTURE_SCALE, CAPTURE_SCALE);
            // 把抓取源的原点对齐到本 View 的原点：条带内容即底栏正后方的那一条
            int[] srcLoc = new int[2];
            int[] selfLoc = new int[2];
            src.getLocationInWindow(srcLoc);
            getLocationInWindow(selfLoc);
            canvas.translate(srcLoc[0] - selfLoc[0], srcLoc[1] - selfLoc[1]);
            src.draw(canvas);
            lastCaptureMs = SystemClock.uptimeMillis();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // GPU 模糊：位图保持原样，由 BlurLayer 上的 RenderEffect 负责模糊
                prepared = strip;
            } else {
                prepared = downsampleBlur(strip, cw, ch);
                if (prepared != null) strip.recycle();
            }
        } catch (OutOfMemoryError e) {
            prepared = null;
        } finally {
            capturing = false;
        }
        if (prepared != null) {
            applyBitmap(prepared);
        }
    }

    /** 低版本兜底：全图 → 1/8 降采样 → 1/2 放大 → 全尺寸放大，得到柔和的盒式模糊。 */
    @Nullable
    private Bitmap downsampleBlur(Bitmap src, int w, int h) {
        try {
            int sw = Math.max(1, w / DOWNSAMPLE_DIV);
            int sh = Math.max(1, h / DOWNSAMPLE_DIV);
            Bitmap small = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
            srcRect.set(0, 0, w, h);
            dstRect.set(0, 0, sw, sh);
            new Canvas(small).drawBitmap(src, srcRect, dstRect, bitmapPaint);

            int mw = Math.max(1, w / 2);
            int mh = Math.max(1, h / 2);
            Bitmap mid = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888);
            srcRect.set(0, 0, sw, sh);
            dstRect.set(0, 0, mw, mh);
            new Canvas(mid).drawBitmap(small, srcRect, dstRect, bitmapPaint);

            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            srcRect.set(0, 0, mw, mh);
            dstRect.set(0, 0, w, h);
            new Canvas(out).drawBitmap(mid, srcRect, dstRect, bitmapPaint);

            small.recycle();
            mid.recycle();
            return out;
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    /** 切换到底图：开动画时交叉淡入，关闭动画时直接替换。 */
    private void applyBitmap(Bitmap prepared) {
        if (displayBitmap != null && animationsOn) {
            recycle(incomingBitmap);
            incomingBitmap = prepared;
            fade = 0f;
            if (fadeAnim != null) fadeAnim.cancel();
            fadeAnim = ValueAnimator.ofFloat(0f, 1f);
            fadeAnim.setDuration(FADE_MS);
            fadeAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    fade = (Float) animation.getAnimatedValue();
                    blurLayer.invalidate();
                }
            });
            fadeAnim.start();
        } else {
            recycle(incomingBitmap);
            incomingBitmap = null;
            recycle(displayBitmap);
            displayBitmap = prepared;
            fade = 1f;
            blurLayer.invalidate();
        }
    }

    private static void recycle(@Nullable Bitmap bitmap) {
        if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
    }

    /** 模糊图层：只负责把条带位图铺满本层，模糊由 RenderEffect 或预模糊位图承担。 */
    private final class BlurLayer extends View {

        private final Paint blurPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        private final Rect dst = new Rect();

        BlurLayer(Context context) {
            super(context);
            setWillNotDraw(false);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            dst.set(0, 0, w, h);
            float density = getResources().getDisplayMetrics().density;
            float fade = Math.min(1f, FADE_TOP_DP * density / Math.max(1f, h));
            blurPaint.setShader(new LinearGradient(0f, 0f, 0f, h,
                    new int[]{ 0x00FFFFFF, 0xFFFFFFFF },
                    new float[]{ 0f, fade }, Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            Bitmap base = displayBitmap;
            if (base != null && !base.isRecycled()) {
                blurPaint.setAlpha(255);
                canvas.drawBitmap(base, null, dst, blurPaint);
            }
            Bitmap next = incomingBitmap;
            if (next != null && !next.isRecycled() && fade > 0f) {
                blurPaint.setAlpha(Math.max(0, Math.min(255, Math.round(fade * 255f))));
                canvas.drawBitmap(next, null, dst, blurPaint);
                blurPaint.setAlpha(255);
            }
        }
    }
}
