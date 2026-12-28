// Lucian UX/UI Prompt #053 Swipeable card stack · MIT License · https://lucianlabs.dev/uxui-prompt/#053
package com.xy.promisepromise.ui;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

import java.util.ArrayList;
import java.util.List;

/**
 * Swipeable card stack（lucian #053 移植；PLAN-8 §10 / SPEC §20.4；零新增依赖）。
 *
 * 叠放：第 d 张（0 = 最前）translationY = d * 14dp、scale = 1 - d * 0.05、zIndex = 10 - d，d > 2 隐藏；
 *      后卡直向层叠（不再扇形旋转错位），卡底 = 背景光晕（#474 暖 / 玫 / 冷径向光斑）+ 淡彩卡片层。
 * 拖动（前景卡）：translationX = x、translationY = y * 0.4、rotation = x * 0.07°（x 以 px 计，与原文一致）；
 *      左右提示胶囊「上一项」/「下一项」透明度 = clamp(|x| / (卡宽 * 0.3))，分别映射 indigo / teal。
 * 松手：|x| > 卡宽 * 0.35 或 |vx| > 550dp/s → 甩出到 (dir * 420dp, -40dp, dir * 28°)，
 *      550ms cubic-bezier(.3,.6,.4,1)，alpha → 0；随后回调 onCardSelected(下一张 id)，
 *      其余卡按新顺序 500ms spring（cubic-bezier(.34,1.56,.64,1)）重排；否则 500ms spring 回弹。
 * 按压：前景卡缩放 0.96；计时中（locked）或仅一张卡不可拖动；空列表显示引导卡。
 * 数据签名不变时不重建、不重播动画；系统关闭动画时直接跳转 / 回调。
 *
 * 本 View 不承载业务：切换活动由父层 POST /api/today/pick 后经 controller 回调重新 setCards。
 */
public class CardStackView extends FrameLayout {

    /** 一张卡的业务数据（由页面按领域状态映射，不反向依赖领域模型）。 */
    public static class CardItem {
        public final String id;
        public final String title;
        public final String subtitle;
        public final String caption;
        public final String meta;
        public final int tileBgRes;
        public final int iconRes;
        public final int iconTintRes;
        public final boolean completed;

        public CardItem(String id, String title, String subtitle, String caption, String meta,
                        int tileBgRes, int iconRes, int iconTintRes, boolean completed) {
            this.id = (id == null) ? "" : id;
            this.title = (title == null) ? "" : title;
            this.subtitle = (subtitle == null) ? "" : subtitle;
            this.caption = (caption == null) ? "" : caption;
            this.meta = (meta == null) ? "" : meta;
            this.tileBgRes = tileBgRes;
            this.iconRes = iconRes;
            this.iconTintRes = iconTintRes;
            this.completed = completed;
        }
    }

    /** 滑动切换回调：参数是目标活动 id（父层据此 POST /api/today/pick）。 */
    public interface OnCardSelectedListener {
        void onCardSelected(String id);
    }

    /** 前景卡相对卡堆的留白（dp）：左右留出拖动 / 甩出空间，下边留给层叠后卡。 */
    private static final int CARD_MARGIN_H_DP = 40;
    private static final int CARD_MARGIN_TOP_DP = 14;
    private static final int CARD_MARGIN_BOTTOM_DP = 50;

