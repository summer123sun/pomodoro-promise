package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

import java.util.ArrayList;

/**
 * 卡片微动装饰层（本轮 §A）：在卡片内容之下画一小组植物 / 动物 / 光点装饰。
 *
 * 依据 SPEC §20.8（回顾页与清单页卡片需要「有生命感」）与本轮 §A 需求：
 *  - 单卡只放 1~2 个装饰，落位在卡片角落 / 边缘；位置由确定性种子算出并固定，
 *    每帧只做画布变换，不出现位置跳动；
 *  - 挂载方式：作为卡片容器（FrameLayout）的**首个子视图**加入，绘制层级在卡片内容之下，
 *    因此装饰始终压不住文字与数字；
 *  - 装饰种类：叶片轻摆 / 幼苗生长 / 蝴蝶飞过 / 小鸟跳跃 / 气泡上浮 / 星星闪烁 / 浆果微摆；
 *  - 素材复用既有矢量（deco_float_leaf / deco_sprout / deco_float_butterfly / deco_cream_bird /
 *    deco_float_bubble / deco_float_sparkle / deco_tomato_garden），不新增素材文件；
 *  - 颜色全部来自素材内部已绑定的 @color token，无硬编码色值；
 *  - 尊重 Motion.animationsEnabled()：系统关闭动画时静态落位，不启动 ticker；
 *  - onDraw 不分配对象：位置 / 尺寸 / 相位在尺寸变化时一次算好；
 *  - 页面不可见（onDetachedFromWindow / 窗口不可见）或滚动中（setAnimationsPaused）停止 ticker；
 *  - 装饰层不参与无障碍（importantForAccessibility=no），也不接管触摸事件。
 */
public class GardenDecorView extends View {

    /** 叶片轻摆 */
    public static final int KIND_LEAF = 0;
    /** 幼苗生长 */
    public static final int KIND_SPROUT = 1;
    /** 蝴蝶飞过 */
    public static final int KIND_BUTTERFLY = 2;
    /** 小鸟跳跃 / 停顿 */
    public static final int KIND_BIRD = 3;
    /** 气泡上浮 */
    public static final int KIND_BUBBLE = 4;
    /** 星星闪烁 */
    public static final int KIND_SPARKLE = 5;
    /** 浆果微摆 */
    public static final int KIND_BERRY = 6;
    /** 装饰种类总数 */
    public static final int KIND_COUNT = 7;

    /**
     * 装饰种类位掩码：把若干 KIND_* 组合成一个掩码（setKinds 收的是掩码，不是单个 kind）。
     * 例：mask(KIND_LEAF, KIND_SPARKLE) = 叶片 + 光点。
     */
    public static int mask(int... kinds) {
        int m = 0;
        for (int k : kinds) m |= (1 << k);
        return m;
    }

    /** 落位区域：左上 */
    public static final int ANCHOR_TOP_LEFT = 0;
    /** 落位区域：右上 */
    public static final int ANCHOR_TOP_RIGHT = 1;
    /** 落位区域：左下 */
    public static final int ANCHOR_BOTTOM_LEFT = 2;
    /** 落位区域：右下 */
    public static final int ANCHOR_BOTTOM_RIGHT = 3;

    /** 单卡装饰数量上限（需求：每卡 1~2 个，点缀而非铺满） */
    private static final int MAX_ITEMS = 2;

    /** 同屏同时运动的装饰层上限：超出者静态落位，控制同屏动效数量与耗电 */
    private static final int MAX_ACTIVE_DECOR = 12;
    /** 当前正在跑 ticker 的装饰层 */
    private static final ArrayList<GardenDecorView> sActive = new ArrayList<>();
    /** 当前挂载在窗口上的装饰层（用于上限释放后重新接管 ticker） */
    private static final ArrayList<GardenDecorView> sLive = new ArrayList<>();

    /** 各装饰类型的矢量素材 */
    private static final int[] KIND_RES = {
            R.drawable.deco_float_leaf,
            R.drawable.deco_sprout,
            R.drawable.deco_float_butterfly,
            R.drawable.deco_cream_bird,
            R.drawable.deco_float_bubble,
            R.drawable.deco_float_sparkle,
            R.drawable.deco_tomato_garden
    };

