package com.xy.promisepromise.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * 卡片真实背板模糊（§1.2「真实背板模糊」）。
 *
 * 做法与底栏真模糊（ui/NavBlurBackdropView）同一思路，但服务对象是卡片而不是底栏：
 *  1) 把卡片身后那一层背景（页面底色渐变 + 环境光 + 顶部插画带的植物与太阳）渲染进一张页面坐标位图；
 *  2) 对这张位图做一次降采样盒式模糊，得到整页唯一的一份磨砂背板；
 *  3) 每张卡片按自身圆角路径裁切采样自己位置的那一块，画在自己底色之下。
 *
 * 性能：整页只做一次背景渲染 + 一次模糊，卡片各自采样，不做每卡各抓一次；
 * 刷新按 ≥90ms 节流（与底栏模糊同一节奏），滚动时只在刷新点重抓一次位图。
 *
 * 降级：位图创建失败（内存不足）或背景层缺失时，模糊背板为空，
 * 卡片退化为「半透明填充 + 无模糊」，半透明效果仍然成立（背景照常透出），不会退回不透明白板。
 */
public class GlassBackdropProvider {

    /** 背板位图相对页面根的渲染比例（半分辨率渲染，绘制成本减半）。 */
    private static final float CAPTURE_SCALE = 0.5f;
    /** 背板位图相对页面根的采样比例（渲染后再降一半做模糊，采样时双线性放大回全尺寸）。 */
    private static final float BLUR_SCALE = 0.25f;
    /** 盒式模糊半径（背板位图像素）。 */
    private static final int BLUR_RADIUS = 5;
    /** 盒式模糊轮数（多轮逼近高斯）。 */
    private static final int BLUR_ITERATIONS = 2;
    /** 刷新节流（ms）：滚动时不逐帧重抓。 */
    private static final long MIN_INTERVAL_MS = 90L;

    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Rect srcRect = new Rect();
    private final Rect dstRect = new Rect();
    private final int[] rootLoc = new int[2];
    private final int[] cardLoc = new int[2];
    private final List<GlassCardView> cards = new ArrayList<GlassCardView>();
    /** 刷新投递（主线程）。 */
    private final Handler handler = new Handler(Looper.getMainLooper());

    /** 页面根视图：其背景即氛围背景层（页面底色渐变 + 环境光 + 颗粒）。 */
    private View ambientRoot;
    /** 顶部插画带（植物与太阳），与氛围背景一起进入模糊源。 */
    private View heroView;

    /** 整页合成位图（半分辨率，页面坐标）。 */
    private Bitmap composite;
    /** 整页磨砂背板（页面坐标，采样时按 BLUR_SCALE 取块）。 */
    private Bitmap blurred;

    private int[] lineBuffer = new int[0];
    private int[] colBuffer = new int[0];

    private boolean active = true;
    private boolean pending;
    private boolean capturing;
    private long lastCaptureMs;

    private final Runnable refreshTask = new Runnable() {
        @Override
        public void run() {
            long wait = lastCaptureMs + MIN_INTERVAL_MS - SystemClock.uptimeMillis();
            if (wait > 0) {
                handler.postDelayed(this, wait);
                return;
            }
            pending = false;
            capture();
        }
    };

    /** 设定模糊源：页面根（背景层）与顶部插画带。 */
    public void setSource(View ambientRoot, View heroView) {
        this.ambientRoot = ambientRoot;
        this.heroView = heroView;
        requestRefresh();
    }

    /** 页面可见性：不可见时停止抓取，可见时补一次刷新。 */
    public void setActive(boolean value) {
        if (active == value) return;
        active = value;
        if (!value) {
            handler.removeCallbacks(refreshTask);
            pending = false;
        } else {
            requestRefresh();
        }
    }

    /** 请求刷新（内部按 MIN_INTERVAL_MS 节流）。 */
    public void requestRefresh() {
        if (!active || pending) return;
        pending = true;
        handler.post(refreshTask);
    }

    /** 卡片登记：背板更新后统一重绘。 */
    public void register(GlassCardView card) {
        if (card == null || cards.contains(card)) return;
        cards.add(card);
    }

    /** 卡片注销。 */
    public void unregister(GlassCardView card) {
        cards.remove(card);
    }