    /** #053 堆叠几何：后卡下移 14dp / 缩小 5% / 最多可见 2 层。 */
    private static final float STACK_OFFSET_DP = 14f;
    private static final float STACK_SCALE_STEP = 0.05f;
    private static final int STACK_VISIBLE_DEPTH = 2;
    /** 后层淡彩卡色（按层深循环：第 2 张 indigo / 第 3 张 tomato / 第 4 张 teal；深色取 values-night 同名色）。 */
    private static final int[] BACK_LAYER_COLORS = {
            R.color.tile_indigo, R.color.tile_tomato, R.color.tile_teal
    };
    /** #053 过渡：后卡重排 / 回弹 500ms spring；甩出 550ms cubic-bezier(.3,.6,.4,1)；隐藏 400ms。 */
    private static final long STACK_MS = 500L;
    private static final long FLY_MS = 550L;
    private static final long HIDE_MS = 400L;
    /** #053 甩出目标：dir * 420dp, -40dp, dir * 28°。 */
    private static final float FLY_X_DP = 420f;
    private static final float FLY_Y_DP = -40f;
    private static final float FLY_ROTATION_DEG = 28f;
    /** #053 拖动跟手：y * 0.4、rotate x * 0.07°（x 以 px 计）。 */
    private static final float DRAG_Y_RATIO = 0.4f;
    private static final float DRAG_ROT_PER_PX = 0.07f;
    /** #053 松手：|x| > 卡宽 * 0.35（原文 110 / 310），或速度超过等效 550dp/s。 */
    private static final float SWIPE_FRACTION = 0.35f;
    private static final float SWIPE_VELOCITY_DP = 550f;
    /** #053 提示胶囊：透明度 = clamp(|x| / (卡宽 * 0.3))（原文 x / 90，90 ≈ 310 * 0.29）。 */
    private static final float STAMP_FRACTION = 0.3f;
    /** 前景卡按压缩放（PlAN-8 §3）。 */
    private static final float PRESS_SCALE = 0.96f;

    private final float density;
    private final int touchSlop;

    private final List<CardItem> items = new ArrayList<CardItem>();
    private final List<CardHolder> holders = new ArrayList<CardHolder>();
    private String selectedId;
    private int frontIndex;
    private boolean locked;
    private boolean emptyState;
    private OnCardSelectedListener listener;

    private String emptyTitle = "";
    private String emptySub = "";
    private int emptyTileBgRes = R.drawable.bg_tile_indigo;
    private int emptyIconRes = R.drawable.ic_sparkle;

    private String lastDataSig;

    private VelocityTracker velocityTracker;
    private float downRawX;
    private float downRawY;
    private boolean dragging;
    private boolean switching;

    /** 每张卡 = 外层容器（动画 / 触摸）+ item_timer_card 内容 + 两枚方向提示胶囊。 */
    private static final class CardHolder {
        View root;
        View content;
        TextView prevStamp;
        TextView nextStamp;
        ImageView icon;
        TextView title;
        TextView subtitle;
        TextView caption;
        TextView meta;
        View divider;
    }

    public CardStackView(Context context) {
        this(context, null);
    }

