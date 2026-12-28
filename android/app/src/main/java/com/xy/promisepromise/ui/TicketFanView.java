package com.xy.promisepromise.ui;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Outline;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

import java.util.ArrayList;
import java.util.List;

/**
 * 票根扇形叠卡容器（PLAN-11 §1 / §3 / §4.1 / E1）。
 *
 * 选中卡居中（rotation 0 / scale 1 / translationY 0 / elevation 15dp / 子 View 最上层），常驻轻漂浮
 * （translationY 0 ↔ -3.5dp，半程 2.5s 往返约 5s）与周期低 α 斜向光泽（每 8.2s 扫过一次，不常驻扫光）；
 * 相邻卡左右 ±offset（按 190dp 票宽自适应约 101dp，按屏宽封顶）、rotation ∓7°、scale 0.86、translationY 14dp、alpha 0.88；
 * 更远卡隐藏；卡组按普通扇形顺序排列（左上一张 + 右下一张任务卡，右侧点按 = 下一张、左侧点按 = 上一张）。
 * 切换用 Motion.springStrongInterpolator() 并带轻微 rotationX 3D 回稳（结束强制归 0）；
 * 卡片 outline 用暖灰 line_strong 着色使投影更立体；尊重 Motion.animationsEnabled()。
 * 侧卡保留自身 OnClickListener；容器只处理横向滑动（超过 24dp 或 fling）并通过 OnFanSelectListener 通知调用方，
 * 不改变原有 pick 逻辑。clipChildren / clipToPadding 关闭，允许票根旋转与投影溢出。
 */
public class TicketFanView extends FrameLayout {

    public interface OnFanSelectListener {
        void onFanSelect(int index);
    }

    private static final long FAN_DURATION = 420L;
    private static final long SELECT_DURATION = 420L;
    private static final float SWIPE_DP = 24f;
    private static final float MAX_OFFSET_DP = 104f;
    private static final float MIN_OFFSET_DP = 60f;
    private static final float SIDE_SCALE = 0.86f;
    private static final float SIDE_ALPHA = 0.88f;
    private static final float SIDE_ROTATION = 7f;
    private static final float SIDE_LIFT_DP = 14f;
    private static final float SELECTED_ELEVATION_DP = 15f;
    private static final float SIDE_ELEVATION_DP = 4f;
    private static final float HIDDEN_ELEVATION_DP = 2f;
    private static final float SELECT_TILT_SELECTED_DEG = 5.5f;
    private static final float SELECT_TILT_SIDE_DEG = 2.2f;
    private static final float FLOAT_AMPLITUDE_DP = 3.5f;
    private static final long FLOAT_HALF_PERIOD_MS = 2500L;
    private static final long SHEEN_PERIOD_MS = 8200L;
    private static final long SHEEN_INITIAL_DELAY_MS = 1600L;
    private static final int SHEEN_MAX_ALPHA = 64;
    private static final float SHEEN_RADIUS_DP = 22f;
    private static final float SHEEN_INSET_SIDE_DP = 3f;
    private static final float SHEEN_INSET_BOTTOM_DP = 8f;
    private static final float OUTLINE_RADIUS_DP = 22f;

    private final List<View> cards = new ArrayList<View>();
    private final float density;
    private final int swipeSlopPx;
    private final int flingVelocityPx;
    private final int warmOutlineColor;
    private final float outlineRadiusPx;
    private long motionGeneration;
    private ObjectAnimator selectedFloatAnimator;
    private final Runnable sheenTask = new Runnable() {
        @Override
        public void run() {
            if (!isAttachedToWindow() || getWindowVisibility() != View.VISIBLE) return;
            if (!Motion.animationsEnabled(getContext())) return;
            if (!cards.isEmpty()) {
                View selected = cards.get(selectedIndex);
                if (selected.getVisibility() == View.VISIBLE) {
                    boolean ticket = selected.findViewById(R.id.task_card_body) != null;
                    float insetBottom = ticket ? SHEEN_INSET_BOTTOM_DP : SHEEN_INSET_SIDE_DP;
                    Motion.sheen(selected, SHEEN_RADIUS_DP, SHEEN_MAX_ALPHA,
                            SHEEN_INSET_SIDE_DP, SHEEN_INSET_SIDE_DP, SHEEN_INSET_SIDE_DP, insetBottom);
                }
            }
            postDelayed(this, SHEEN_PERIOD_MS);
        }
    };
    private OnFanSelectListener selectListener;
    private int selectedIndex = 0;
    private float downX;
    private float downY;
    private boolean dragging;
    private boolean pendingFanOut;
    private boolean transformsApplied;
    private VelocityTracker velocityTracker;