    /** 释放位图（页面销毁时调用）。 */
    public void release() {
        handler.removeCallbacks(refreshTask);
        pending = false;
        recycle(composite);
        recycle(blurred);
        composite = null;
        blurred = null;
    }

    /**
     * 绘制卡片自己位置的那一块磨砂背板（调用方需已按卡片圆角裁切）。
     * faceLocal 为卡片本地坐标下的卡片可视矩形。
     */
    public void drawBackdrop(Canvas canvas, GlassCardView card, RectF faceLocal) {
        Bitmap src = blurred;
        View root = ambientRoot;
        if (src == null || root == null || card == null) return;
        root.getLocationInWindow(rootLoc);
        card.getLocationInWindow(cardLoc);
        float faceLeft = cardLoc[0] - rootLoc[0] + faceLocal.left;
        float faceTop = cardLoc[1] - rootLoc[1] + faceLocal.top;
        float faceRight = faceLeft + faceLocal.width();
        float faceBottom = faceTop + faceLocal.height();
        int sx0 = Math.round(faceLeft * BLUR_SCALE);
        int sy0 = Math.round(faceTop * BLUR_SCALE);
        int sx1 = Math.round(faceRight * BLUR_SCALE);
        int sy1 = Math.round(faceBottom * BLUR_SCALE);
        int bw = src.getWidth();
        int bh = src.getHeight();
        int cx0 = Math.max(0, sx0);
        int cy0 = Math.max(0, sy0);
        int cx1 = Math.min(bw, sx1);
        int cy1 = Math.min(bh, sy1);
        if (cx1 <= cx0 || cy1 <= cy0) return;
        srcRect.set(cx0, cy0, cx1, cy1);
        // 采样块被边界裁到时，按比例回贴到卡片上的对应位置
        float spanX = Math.max(1f, sx1 - sx0);
        float spanY = Math.max(1f, sy1 - sy0);
        float left = faceLocal.left + faceLocal.width() * ((cx0 - sx0) / spanX);
        float top = faceLocal.top + faceLocal.height() * ((cy0 - sy0) / spanY);
        float right = faceLocal.left + faceLocal.width() * ((cx1 - sx0) / spanX);
        float bottom = faceLocal.top + faceLocal.height() * ((cy1 - sy0) / spanY);
        dstRect.set(Math.round(left), Math.round(top), Math.round(right), Math.round(bottom));
        canvas.drawBitmap(src, srcRect, dstRect, bitmapPaint);
    }

    // ---------------- 抓取与模糊 ----------------