    public CardStackView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setClipChildren(false);
        setClipToPadding(false);
    }

    // ---------------- 公开 API ----------------

    /** 空列表时的引导卡内容（标题 + 副标题 + 图标块）。 */
    public void setEmptyState(String title, String sub, int tileBgRes, int iconRes) {
        emptyTitle = (title == null) ? "" : title;
        emptySub = (sub == null) ? "" : sub;
        emptyTileBgRes = tileBgRes;
        emptyIconRes = iconRes;
        if (items.isEmpty()) {
            lastDataSig = dataSignature();
            rebuild(0);
        }
    }

    /**
     * 下发卡堆数据。
     *
     * @param cards       按今日承诺顺序排列的卡片（空列表 → 引导卡）
     * @param selectedId  当前活动 id（不在 cards 中时以第一张为前景）
     * @param locked      计时中锁定（不可滑动切换）
     * @param l           滑动切换回调（可为 null）
     */
    public void setCards(List<CardItem> cards, String selectedId, boolean locked,
                         OnCardSelectedListener l) {
        items.clear();
        if (cards != null) items.addAll(cards);
        this.selectedId = selectedId;
        this.locked = locked;
        this.listener = l;
        String sig = dataSignature();
        if (sig.equals(lastDataSig) && !holders.isEmpty()) {
            // 数据签名不变：不重建、不重播动画；仅当选中项变化时按新顺序重排（如父层拒绝切换）
            if (!emptyState && !switching) {
                int idx = frontIndexFor(selectedId);
                if (idx != frontIndex) {
                    frontIndex = idx;
                    applyStack(Motion.animationsEnabled(getContext()));
                }
            }
            return;
        }
        lastDataSig = sig;
        rebuild(frontIndexFor(selectedId));
    }

    /** 当前是否锁定（计时中不可切换）。 */
    public boolean isLocked() {
        return locked;
    }

    // ---------------- 签名 / 索引 ----------------

    /** 数据签名：只含卡片内容 / 空状态（不含 selectedId 与 locked，选中变化走重排而不是重建）。 */
    private String dataSignature() {
        StringBuilder sb = new StringBuilder();
        sb.append("n=").append(items.size());
        for (CardItem c : items) {
            sb.append('|').append(c.id).append('~').append(c.title).append('~')
                    .append(c.subtitle).append('~').append(c.caption).append('~')
                    .append(c.meta).append('~').append(c.tileBgRes).append(',')
                    .append(c.iconRes).append(',').append(c.iconTintRes).append(',')
                    .append(c.completed);
        }
        if (items.isEmpty()) {
            sb.append("|empty=").append(emptyTitle).append('~').append(emptySub).append('~')
                    .append(emptyTileBgRes).append(',').append(emptyIconRes);
        }
        return sb.toString();
    }

    private int frontIndexFor(String id) {
        if (items.isEmpty()) return 0;
        if (id != null) {
            for (int i = 0; i < items.size(); i++) {
                if (id.equals(items.get(i).id)) return i;
            }
        }
        return 0;
    }

    private FrameLayout.LayoutParams cardLayoutParams() {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER);
        lp.leftMargin = Math.round(CARD_MARGIN_H_DP * density);
        lp.rightMargin = Math.round(CARD_MARGIN_H_DP * density);
        lp.topMargin = Math.round(CARD_MARGIN_TOP_DP * density);
        lp.bottomMargin = Math.round(CARD_MARGIN_BOTTOM_DP * density);
        return lp;
    }

    private CardHolder frontHolder() {
        if (holders.isEmpty()) return null;
        int idx = Math.max(0, Math.min(frontIndex, holders.size() - 1));
        return holders.get(idx);
    }

    private CardHolder holderOf(View v) {
        for (CardHolder h : holders) {
            if (h.root == v) return h;
        }
        return null;
    }

    // ---------------- 构建 ----------------

    private void rebuild(int newFront) {
        for (CardHolder h : holders) {
            h.root.animate().cancel();
        }
        removeAllViews();
        holders.clear();
        dragging = false;
        switching = false;
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
        addGlow();
        if (items.isEmpty()) {
            emptyState = true;
            frontIndex = 0;
            CardHolder h = buildEmptyHolder();
            addView(h.root);
            holders.add(h);
            applyStack(false);
            return;
        }
        emptyState = false;
        frontIndex = Math.max(0, Math.min(newFront, items.size() - 1));
        for (int i = 0; i < items.size(); i++) {
            CardHolder h = buildItemHolder(items.get(i));
            addView(h.root);
            holders.add(h);
        }
        applyStack(false);
    }

    /** #474 卡堆背后光晕：静态径向光斑（暖 / 玫红 / 冷紫），放最底层，不可交互。 */
    private void addGlow() {
        View glow = new View(getContext());
        glow.setBackgroundResource(R.drawable.bg_stack_glow);
        glow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(glow, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
    }

    private View inflateCardContent(FrameLayout root) {
        View content = LayoutInflater.from(getContext()).inflate(R.layout.item_timer_card, root, false);
        root.addView(content, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        return content;
    }

    private CardHolder buildItemHolder(CardItem item) {
        CardHolder h = new CardHolder();
        FrameLayout root = new FrameLayout(getContext());
        root.setLayoutParams(cardLayoutParams());
        root.setClipChildren(false);
        View content = inflateCardContent(root);
        h.root = root;
        h.content = content;
        h.icon = content.findViewById(R.id.card_icon);
        h.title = content.findViewById(R.id.card_title);
        h.subtitle = content.findViewById(R.id.card_subtitle);
        h.caption = content.findViewById(R.id.card_caption);
        h.meta = content.findViewById(R.id.card_meta);
        h.divider = content.findViewById(R.id.card_divider);

        // #053 方向提示胶囊：左「上一项」(indigo) / 右「下一项」(teal)，随拖动渐显
        h.prevStamp = makeStamp(getContext().getString(R.string.timer_swipe_prev),
                R.color.tile_indigo, R.color.stat_text, Gravity.TOP | Gravity.START, -14f);
        h.nextStamp = makeStamp(getContext().getString(R.string.timer_swipe_next),
                R.color.tile_teal, R.color.ok_text, Gravity.TOP | Gravity.END, 14f);
        root.addView(h.prevStamp);
        root.addView(h.nextStamp);

        bindItem(h, item);
        root.setOnTouchListener(cardTouch);
        return h;
    }

    private TextView makeStamp(String text, int bgColorRes, int textColorRes, int gravity, float rotation) {
        TextView tv = new TextView(getContext());
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(12f * density);
        bg.setColor(ContextCompat.getColor(getContext(), bgColorRes));
        tv.setBackground(bg);
        tv.setText(text);
        tv.setTextColor(ContextCompat.getColor(getContext(), textColorRes));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tv.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        tv.setLetterSpacing(0.06f);
        int padH = Math.round(12f * density);
        int padV = Math.round(6f * density);
        tv.setPadding(padH, padV, padH, padV);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, gravity);
        lp.setMarginStart(Math.round(16f * density));
        lp.setMarginEnd(Math.round(16f * density));
        lp.topMargin = Math.round(16f * density);
        tv.setLayoutParams(lp);
        tv.setRotation(rotation);
        tv.setAlpha(0f);
        tv.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        return tv;
    }

    private void bindItem(CardHolder h, CardItem item) {
        h.icon.setBackgroundResource(item.tileBgRes);
        h.icon.setImageResource(item.iconRes);
        h.icon.setColorFilter(ContextCompat.getColor(getContext(), item.iconTintRes));
        h.title.setText(item.title);
        h.title.setPaintFlags(item.completed
                ? (h.title.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG)
                : (h.title.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG));
        h.subtitle.setText(item.subtitle);
        h.caption.setText(item.caption);
        h.meta.setText(item.meta);
        String desc = getContext().getString(R.string.timer_card_title) + "：" + item.title
                + "，" + item.subtitle;
        if (items.size() > 1) {
            desc = desc + "，" + getContext().getString(R.string.timer_card_more, items.size() - 1);
        }
        h.root.setContentDescription(desc);
        h.root.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    private CardHolder buildEmptyHolder() {
        CardHolder h = new CardHolder();
        FrameLayout root = new FrameLayout(getContext());
        root.setLayoutParams(cardLayoutParams());
        View content = inflateCardContent(root);
        h.root = root;
        h.content = content;
        h.icon = content.findViewById(R.id.card_icon);
        h.title = content.findViewById(R.id.card_title);
        h.subtitle = content.findViewById(R.id.card_subtitle);
        h.caption = content.findViewById(R.id.card_caption);
        h.meta = content.findViewById(R.id.card_meta);
        h.divider = content.findViewById(R.id.card_divider);
        h.icon.setBackgroundResource(emptyTileBgRes);
        h.icon.setImageResource(emptyIconRes);
        h.icon.setColorFilter(ContextCompat.getColor(getContext(), R.color.stat_text));
        h.title.setText(emptyTitle);
        h.subtitle.setText(emptySub);
        h.caption.setVisibility(View.GONE);
        h.meta.setVisibility(View.GONE);
        h.divider.setVisibility(View.GONE);
        root.setContentDescription(emptyTitle + "，" + emptySub);
        root.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        return h;
    }

    /**
     * 后层淡彩卡层（PLAN-8 修订）：前景保留白卡内容；后层隐藏内容并显示按层深循环的淡彩圆角卡层
     * （d = 1 indigo / d = 2 tomato / d = 3 teal，深色自动取 values-night 同名色；描边 glass_stroke）。
     * 不改 #053 堆叠几何：translationY 14dp × d、scale 1 − 0.05 × d。
     */
    private void applyLayerLook(CardHolder h, int depth, boolean front) {
        if (h == null || h.root == null) return;
        if (front) {
            h.root.setBackground(null);
            if (h.content != null) h.content.setVisibility(VISIBLE);
            return;
        }
        int n = BACK_LAYER_COLORS.length;
        int colorRes = BACK_LAYER_COLORS[((depth - 1) % n + n) % n];
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(24f * density);
        bg.setColor(ContextCompat.getColor(getContext(), colorRes));
        bg.setStroke(Math.max(1, Math.round(1f * density)),
                ContextCompat.getColor(getContext(), R.color.glass_stroke));
        h.root.setBackground(bg);
        if (h.content != null) h.content.setVisibility(INVISIBLE);
    }

    // ---------------- 叠放布局 / 重排 ----------------

    /**
     * 按 #053 叠放几何落位：d = (i - frontIndex + n) % n；
     * translationY = d * 14dp、scale = 1 - d * 0.05、zIndex = 10 - d、d > 2 隐藏；
     * animate = true 时重排用 500ms spring。
     */
    private void applyStack(boolean animate) {
        final int n = holders.size();
        if (n == 0) return;
        final int[] depths = new int[n];
        int maxDepth = 0;
        for (int i = 0; i < n; i++) {
            int depth = emptyState ? 0 : (((i - frontIndex) % n + n) % n);
            depths[i] = depth;
            if (depth > maxDepth) maxDepth = depth;
        }
        // 绘制顺序（#053 zIndex = 10 - d 的 Android 等价）：d 越大越靠后，前景（d = 0）最后绘制在最上层
        for (int depth = maxDepth; depth >= 0; depth--) {
            for (int i = 0; i < n; i++) {
                if (depths[i] == depth) bringChildToFront(holders.get(i).root);
            }
        }
        for (int i = 0; i < n; i++) {
            final int index = i;
            final CardHolder h = holders.get(i);
            final View r = h.root;
            r.animate().cancel();
            final int d = depths[i];
            boolean visible = d <= STACK_VISIBLE_DEPTH;
            float ty = d * STACK_OFFSET_DP * density;
            float sc = 1f - d * STACK_SCALE_STEP;
            boolean isFront = (d == 0);
            applyLayerLook(h, d, isFront);
            r.setImportantForAccessibility(isFront
                    ? IMPORTANT_FOR_ACCESSIBILITY_YES
                    : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            if (!animate) {
                r.setVisibility(visible ? VISIBLE : INVISIBLE);
                r.setTranslationX(0f);
                r.setTranslationY(ty);
                r.setRotation(0f);
                r.setScaleX(sc);
                r.setScaleY(sc);
                r.setAlpha(visible ? 1f : 0f);
            } else if (visible) {
                r.setVisibility(VISIBLE);
                r.animate()
                        .translationX(0f)
                        .translationY(ty)
                        .rotation(0f)
                        .scaleX(sc)
                        .scaleY(sc)
                        .alpha(1f)
                        .setDuration(STACK_MS)
                        .setInterpolator(Motion.springInterpolator())
                        .start();
            } else if (r.getVisibility() == VISIBLE && r.getAlpha() > 0f) {
                r.animate()
                        .alpha(0f)
                        .translationY(ty)
                        .scaleX(sc)
                        .scaleY(sc)
                        .setDuration(HIDE_MS)
                        .withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                int nn = holders.size();
                                if (nn == 0) return;
                                int dd = emptyState ? 0 : (((index - frontIndex) % nn + nn) % nn);
                                if (dd > STACK_VISIBLE_DEPTH) {
                                    r.setVisibility(INVISIBLE);
                                    r.setAlpha(0f);
                                }
                            }
                        })
                        .start();
            } else {
                r.setVisibility(INVISIBLE);
                r.setAlpha(0f);
                r.setTranslationX(0f);
                r.setTranslationY(ty);
                r.setRotation(0f);
                r.setScaleX(sc);
                r.setScaleY(sc);
            }
            if (isFront && h.prevStamp != null && h.nextStamp != null) {
                h.prevStamp.setAlpha(0f);
                h.nextStamp.setAlpha(0f);
            }
        }
    }

    private void advanceTo(String targetId, boolean animate) {
        int idx = frontIndexFor(targetId);
        selectedId = targetId;
        frontIndex = idx;
        applyStack(animate);
    }

    // ---------------- 拖动 / 切换 ----------------

    private boolean canSwipe() {
        return !locked && !switching && !emptyState && items.size() > 1 && frontHolder() != null;
    }

    private void endDrag() {
        if (getParent() != null) {
            getParent().requestDisallowInterceptTouchEvent(false);
        }
    }

    private void pressDown(View v) {
        if (!Motion.animationsEnabled(getContext())) return;
        v.animate().cancel();
        v.animate().scaleX(PRESS_SCALE).scaleY(PRESS_SCALE)
                .setDuration(Motion.PRESS)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    private void releasePress(View v) {
        if (!Motion.animationsEnabled(getContext())) {
            v.setScaleX(1f);
            v.setScaleY(1f);
            return;
        }
        v.animate().cancel();
        v.animate().scaleX(1f).scaleY(1f)
                .setDuration(STACK_MS)
                .setInterpolator(Motion.springInterpolator())
                .start();
    }

    /** #053 未达阈值：回弹到 x = y = rot = 0（500ms spring），提示胶囊归零。 */
    private void springBack(View v) {
        CardHolder h = holderOf(v);
        if (h != null && h.prevStamp != null && h.nextStamp != null) {
            h.prevStamp.setAlpha(0f);
            h.nextStamp.setAlpha(0f);
        }
        if (!Motion.animationsEnabled(getContext())) {
            v.setTranslationX(0f);
            v.setTranslationY(0f);
            v.setRotation(0f);
            v.setScaleX(1f);
            v.setScaleY(1f);
            return;
        }
        v.animate().cancel();
        v.animate().translationX(0f).translationY(0f).rotation(0f)
                .scaleX(1f).scaleY(1f)
                .setDuration(STACK_MS)
                .setInterpolator(Motion.springInterpolator())
                .start();
    }

    /** 按方向找下一张：dir = +1（向右滑）取前一张，dir = -1（向左滑）取后一张，循环。 */
    private String neighborId(int dir) {
        int n = items.size();
        if (n <= 1) return null;
        int idx = Math.max(0, Math.min(frontIndex, n - 1));
        int next = ((idx - dir) % n + n) % n;
        return items.get(next).id;
    }

    private void updateStamps(CardHolder h, float x, float width) {
        if (h == null || h.prevStamp == null || h.nextStamp == null) return;
        float t = Math.min(1f, Math.abs(x) / (width * STAMP_FRACTION));
        if (x > 0f) {
            h.prevStamp.setAlpha(t);
            h.nextStamp.setAlpha(0f);
        } else if (x < 0f) {
            h.nextStamp.setAlpha(t);
            h.prevStamp.setAlpha(0f);
        } else {
            h.prevStamp.setAlpha(0f);
            h.nextStamp.setAlpha(0f);
        }
    }

    /** #053 甩出：translate(dir * 420dp, -40dp) rotate(dir * 28°)、550ms cubic-bezier(.3,.6,.4,1)、alpha → 0。 */
    private void flyOut(final CardHolder h, final int dir) {
        final String targetId = neighborId(dir);
        if (targetId == null) {
            springBack(h.root);
            return;
        }
        final View v = h.root;
        if (h.prevStamp != null && h.nextStamp != null) {
            h.prevStamp.setAlpha(dir > 0 ? 1f : 0f);
            h.nextStamp.setAlpha(dir < 0 ? 1f : 0f);
        }
        if (!Motion.animationsEnabled(getContext())) {
            v.animate().cancel();
            v.setTranslationX(0f);
            v.setTranslationY(0f);
            v.setRotation(0f);
            v.setScaleX(1f);
            v.setScaleY(1f);
            v.setAlpha(0f);
            if (h.prevStamp != null) h.prevStamp.setAlpha(0f);
            if (h.nextStamp != null) h.nextStamp.setAlpha(0f);
            advanceTo(targetId, false);
            if (listener != null) listener.onCardSelected(targetId);
            return;
        }
        switching = true;
        // 前景卡已是最后一个子视图（绘制在最上层），不额外改 z
        v.animate().cancel();
        v.animate()
                .translationX(dir * FLY_X_DP * density)
                .translationY(FLY_Y_DP * density)
                .rotation(dir * FLY_ROTATION_DEG)
                .alpha(0f)
                .setDuration(FLY_MS)
                .setInterpolator(new PathInterpolator(0.3f, 0.6f, 0.4f, 1f))
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        switching = false;
                        v.setVisibility(INVISIBLE);
                        v.setTranslationX(0f);
                        v.setTranslationY(0f);
                        v.setRotation(0f);
                        v.setScaleX(1f);
                        v.setScaleY(1f);
                        v.setAlpha(0f);
                        if (h.prevStamp != null) h.prevStamp.setAlpha(0f);
                        if (h.nextStamp != null) h.nextStamp.setAlpha(0f);
                        // 剩余卡按新顺序以 500ms spring 重排，然后回调父层 pick
                        advanceTo(targetId, true);
                        if (listener != null) listener.onCardSelected(targetId);
                    }
                })
                .start();
    }

    private final OnTouchListener cardTouch = new OnTouchListener() {
        @Override
        public boolean onTouch(View v, MotionEvent event) {
            CardHolder h = holderOf(v);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (!canSwipe() || h == null || h != frontHolder()) return false;
                    if (velocityTracker == null) {
                        velocityTracker = VelocityTracker.obtain();
                    } else {
                        velocityTracker.clear();
                    }
                    velocityTracker.addMovement(event);
                    downRawX = event.getRawX();
                    downRawY = event.getRawY();
                    dragging = false;
                    pressDown(v);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    if (velocityTracker == null) return false;
                    velocityTracker.addMovement(event);
                    float dx = event.getRawX() - downRawX;
                    float dy = event.getRawY() - downRawY;
                    if (!dragging) {
                        if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy)) {
                            dragging = true;
                            v.animate().cancel();
                            v.setScaleX(1f);
                            v.setScaleY(1f);
                            if (getParent() != null) {
                                getParent().requestDisallowInterceptTouchEvent(true);
                            }
                        }
                    }
                    if (dragging) {
                        // #053：translate(x, y * 0.4) rotate(x * 0.07deg)，x 以 px 计
                        v.setTranslationX(dx);
                        v.setTranslationY(dy * DRAG_Y_RATIO);
                        v.setRotation(dx * DRAG_ROT_PER_PX);
                        updateStamps(holderOf(v), dx, Math.max(1f, v.getWidth()));
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    float dx = event.getRawX() - downRawX;
                    float vx = 0f;
                    if (velocityTracker != null) {
                        velocityTracker.addMovement(event);
                        velocityTracker.computeCurrentVelocity(1000);
                        vx = velocityTracker.getXVelocity();
                        if (Float.isNaN(vx)) vx = 0f;
                        velocityTracker.recycle();
                        velocityTracker = null;
                    }
                    endDrag();
                    if (dragging) {
                        dragging = false;
                        float width = Math.max(1f, v.getWidth());
                        boolean fling = Math.abs(dx) > width * SWIPE_FRACTION
                                || Math.abs(vx) > SWIPE_VELOCITY_DP * density;
                        if (fling && canSwipe() && h != null) {
                            // 方向：x + vx * 0.1s（等效原文 x + vx * 6 个事件）
                            int dir = (dx + vx * 0.1f) > 0f ? 1 : -1;
                            flyOut(h, dir);
                        } else {
                            springBack(v);
                        }
                    } else {
                        releasePress(v);
                    }
                    return true;
                }
                case MotionEvent.ACTION_CANCEL: {
                    if (velocityTracker != null) {
                        velocityTracker.recycle();
                        velocityTracker = null;
                    }
                    endDrag();
                    if (dragging) {
                        dragging = false;
                        springBack(v);
                    } else {
                        releasePress(v);
                    }
                    return true;
                }
                default:
                    return false;
            }
        }
    };
}