    /** 各装饰类型矢量自身的视口尺寸（用于把取材框映射到目标方框） */
    private static final int[][] KIND_VP = {
            { 24, 24 },      // 叶片
            { 108, 72 },     // 幼苗
            { 24, 24 },      // 蝴蝶
            { 108, 72 },     // 小鸟
            { 24, 24 },      // 气泡
            { 24, 24 },      // 星星
            { 108, 72 }      // 浆果
    };

    /** 各装饰类型在矢量内的取材框（剪出主体，去掉多余笔画） */
    private static final int[][] KIND_SRC = {
            { 0, 0, 24, 24 },      // 叶片
            { 26, 18, 94, 68 },    // 幼苗
            { 0, 0, 24, 24 },      // 蝴蝶
            { 24, 22, 64, 66 },    // 小鸟（含栖枝）
            { 0, 0, 24, 24 },      // 气泡
            { 0, 0, 24, 24 },      // 星星
            { 56, 22, 92, 66 }     // 浆果（番茄果实）
    };

    /** 各装饰类型的基准边长（dp） */
    private static final float[] KIND_SIZE_DP = { 13f, 20f, 13f, 18f, 10f, 11f, 13f };

    /** 装饰层刷新间隔（ms）：约 24fps，肉眼柔和且省电 */
    private static final long FRAME_MS = 42L;

    private final float density;
    private final Drawable[] itemDrawable = new Drawable[MAX_ITEMS];

    private int kinds = KIND_LEAF;
    private int anchor = ANCHOR_TOP_RIGHT;
    private int seed = 1;
    private int count = 1;
    private float intensity = 1f;

    private final int[] itemKind = new int[MAX_ITEMS];
    private final float[] itemX = new float[MAX_ITEMS];
    private final float[] itemY = new float[MAX_ITEMS];
    private final float[] itemSize = new float[MAX_ITEMS];
    private final float[] itemPhase = new float[MAX_ITEMS];
    private final float[] itemSpeed = new float[MAX_ITEMS];

    private ValueAnimator ticker;
    private long startMs;
    private long lastFrameMs;
    private boolean paused;
    private boolean itemsReady;

    public GardenDecorView(Context context) {
        this(context, null);
    }