    /** 渲染整页背景层（氛围背景 + 顶部插画带）并做一次模糊。 */
    private void capture() {
        View root = ambientRoot;
        if (root == null || !active || capturing) return;
        Drawable bg = root.getBackground();
        if (bg == null) return;
        int w = root.getWidth();
        int h = root.getHeight();
        if (w <= 0 || h <= 0) return;
        capturing = true;
        try {
            int cw = Math.max(1, Math.round(w * CAPTURE_SCALE));
            int ch = Math.max(1, Math.round(h * CAPTURE_SCALE));
            if (composite == null || composite.getWidth() != cw || composite.getHeight() != ch) {
                recycle(composite);
                composite = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888);
            }
            Canvas canvas = new Canvas(composite);
            canvas.scale(CAPTURE_SCALE, CAPTURE_SCALE);
            bg.setBounds(0, 0, w, h);
            bg.draw(canvas);
            // 顶部插画带叠在氛围背景之上（页面坐标）
            View hero = heroView;
            if (hero != null && hero.getWidth() > 0 && hero.getHeight() > 0) {
                hero.getLocationInWindow(cardLoc);
                root.getLocationInWindow(rootLoc);
                int save = canvas.save();
                canvas.translate(cardLoc[0] - rootLoc[0], cardLoc[1] - rootLoc[1]);
                hero.draw(canvas);
                canvas.restoreToCount(save);
            }
            lastCaptureMs = SystemClock.uptimeMillis();
            applyBlur();
        } catch (OutOfMemoryError e) {
            // 降级：背板留空，卡片退化为「半透明填充 + 无模糊」
            recycle(blurred);
            blurred = null;
        } finally {
            capturing = false;
        }
        for (int i = 0; i < cards.size(); i++) {
            GlassCardView card = cards.get(i);
            if (card != null) card.invalidate();
        }
    }

    /** 把合成位图降采样后做盒式模糊，得到整页唯一的一份磨砂背板。 */
    private void applyBlur() {
        if (composite == null) return;
        int bw = Math.max(1, composite.getWidth() / 2);
        int bh = Math.max(1, composite.getHeight() / 2);
        Bitmap small = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(small);
        srcRect.set(0, 0, composite.getWidth(), composite.getHeight());
        dstRect.set(0, 0, bw, bh);
        canvas.drawBitmap(composite, srcRect, dstRect, bitmapPaint);
        Bitmap result = blur(small, BLUR_RADIUS, BLUR_ITERATIONS);
        small.recycle();
        recycle(blurred);
        blurred = result;
    }

    /**
     * 可分离盒式模糊（多轮逼近高斯）。
     * 合成位图整幅不透明（氛围背景铺满），因此按非预乘 ARGB 直接做通道和即可。
     */
    private Bitmap blur(Bitmap src, int radius, int iterations) {
        int w = src.getWidth();
        int h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        if (lineBuffer.length < w) lineBuffer = new int[w];
        if (colBuffer.length < h) colBuffer = new int[h];
        for (int i = 0; i < iterations; i++) {
            boxBlurH(px, w, h, radius);
            boxBlurV(px, w, h, radius);
        }
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, w, 0, 0, w, h);
        return out;
    }

    /** 横向盒式模糊：滑动窗口 + 四通道运行和。 */
    private void boxBlurH(int[] p, int w, int h, int radius) {
        int div = radius * 2 + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            System.arraycopy(p, row, lineBuffer, 0, w);
            int a = 0;
            int r = 0;
            int g = 0;
            int b = 0;
            for (int i = -radius; i <= radius; i++) {
                int c = lineBuffer[clampIndex(i, w)];
                a += (c >>> 24) & 0xFF;
                r += (c >> 16) & 0xFF;
                g += (c >> 8) & 0xFF;
                b += c & 0xFF;
            }
            for (int x = 0; x < w; x++) {
                p[row + x] = ((a / div) << 24) | ((r / div) << 16) | ((g / div) << 8) | (b / div);
                if (x + 1 >= w) break;
                int out = lineBuffer[clampIndex(x - radius, w)];
                int in = lineBuffer[clampIndex(x + radius + 1, w)];
                a += ((in >>> 24) & 0xFF) - ((out >>> 24) & 0xFF);
                r += ((in >> 16) & 0xFF) - ((out >> 16) & 0xFF);
                g += ((in >> 8) & 0xFF) - ((out >> 8) & 0xFF);
                b += (in & 0xFF) - (out & 0xFF);
            }
        }
    }

    /** 纵向盒式模糊：滑动窗口 + 四通道运行和。 */
    private void boxBlurV(int[] p, int w, int h, int radius) {
        int div = radius * 2 + 1;
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                colBuffer[y] = p[y * w + x];
            }
            int a = 0;
            int r = 0;
            int g = 0;
            int b = 0;
            for (int i = -radius; i <= radius; i++) {
                int c = colBuffer[clampIndex(i, h)];
                a += (c >>> 24) & 0xFF;
                r += (c >> 16) & 0xFF;
                g += (c >> 8) & 0xFF;
                b += c & 0xFF;
            }
            for (int y = 0; y < h; y++) {
                p[y * w + x] = ((a / div) << 24) | ((r / div) << 16) | ((g / div) << 8) | (b / div);
                if (y + 1 >= h) break;
                int out = colBuffer[clampIndex(y - radius, h)];
                int in = colBuffer[clampIndex(y + radius + 1, h)];
                a += ((in >>> 24) & 0xFF) - ((out >>> 24) & 0xFF);
                r += ((in >> 16) & 0xFF) - ((out >> 16) & 0xFF);
                g += ((in >> 8) & 0xFF) - ((out >> 8) & 0xFF);
                b += (in & 0xFF) - (out & 0xFF);
            }
        }
    }

    private static int clampIndex(int value, int length) {
        if (value < 0) return 0;
        if (value >= length) return length - 1;
        return value;
    }

    private static void recycle(Bitmap bitmap) {
        if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
    }
}