    public TicketFanView(Context context) {
        this(context, null);
    }

    public TicketFanView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public TicketFanView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;
        swipeSlopPx = Math.round(SWIPE_DP * density);
        flingVelocityPx = Math.round(450f * density);
        warmOutlineColor = ContextCompat.getColor(context, R.color.line_strong);
        outlineRadiusPx = OUTLINE_RADIUS_DP * density;
        setClipChildren(false);
        setClipToPadding(false);
    }

    public int getSelectedIndex() {
        return selectedIndex;
    }

    public int getCardCount() {
        return cards.size();
    }

    public void setOnFanSelectListener(OnFanSelectListener listener) {
        selectListener = listener;
    }

    /** 重建全部卡片；animate=true 时从中心向两侧弹簧展开。 */
    public void setCards(List<View> newCards, int selected, boolean animate) {
        cancelSelectedFloat();
        motionGeneration++;
        removeAllViews();
        cards.clear();
        if (newCards != null) {
            cards.addAll(newCards);
        }
        selectedIndex = clampIndex(selected);
        for (int i = 0; i < cards.size(); i++) {
            View card = cards.get(i);
            ViewGroup.LayoutParams lp = card.getLayoutParams();
            if (lp == null) {
                lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            configureCard(card);
            addView(card, lp);
        }
        if (!cards.isEmpty()) {
            bringChildToFront(cards.get(selectedIndex));
        }
        pendingFanOut = animate;
        transformsApplied = false;
        requestLayout();
    }

    /** 切换选中卡；animate=true 且选中变化时用弹簧动画过渡。 */
    public void setSelectedIndex(int index, boolean animate) {
        if (cards.isEmpty()) {
            selectedIndex = 0;
            return;
        }
        int next = clampIndex(index);
        boolean changed = next != selectedIndex;
        selectedIndex = next;
        if (changed) {
            bringChildToFront(cards.get(selectedIndex));
        }
        if (getWidth() == 0) {
            pendingFanOut = false;
            requestLayout();
            return;
        }
        applyTransforms(animate && changed, false);
        transformsApplied = true;
    }

    private int clampIndex(int index) {
        if (cards.isEmpty()) return 0;
        return Math.max(0, Math.min(cards.size() - 1, index));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int width = getWidth();
        int height = getHeight();
        int paddingLeft = getPaddingLeft();
        int paddingTop = getPaddingTop();
        int contentW = Math.max(0, width - paddingLeft - getPaddingRight());
        int contentH = Math.max(0, height - paddingTop - getPaddingBottom());
        for (int i = 0; i < cards.size(); i++) {
            View card = cards.get(i);
            int cw = card.getMeasuredWidth();
            int ch = card.getMeasuredHeight();
            int cl = paddingLeft + (contentW - cw) / 2;
            int ct = paddingTop + (contentH - ch) / 2;
            card.layout(cl, ct, cl + cw, ct + ch);
        }
        if (pendingFanOut) {
            pendingFanOut = false;
            applyTransforms(true, true);
            transformsApplied = true;
        } else if (!transformsApplied) {
            applyTransforms(false, false);
            transformsApplied = true;
        }
    }

    private float computeOffset() {
        int cardWidth = cards.isEmpty() ? 0 : cards.get(0).getMeasuredWidth();
        if (cardWidth <= 0) cardWidth = Math.round(190f * density);
        float byCard = cardWidth * 0.53f;
        float byWidth = getWidth() > 0 ? getWidth() * 0.29f : MAX_OFFSET_DP * density;
        return Math.max(MIN_OFFSET_DP * density,
                Math.min(MAX_OFFSET_DP * density, Math.min(byCard, byWidth)));
    }

    /** 卡片 outline 用暖灰 line_strong 着色 + 22dp 圆角纸面内缩，elevation 投影更立体且不超出纸面。 */
    private void configureCard(final View card) {
        card.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                boolean ticket = view.findViewById(R.id.task_card_body) != null;
                int insetSide = Math.round(SHEEN_INSET_SIDE_DP * density);
                int insetBottom = Math.round((ticket ? SHEEN_INSET_BOTTOM_DP : SHEEN_INSET_SIDE_DP) * density);
                int w = view.getWidth();
                int h = view.getHeight();
                if (w <= 0 || h <= 0) return;
                outline.setRoundRect(insetSide, insetSide, Math.max(insetSide, w - insetSide),
                        Math.max(insetSide, h - insetBottom), outlineRadiusPx);
            }
        });
        card.setOutlineAmbientShadowColor(warmOutlineColor);
        card.setOutlineSpotShadowColor(warmOutlineColor);
        card.setCameraDistance(8000f * density);
    }

    private void applyTransforms(boolean animate, boolean fanOut) {
        cancelSelectedFloat();
        motionGeneration++;
        final long generation = motionGeneration;
        boolean anim = animate && Motion.animationsEnabled(getContext());
        final boolean switchSelection = anim && !fanOut;
        float offset = computeOffset();
        for (int i = 0; i < cards.size(); i++) {
            final View card = cards.get(i);
            final int delta = i - selectedIndex;
            final float targetAlpha;
            final float tx;
            final float ty;
            final float rotation;
            final float scale;
            final float elevationDp;
            final boolean visible;
            if (delta == 0) {
                // 选中卡必须端正：rotation 0 / 居中 / 不缩放
                tx = 0f;
                ty = 0f;
                rotation = 0f;
                scale = 1f;
                targetAlpha = 1f;
                elevationDp = SELECTED_ELEVATION_DP;
                visible = true;
            } else if (Math.abs(delta) == 1) {
                float dir = delta > 0 ? 1f : -1f;
                tx = dir * offset;
                ty = SIDE_LIFT_DP * density;
                rotation = -dir * SIDE_ROTATION;
                scale = SIDE_SCALE;
                targetAlpha = SIDE_ALPHA;
                elevationDp = SIDE_ELEVATION_DP;
                visible = true;
            } else {
                float dir = delta > 0 ? 1f : -1f;
                tx = dir * offset * 1.55f;
                ty = 16f * density;
                rotation = -dir * 10f;
                scale = 0.82f;
                targetAlpha = 0f;
                elevationDp = HIDDEN_ELEVATION_DP;
                visible = false;
            }
            card.setElevation(elevationDp * density);
            if (anim) {
                card.animate().cancel();
                if (fanOut) {
                    card.setVisibility(View.VISIBLE);
                    card.setTranslationX(0f);
                    card.setTranslationY(14f * density);
                    card.setRotation(0f);
                    card.setRotationX(0f);
                    card.setScaleX(0.9f);
                    card.setScaleY(0.9f);
                    card.setAlpha(0f);
                } else {
                    if (visible) card.setVisibility(View.VISIBLE);
                    if (switchSelection) {
                        // 切换选中：新选中卡从轻微前倾回稳，旧选中卡略微回正（结束时统一归 0）
                        card.setRotationX(delta == 0 ? SELECT_TILT_SELECTED_DEG : SELECT_TILT_SIDE_DEG);
                    }
                }
                card.animate()
                        .translationX(tx)
                        .translationY(ty)
                        .rotation(rotation)
                        .rotationX(0f)
                        .scaleX(scale)
                        .scaleY(scale)
                        .alpha(targetAlpha)
                        .setStartDelay(fanOut ? Math.abs(delta) * 40L : 0L)
                        .setDuration(fanOut ? FAN_DURATION + Math.abs(delta) * 40L : SELECT_DURATION)
                        .setInterpolator(fanOut ? Motion.springInterpolator() : Motion.springStrongInterpolator())
                        .withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                card.setRotationX(0f);
                                if (targetAlpha <= 0.01f) {
                                    card.setVisibility(View.INVISIBLE);
                                    return;
                                }
                                if (delta == 0 && generation == motionGeneration
                                        && isAttachedToWindow()
                                        && Motion.animationsEnabled(getContext())) {
                                    startSelectedFloat(card);
                                }
                            }
                        })
                        .start();
            } else {
                card.animate().cancel();
                card.setTranslationX(tx);
                card.setTranslationY(ty);
                card.setRotation(rotation);
                card.setRotationX(0f);
                card.setScaleX(scale);
                card.setScaleY(scale);
                card.setAlpha(targetAlpha);
                card.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
            }
        }
    }

    /** 选中任务卡常驻轻漂浮：translationY 0 ↔ -3.5dp，往返约 5s；尊重动画开关。 */
    private void startSelectedFloat(final View card) {
        if (card == null || !Motion.animationsEnabled(getContext())) return;
        cancelSelectedFloat();
        if (card.getVisibility() != View.VISIBLE) return;
        selectedFloatAnimator = ObjectAnimator.ofFloat(card, View.TRANSLATION_Y, 0f,
                -FLOAT_AMPLITUDE_DP * density);
        selectedFloatAnimator.setDuration(FLOAT_HALF_PERIOD_MS);
        selectedFloatAnimator.setRepeatMode(ValueAnimator.REVERSE);
        selectedFloatAnimator.setRepeatCount(ValueAnimator.INFINITE);
        selectedFloatAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        selectedFloatAnimator.start();
    }

    private void cancelSelectedFloat() {
        if (selectedFloatAnimator != null) {
            selectedFloatAnimator.cancel();
            selectedFloatAnimator = null;
        }
    }

    private void startSheenLoop() {
        if (!Motion.animationsEnabled(getContext())) return;
        removeCallbacks(sheenTask);
        postDelayed(sheenTask, SHEEN_INITIAL_DELAY_MS);
    }

    private void stopSheenLoop() {
        removeCallbacks(sheenTask);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (cards.size() <= 1) return false;
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = ev.getX();
            downY = ev.getY();
            dragging = false;
            recycleVelocity();
            velocityTracker = VelocityTracker.obtain();
            velocityTracker.addMovement(ev);
            return false;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            if (velocityTracker != null) velocityTracker.addMovement(ev);
            float dx = ev.getX() - downX;
            float dy = ev.getY() - downY;
            if (!dragging && Math.abs(dx) > swipeSlopPx && Math.abs(dx) > Math.abs(dy)) {
                dragging = true;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
            return false;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            recycleVelocity();
            dragging = false;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = ev.getX();
            downY = ev.getY();
            recycleVelocity();
            velocityTracker = VelocityTracker.obtain();
            velocityTracker.addMovement(ev);
            return true;
        }
        if (velocityTracker != null) velocityTracker.addMovement(ev);
        switch (action) {
            case MotionEvent.ACTION_MOVE:
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                float dx = ev.getX() - downX;
                float vx = 0f;
                if (velocityTracker != null) {
                    velocityTracker.computeCurrentVelocity(1000);
                    vx = velocityTracker.getXVelocity();
                }
                if (action == MotionEvent.ACTION_UP
                        && (Math.abs(dx) > swipeSlopPx || Math.abs(vx) > flingVelocityPx)) {
                    float dir = Math.abs(dx) > swipeSlopPx ? dx : vx;
                    int target = selectedIndex + (dir < 0f ? 1 : -1);
                    if (target >= 0 && target < cards.size() && selectListener != null) {
                        selectListener.onFanSelect(target);
                    }
                }
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                recycleVelocity();
                dragging = false;
                return true;
            default:
                return super.onTouchEvent(ev);
        }
    }

    private void recycleVelocity() {
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startSheenLoop();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == View.VISIBLE && isAttachedToWindow()) {
            startSheenLoop();
        } else {
            stopSheenLoop();
            cancelSelectedFloat();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopSheenLoop();
        cancelSelectedFloat();
        recycleVelocity();
        super.onDetachedFromWindow();
    }
}