    public GardenDecorView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setClickable(false);
        setFocusable(false);
        setWillNotDraw(false);
    }

    /**
     * 把装饰层挂到卡片容器上：作为**首个子视图**加入，绘制层级落在卡片内容之下，
     * 装饰压不住卡片文字与数字。
     * 容器需要是 FrameLayout 一类的可叠放容器：叠放容器才能让装饰层铺满卡片且不占布局流。
     */
    public static GardenDecorView attach(View host, int kinds, int anchor, int seed, int count,
                                          float intensity) {
        if (!(host instanceof FrameLayout)) return null;
        GardenDecorView decor = new GardenDecorView(host.getContext());
        decor.setKinds(kinds);
        decor.setAnchor(anchor);
        decor.setSeed(seed);
        decor.setCount(count);
        decor.setIntensity(intensity);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        ((FrameLayout) host).addView(decor, 0, lp);
        return decor;
    }

    /** 装饰种类（位掩码，按 KIND_* 组合） */
    public void setKinds(int kindMask) {
        kinds = kindMask;
        rebuildItems();
    }

    /** 落位区域（卡片角落） */
    public void setAnchor(int anchorZone) {
        anchor = anchorZone;
        rebuildItems();
    }

    /** 确定性种子：同一张卡片每次进入的装饰落位一致 */
    public void setSeed(int value) {
        seed = value;
        rebuildItems();
    }

    /** 装饰数量（1~2） */
    public void setCount(int value) {
        count = Math.max(1, Math.min(MAX_ITEMS, value));
        rebuildItems();
    }

    /** 强度：缩放装饰尺寸与不透明度（默认 1f） */
    public void setIntensity(float value) {
        intensity = Math.max(0.2f, Math.min(1.6f, value));
        rebuildItems();
    }

    /** 滚动 / 页面不可见时暂停 ticker */
    public void setAnimationsPaused(boolean value) {
        if (paused == value) return;
        paused = value;
        updateTicker();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!sLive.contains(this)) sLive.add(this);
        updateTicker();
    }

    @Override
    protected void onDetachedFromWindow() {
        sLive.remove(this);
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

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        rebuildItems();
    }

    /** 装饰不接管触摸事件 */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return false;
    }

    // ---------------- 布局与素材 ----------------

    /**
     * 重建装饰清单：按种子做确定性伪随机（线性同余），把种类 / 位置 / 尺寸 / 相位一次算好。
     * 位置落在指定角落的区域内，避免压到卡片正文。
     */
    private void rebuildItems() {
        if (getWidth() <= 0 || getHeight() <= 0) return;
        int w = getWidth();
        int h = getHeight();
        long state = seed * 6364136223846793005L + 1442695040888963407L;
        for (int i = 0; i < MAX_ITEMS; i++) {
            itemKind[i] = -1;
            itemDrawable[i] = null;
        }
        float margin = dp(10f);
        float x0;
        float y0;
        float x1;
        float y1;
        switch (anchor) {
            case ANCHOR_TOP_LEFT:
                x0 = margin;
                y0 = margin;
                x1 = w * 0.34f;
                y1 = h * 0.34f;
                break;
            case ANCHOR_BOTTOM_LEFT:
                x0 = margin;
                y0 = h * 0.66f;
                x1 = w * 0.34f;
                y1 = h - margin;
                break;
            case ANCHOR_BOTTOM_RIGHT:
                x0 = w * 0.66f;
                y0 = h * 0.66f;
                x1 = w - margin;
                y1 = h - margin;
                break;
            case ANCHOR_TOP_RIGHT:
            default:
                x0 = w * 0.66f;
                y0 = margin;
                x1 = w - margin;
                y1 = h * 0.34f;
                break;
        }
        int n = Math.min(count, MAX_ITEMS);
        for (int i = 0; i < n; i++) {
            state = state * 6364136223846793005L + 1442695040888963407L;
            float r1 = ((state >>> 33) & 0xFFFF) / 65535f;
            state = state * 6364136223846793005L + 1442695040888963407L;
            float r2 = ((state >>> 33) & 0xFFFF) / 65535f;
            state = state * 6364136223846793005L + 1442695040888963407L;
            float r3 = ((state >>> 33) & 0xFFFF) / 65535f;
            state = state * 6364136223846793005L + 1442695040888963407L;
            float r4 = ((state >>> 33) & 0xFFFF) / 65535f;
            int kind = pickKind(r1);
            itemKind[i] = kind;
            float size = dp(KIND_SIZE_DP[kind]) * intensity * (0.82f + 0.34f * r2);
            itemSize[i] = size;
            itemX[i] = x0 + (x1 - x0) * r3 - size * 0.5f;
            itemY[i] = y0 + (y1 - y0) * r4 - size * 0.5f;
            itemPhase[i] = r1;
            itemSpeed[i] = 0.82f + 0.4f * r2;
            Drawable d = ContextCompat.getDrawable(getContext(), KIND_RES[kind]);
            if (d == null) continue;
            int[] vp = KIND_VP[kind];
            d.setBounds(0, 0, vp[0], vp[1]);
            itemDrawable[i] = d;
        }
        itemsReady = true;
        invalidate();
    }

    /** 按种子从装饰种类里挑一个（种类位掩码全开时才有多种可选） */
    private int pickKind(float r) {
        int mask = kinds;
        int total = 0;
        for (int i = 0; i < KIND_COUNT; i++) {
            if ((mask & (1 << i)) != 0) total++;
        }
        if (total <= 0) return KIND_LEAF;
        int pick = (int) (r * total);
        if (pick >= total) pick = total - 1;
        int seen = 0;
        for (int i = 0; i < KIND_COUNT; i++) {
            if ((mask & (1 << i)) == 0) continue;
            if (seen == pick) return i;
            seen++;
        }
        return KIND_LEAF;
    }

    private float dp(float value) {
        return value * density;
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
        // 同屏动效数量上限：超限时本层静态落位，不启动 ticker
        if (sActive.size() >= MAX_ACTIVE_DECOR && !sActive.contains(this)) return;
        if (!sActive.contains(this)) sActive.add(this);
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
        sActive.remove(this);
        reevaluateActive();
    }

    /** 上限释放后，让此前因超上限而静态落位的装饰层重新接管 ticker。 */
    private static void reevaluateActive() {
        for (int i = 0; i < sLive.size(); i++) {
            GardenDecorView other = sLive.get(i);
            if (other != null && other.ticker == null) other.updateTicker();
        }
    }

    // ---------------- 绘制 ----------------

    @Override
    protected void onDraw(Canvas canvas) {
        if (!itemsReady) return;
        float t = (SystemClock.uptimeMillis() - startMs) / 1000f;
        for (int i = 0; i < MAX_ITEMS; i++) {
            Drawable d = itemDrawable[i];
            if (d == null || itemKind[i] < 0) continue;
            float size = itemSize[i];
            float phase = itemPhase[i];
            float speed = itemSpeed[i];
            int alpha = 235;
            float dx = 0f;
            float dy = 0f;
            float scale = 1f;
            float rotate = 0f;
            switch (itemKind[i]) {
                case KIND_LEAF: {
                    // 叶片轻摆：绕柄部左右摆动
                    rotate = (float) Math.sin((t * 1.5f + phase) * 6.2832f) * 7f;
                    break;
                }
                case KIND_SPROUT: {
                    // 幼苗生长：先长高再轻摆
                    float grow = (t - phase * 2.4f) / 1.2f;
                    if (grow < 0f) grow = 0f;
                    if (grow > 1f) grow = 1f;
                    grow = 1f - (1f - grow) * (1f - grow);
                    scale = 0.35f + 0.65f * grow;
                    rotate = (float) Math.sin((t * 1.8f + phase) * 6.2832f) * 4f;
                    break;
                }
                case KIND_BUTTERFLY: {
                    // 蝴蝶飞过：小幅弧线飞行 + 振翅
                    dx = (float) Math.sin((t * 0.8f + phase) * 6.2832f) * dp(9f);
                    dy = (float) Math.sin((t * 1.9f + phase) * 6.2832f) * dp(4.5f);
                    scale = 0.72f + 0.28f * Math.abs((float) Math.sin((t * 6.5f + phase) * 6.2832f));
                    break;
                }
                case KIND_BIRD: {
                    // 小鸟跳跃：短促一跳后停顿
                    float c = (t * 0.42f + phase) % 1f;
                    float hop = c < 0.26f ? (float) Math.sin(c / 0.26f * 3.1416f) : 0f;
                    dy = -hop * dp(6f);
                    rotate = hop * 5f;
                    break;
                }
                case KIND_BUBBLE: {
                    // 气泡上浮：缓慢升起并淡出
                    float prog = (t * 0.24f + phase) % 1f;
                    dy = -prog * dp(24f);
                    scale = 0.78f + 0.3f * prog;
                    alpha = (int) (205f * (1f - prog * 0.85f));
                    break;
                }
                case KIND_SPARKLE: {
                    // 星星闪烁：明暗呼吸
                    float tw = Math.abs((float) Math.sin((t * 1.5f + phase) * 6.2832f));
                    alpha = (int) (70f + 165f * tw);
                    scale = 0.84f + 0.22f * tw;
                    break;
                }
                case KIND_BERRY:
                default: {
                    // 浆果微摆：轻微摆动 + 呼吸
                    rotate = (float) Math.sin((t * 1.05f + phase) * 6.2832f) * 6f;
                    scale = 0.95f + 0.07f * (float) Math.sin((t * 1.7f + phase) * 6.2832f);
                    break;
                }
            }
            int[] src = KIND_SRC[itemKind[i]];
            float cropW = src[2] - src[0];
            float cropH = src[3] - src[1];
            if (cropW <= 0f || cropH <= 0f) continue;
            canvas.save();
            canvas.translate(itemX[i] + dx, itemY[i] + dy);
            canvas.rotate(rotate, size * 0.5f, size * 0.5f);
            canvas.scale(scale, scale);
            // 把取材框铺满目标方框：先按方框尺寸缩放，再把取材框左上角移到原点
            canvas.scale(size / cropW, size / cropH);
            canvas.translate(-src[0], -src[1]);
            canvas.clipRect(0f, 0f, size, size);
            d.setAlpha(Math.max(0, Math.min(255, alpha)));
            d.draw(canvas);
            canvas.restore();
        }
    }
}
