package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.xy.promisepromise.BuildConfig;
import com.xy.promisepromise.MainActivity;
import com.xy.promisepromise.R;
import com.xy.promisepromise.account.Profile;
import com.xy.promisepromise.ai.AiConfigStore;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.Settings;
import com.xy.promisepromise.service.PomodoroService;
import com.xy.promisepromise.util.BackupFiles;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 设置视图（PLAN-9 §4.4 分组行式）：
 * 账号（本地账号页）、偏好（计时设置页 / 局域网同步子页 / 后台响铃开关）、数据（导出 / 导入本机数据）、
 * 关于（关于页）。各子页由 MainActivity 统一入返回栈。
 *
 * v2 视觉层（不改业务语义）：
 *  - 去「框上叠框」：分组卡是唯一一层卡片（存根式纸白卡 bg_group_card），组内每行是「分组里平铺的行」，
 *    行不再有自己的卡片 / 键帽背景，行间用 1dp 发丝线（@color/line）分隔；
 *  - 回纸色体系：背景由 SettingsBackdropDrawable 提供（header_start → header_end → paper 暖纸渐变 +
 *    极淡植物色光斑 + 纸纹 + 叶片剪影），不再整页琥珀；
 *  - 框上植物 / 动物：四张分组卡右上角各有一枚装饰（账号=幼芽 / 偏好=叶片 / 数据=番茄果实 / 关于=小鸟），
 *    由单 ambient ticker 驱动持续微动（生长 / 轻摆 / 呼吸 / 浮动），不遮挡文字与点击；
 *  - 行反馈：按压时行轻微缩放 + 行首圆徽章 Q 弹 + chevron 右移回弹；
 *  - sw_background_ring → SwitchCompat + 液态滑轨 / 玻璃球拇指（LiquidSwitchDrawable）。
 */
public class SettingsFragment extends Fragment implements AppController.Listener {

    private static final int REQ_EXPORT = 2001;
    private static final int REQ_IMPORT = 2002;

    private static final float CARD_FLOAT_DP = 1.5f;
    private static final float[] CARD_FLOAT_PERIOD_S = { 6.0f, 6.6f, 6.2f, 6.8f };
    private static final float[] CARD_FLOAT_PHASE = { 0f, 1.6f, 3.1f, 4.5f };
    private static final float BADGE_FLOAT_DP = 0.7f;
    private static final float PRESS_ROW_SCALE = 0.985f;
    private static final float CHEVRON_PRESS_DP = 3f;
    /** 框上装饰微动：周期（秒）与初相（rad），四枚装饰错相，避免同步律动 */
    private static final float DECO_SPROUT_PERIOD_S = 5.4f;
    private static final float DECO_SPROUT_PHASE = 0f;
    private static final float DECO_LEAF_PERIOD_S = 4.2f;
    private static final float DECO_LEAF_PHASE = 1.4f;
    private static final float DECO_BERRY_PERIOD_S = 3.6f;
    private static final float DECO_BERRY_PHASE = 2.6f;
    private static final float DECO_BIRD_PERIOD_S = 5.0f;
    private static final float DECO_BIRD_PHASE = 3.9f;

    private AppController controller;
    private TextView tvAvatar;
    private TextView tvAccountName;
    private TextView tvTimerSummary;
    private TextView tvSyncSummary;
    private TextView tvAiSummary;
    private TextView tvAboutVersion;
    private View rowAccount;
    private LinearLayout rowTimer;
    private LinearLayout rowSync;
    private LinearLayout rowAi;
    private LinearLayout rowExport;
    private LinearLayout rowImport;
    private LinearLayout rowAbout;
    private SwitchCompat swBackgroundRing;
    private boolean bindingRing;
    private boolean entered;
    private View cardPrefs;
    private View cardData;
    private View cardAbout;

    // L2 视觉层
    private View settingsScroll;
    private View badgeAccount;
    private View ivIconTimer;
    private View ivIconSync;
    private View ivIconAi;
    private View ivIconBell;
    private View ivIconExport;
    private View ivIconImport;
    private View ivIconAbout;
    private View ivChevronAccount;
    private View ivChevronTimer;
    private View ivChevronSync;
    private View ivChevronAi;
    private View ivChevronExport;
    private View ivChevronImport;
    private View ivChevronAbout;
    private View rowBackgroundRing;
    private View decoAccount;
    private View decoPrefs;
    private View decoData;
    private View decoAbout;

    private SettingsBackdropDrawable backdrop;
    private View[] cardViews;
    private GlassBadgeDrawable avatarBadge;
    private GlassBadgeDrawable timerBadge;
    private GlassBadgeDrawable syncBadge;
    private GlassBadgeDrawable aiBadge;
    private GlassBadgeDrawable bellBadge;
    private GlassBadgeDrawable exportBadge;
    private GlassBadgeDrawable importBadge;
    private GlassBadgeDrawable aboutBadge;
    private LiquidSwitchDrawable.Track switchTrack;
    private LiquidSwitchDrawable.Thumb switchThumb;
    private final List<BadgeBreath> badgeBreaths = new ArrayList<BadgeBreath>();

    private ValueAnimator ambientAnim;
    private long ambientBaseMs;
    private float ambientSeconds;
    private float ambientSecBase;
    private boolean ringRowPressActive;
    private float pressDownRawX;
    private float pressDownRawY;
    private final Rect tmpRect = new Rect();

    private String lastTimerSummary;
    private String lastSyncSummary;
    private String lastAiSummary;
    /** AI 分析配置（设备级，独立文件；设置页只读配置状态） */
    private AiConfigStore aiConfigStore;
    private String lastAboutVersion;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        tvAvatar = v.findViewById(R.id.tv_avatar);
        tvAccountName = v.findViewById(R.id.tv_account_name);
        tvTimerSummary = v.findViewById(R.id.tv_timer_summary);
        tvSyncSummary = v.findViewById(R.id.tv_sync_summary);
        tvAiSummary = v.findViewById(R.id.tv_ai_summary);
        tvAboutVersion = v.findViewById(R.id.tv_about_version);
        rowAccount = v.findViewById(R.id.row_account);
        rowTimer = v.findViewById(R.id.row_timer);
        rowSync = v.findViewById(R.id.row_sync);
        rowAi = v.findViewById(R.id.row_ai);
        rowExport = v.findViewById(R.id.row_export);
        rowImport = v.findViewById(R.id.row_import);
        rowAbout = v.findViewById(R.id.row_about);
        swBackgroundRing = v.findViewById(R.id.sw_background_ring);
        cardPrefs = v.findViewById(R.id.card_prefs);
        cardData = v.findViewById(R.id.card_data);
        cardAbout = v.findViewById(R.id.card_about);
        settingsScroll = v.findViewById(R.id.settings_scroll);
        badgeAccount = v.findViewById(R.id.badge_account);
        ivIconTimer = v.findViewById(R.id.iv_icon_timer);
        ivIconSync = v.findViewById(R.id.iv_icon_sync);
        ivIconAi = v.findViewById(R.id.iv_icon_ai);
        ivIconBell = v.findViewById(R.id.iv_icon_bell);
        ivIconExport = v.findViewById(R.id.iv_icon_export);
        ivIconImport = v.findViewById(R.id.iv_icon_import);
        ivIconAbout = v.findViewById(R.id.iv_icon_about);
        ivChevronAccount = v.findViewById(R.id.iv_chevron_account);
        ivChevronTimer = v.findViewById(R.id.iv_chevron_timer);
        ivChevronSync = v.findViewById(R.id.iv_chevron_sync);
        ivChevronAi = v.findViewById(R.id.iv_chevron_ai);
        ivChevronExport = v.findViewById(R.id.iv_chevron_export);
        ivChevronImport = v.findViewById(R.id.iv_chevron_import);
        ivChevronAbout = v.findViewById(R.id.iv_chevron_about);
        rowBackgroundRing = v.findViewById(R.id.row_background_ring);

        applyVisualSkin(v);
        aiConfigStore = new AiConfigStore(requireContext().getApplicationContext());

        // 后台响铃开关：与同步子页同一套逻辑（Prefs + 前台服务 + 通知权限）；切换时只追加视觉弹性
        swBackgroundRing.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (!bindingRing) bounceRingToggle();
                if (bindingRing || controller == null || getContext() == null) return;
                controller.prefs().setBackgroundRing(isChecked);
                if (isChecked) {
                    if (getActivity() instanceof MainActivity) {
                        ((MainActivity) getActivity()).ensureNotificationPermission();
                    }
                    PomodoroService.start(requireContext());
                    Ui.show(getView(), getString(R.string.settings_background_ring_on));
                } else {
                    PomodoroService.stop(requireContext());
                    Ui.show(getView(), getString(R.string.settings_background_ring_off));
                }
            }
        });
        v.post(new Runnable() {
            @Override
            public void run() {
                if (getView() == null || !isAdded()) return;
                playEntrance();
            }
        });

        String version = BuildConfig.VERSION_NAME;
        tvAboutVersion.setText(version);
        lastAboutVersion = version;
        rowAccount.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                main().showAccount();
            }
        });
        rowTimer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                main().showTimerSettings();
            }
        });
        rowSync.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                main().showSyncSettings();
            }
        });
        rowAi.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                main().showAiSettings();
            }
        });
        rowAbout.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                main().showAbout();
            }
        });
        rowExport.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                startExport();
            }
        });
        rowImport.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                startImportPicker();
            }
        });
        attachKeycapPress(rowAccount, badgeAccount, ivChevronAccount);
        attachKeycapPress(rowTimer, ivIconTimer, ivChevronTimer);
        attachKeycapPress(rowSync, ivIconSync, ivChevronSync);
        attachKeycapPress(rowAi, ivIconAi, ivChevronAi);
        attachKeycapPress(rowExport, ivIconExport, ivChevronExport);
        attachKeycapPress(rowImport, ivIconImport, ivChevronImport);
        attachKeycapPress(rowAbout, ivIconAbout, ivChevronAbout);
    }

    // ---------------- v2：纸色体系 + 单层卡片 + 框上植物 / 动物视觉层 ----------------

    private void applyVisualSkin(View root) {
        final Context ctx = requireContext();
        final float density = getResources().getDisplayMetrics().density;
        final int tomato = ContextCompat.getColor(ctx, R.color.tomato);
        final int indigo = ContextCompat.getColor(ctx, R.color.indigo);
        final int teal = ContextCompat.getColor(ctx, R.color.teal);
        final int amber = ContextCompat.getColor(ctx, R.color.amber);

        backdrop = new SettingsBackdropDrawable(ctx);
        root.setBackground(backdrop);
        if (settingsScroll != null) {
            settingsScroll.setOnScrollChangeListener(new View.OnScrollChangeListener() {
                @Override
                public void onScrollChange(View view, int scrollX, int scrollY, int oldScrollX, int oldScrollY) {
                    if (backdrop != null) backdrop.setScrollOffset(scrollY);
                }
            });
            settingsScroll.setOnTouchListener(new View.OnTouchListener() {
                @Override
                public boolean onTouch(View view, MotionEvent event) {
                    return handleScrollPressTouch(event);
                }
            });
        }

        // 分组卡不再叠玻璃厚板：卡片外观交给 XML 的存根式纸白卡（bg_group_card：22dp 圆角 + card 实底 +
        // 1dp 细边 + 顶部柔光 + 6dp 投影），组内每行是「分组里平铺的行」，行间用 1dp 发丝线分隔。
        cardViews = new View[]{ rowAccount, cardPrefs, cardData, cardAbout };

        // 头像徽章：纸感圆徽章垫在头像后形成淡色光环
        avatarBadge = createBadge(ctx, tomato);
        if (badgeAccount != null) badgeAccount.setBackground(avatarBadge);

        // 行首纸感圆徽章（按组配色：计时 tomato / 同步 indigo / 响铃 amber / 数据 teal / 关于 amber）
        timerBadge = createBadge(ctx, tomato);
        if (ivIconTimer != null) ivIconTimer.setBackground(timerBadge);
        syncBadge = createBadge(ctx, indigo);
        if (ivIconSync != null) ivIconSync.setBackground(syncBadge);
        // AI 行徽章沿用星芒图标同色（stat_text），与回顾页 AI 卡保持同一视觉语言
        aiBadge = createBadge(ctx, ContextCompat.getColor(ctx, R.color.stat_text));
        if (ivIconAi != null) ivIconAi.setBackground(aiBadge);
        bellBadge = createBadge(ctx, amber);
        if (ivIconBell != null) ivIconBell.setBackground(bellBadge);
        exportBadge = createBadge(ctx, ContextCompat.getColor(ctx, R.color.ok));
        if (ivIconExport != null) ivIconExport.setBackground(exportBadge);
        importBadge = createBadge(ctx, indigo);
        if (ivIconImport != null) ivIconImport.setBackground(importBadge);
        aboutBadge = createBadge(ctx, tomato);
        if (ivIconAbout != null) ivIconAbout.setBackground(aboutBadge);

        badgeBreaths.clear();
        addBadgeBreath(badgeAccount, avatarBadge, 0.0f, 5.4f);
        addBadgeBreath(ivIconTimer, timerBadge, 0.0f, 5.4f);
        addBadgeBreath(ivIconSync, syncBadge, 1.4f, 5.6f);
        addBadgeBreath(ivIconAi, aiBadge, 1.8f, 5.5f);
        addBadgeBreath(ivIconBell, bellBadge, 2.1f, 5.2f);
        addBadgeBreath(ivIconExport, exportBadge, 2.9f, 5.8f);
        addBadgeBreath(ivIconImport, importBadge, 3.7f, 5.3f);
        addBadgeBreath(ivIconAbout, aboutBadge, 4.5f, 5.5f);

        // 行按压缩放以视图自身中心为轴（默认 pivot 在左上角，直接缩放会让文字整体位移）
        View[] pressRows = { rowAccount, rowTimer, rowSync, rowAi, rowExport, rowImport, rowAbout, rowBackgroundRing };
        for (int i = 0; i < pressRows.length; i++) {
            final View pr = pressRows[i];
            if (pr == null) continue;
            pr.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int l, int top, int r, int b,
                                           int ol, int ot, int or, int ob) {
                    if (v.getWidth() > 0 && v.getHeight() > 0) {
                        v.setPivotX(v.getWidth() / 2f);
                        v.setPivotY(v.getHeight() / 2f);
                    }
                }
            });
        }

        // 框上装饰：账号=幼芽 / 偏好=叶片 / 数据=番茄果实 / 关于=小鸟（右上角骑在卡边，不遮挡文字与点击）
        decoAccount = root.findViewById(R.id.deco_account);
        decoPrefs = root.findViewById(R.id.deco_prefs);
        decoData = root.findViewById(R.id.deco_data);
        decoAbout = root.findViewById(R.id.deco_about);
        if (decoPrefs != null) {
            // 叶片绕柄部（画布左下角）轻摆
            decoPrefs.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int l, int t, int r, int b,
                                           int ol, int ot, int or, int ob) {
                    if (v.getHeight() > 0) {
                        v.setPivotX(0f);
                        v.setPivotY(v.getHeight());
                    }
                }
            });
        }

        // 液态开关滑轨 / 玻璃球拇指（保持 SwitchCompat 与既有监听逻辑）
        if (swBackgroundRing != null) {
            switchTrack = new LiquidSwitchDrawable.Track(ctx);
            switchThumb = new LiquidSwitchDrawable.Thumb(ctx);
            swBackgroundRing.setSwitchMinWidth(Math.round(50f * density));
            swBackgroundRing.setThumbTextPadding(0);
            swBackgroundRing.setTrackTintList(null);
            swBackgroundRing.setThumbTintList(null);
            swBackgroundRing.setTrackDrawable(switchTrack);
            swBackgroundRing.setThumbDrawable(switchThumb);
            swBackgroundRing.setOnTouchListener(new View.OnTouchListener() {
                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    if (!v.isEnabled()) return false;
                    int action = event.getActionMasked();
                    if (action == MotionEvent.ACTION_DOWN) {
                        ringRowPressActive = true;
                        applyBellRowPress(true);
                    } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        releaseBellRowPress();
                    }
                    return false;
                }
            });
        }
    }

    private GlassBadgeDrawable createBadge(Context ctx, int accent) {
        GlassBadgeDrawable badge = new GlassBadgeDrawable(ctx);
        badge.setAccentColor(accent);
        return badge;
    }

    private void addBadgeBreath(View view, GlassBadgeDrawable drawable, float phase, float periodS) {
        if (view == null) return;
        badgeBreaths.add(new BadgeBreath(view, drawable, phase, periodS));
    }

    // ---------------- 按压反馈 ----------------

    private void attachKeycapPress(final View row, final View badge, final View chevron) {
        if (row == null) return;
        row.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (!v.isEnabled() || getContext() == null) return false;
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    applyKeycapPress(row, badge, chevron, true);
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    applyKeycapPress(row, badge, chevron, false);
                }
                return false;
            }
        });
    }

    private void applyKeycapPress(View row, View badge, View chevron, boolean pressed) {
        if (row == null || getContext() == null) return;
        if (!Motion.animationsEnabled(requireContext())) return;
        final float density = getResources().getDisplayMetrics().density;
        row.animate().cancel();
        if (pressed) {
            row.animate()
                    .scaleX(PRESS_ROW_SCALE)
                    .scaleY(PRESS_ROW_SCALE)
                    .setDuration(110L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
            if (badge != null) {
                badge.animate().cancel();
                badge.animate()
                        .scaleX(1.12f)
                        .scaleY(1.12f)
                        .rotation(8f)
                        .setDuration(120L)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            }
            if (chevron != null) {
                chevron.animate().cancel();
                chevron.animate()
                        .translationX(CHEVRON_PRESS_DP * density)
                        .setDuration(110L)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            }
        } else {
            row.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(380L)
                    .setInterpolator(Motion.springInterpolator())
                    .start();
            if (badge != null) {
                badge.animate().cancel();
                badge.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .rotation(0f)
                        .setDuration(420L)
                        .setInterpolator(Motion.springInterpolator())
                        .start();
            }
            if (chevron != null) {
                chevron.animate().cancel();
                chevron.animate()
                        .translationX(0f)
                        .setDuration(320L)
                        .setInterpolator(Motion.springInterpolator())
                        .start();
            }
        }
    }

    private void applyBellRowPress(boolean pressed) {
        if (rowBackgroundRing == null) return;
        applyKeycapPress(rowBackgroundRing, ivIconBell, null, pressed);
    }

    private void releaseBellRowPress() {
        if (!ringRowPressActive) return;
        ringRowPressActive = false;
        applyBellRowPress(false);
    }

    private boolean handleScrollPressTouch(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            pressDownRawX = event.getRawX();
            pressDownRawY = event.getRawY();
            releaseBellRowPress();
            if (rowBackgroundRing != null
                    && containsRawPoint(rowBackgroundRing, pressDownRawX, pressDownRawY)) {
                ringRowPressActive = true;
                applyBellRowPress(true);
            }
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (ringRowPressActive) {
                float dx = event.getRawX() - pressDownRawX;
                float dy = event.getRawY() - pressDownRawY;
                float slop = 14f * getResources().getDisplayMetrics().density;
                if (dx * dx + dy * dy > slop * slop) releaseBellRowPress();
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                || action == MotionEvent.ACTION_POINTER_UP) {
            releaseBellRowPress();
        }
        return false;
    }

    private boolean containsRawPoint(View view, float rawX, float rawY) {
        if (view == null || !view.getGlobalVisibleRect(tmpRect)) return false;
        return rawX >= tmpRect.left && rawX <= tmpRect.right
                && rawY >= tmpRect.top && rawY <= tmpRect.bottom;
    }

    private void bounceRingToggle() {
        if (getContext() == null || !Motion.animationsEnabled(requireContext())) return;
        if (swBackgroundRing != null) {
            swBackgroundRing.animate().cancel();
            swBackgroundRing.setScaleX(0.94f);
            swBackgroundRing.setScaleY(1.06f);
            swBackgroundRing.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(380L)
                    .setInterpolator(Motion.springInterpolator())
                    .start();
        }
        if (ivIconBell != null) {
            ivIconBell.animate().cancel();
            ivIconBell.setScaleX(1.16f);
            ivIconBell.setScaleY(1.16f);
            ivIconBell.setRotation(-8f);
            ivIconBell.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .rotation(0f)
                    .setDuration(420L)
                    .setInterpolator(Motion.springInterpolator())
                    .start();
        }
    }

    private void cancelPressAnimations() {
        View[] rows = { rowAccount, rowTimer, rowSync, rowAi, rowExport, rowImport, rowAbout, rowBackgroundRing };
        for (int i = 0; i < rows.length; i++) {
            View r = rows[i];
            if (r == null) continue;
            r.animate().cancel();
            r.setScaleX(1f);
            r.setScaleY(1f);
        }
        View[] badges = { badgeAccount, ivIconTimer, ivIconSync, ivIconBell, ivIconExport, ivIconImport, ivIconAbout };
        for (int i = 0; i < badges.length; i++) {
            View b = badges[i];
            if (b == null) continue;
            b.animate().cancel();
            b.setScaleX(1f);
            b.setScaleY(1f);
            b.setRotation(0f);
            b.setTranslationY(0f);
        }
        View[] chevrons = { ivChevronAccount, ivChevronTimer, ivChevronSync, ivChevronExport, ivChevronImport, ivChevronAbout };
        for (int i = 0; i < chevrons.length; i++) {
            View c = chevrons[i];
            if (c == null) continue;
            c.animate().cancel();
            c.setTranslationX(0f);
        }
        if (swBackgroundRing != null) {
            swBackgroundRing.animate().cancel();
            swBackgroundRing.setScaleX(1f);
            swBackgroundRing.setScaleY(1f);
        }
    }

    // ---------------- 轻浮 / 徽章呼吸（单 ambient 动画器） ----------------

    private void startAmbient() {
        if (getView() == null || getContext() == null || !Motion.animationsEnabled(requireContext())) {
            resetAmbient();
            return;
        }
        if (ambientAnim != null) return;
        ambientBaseMs = SystemClock.uptimeMillis();
        ambientSeconds = ambientSecBase;
        ambientAnim = ValueAnimator.ofFloat(0f, 1f);
        ambientAnim.setDuration(1000L);
        ambientAnim.setRepeatCount(ValueAnimator.INFINITE);
        ambientAnim.setInterpolator(new LinearInterpolator());
        ambientAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                ambientSeconds = ambientSecBase + (SystemClock.uptimeMillis() - ambientBaseMs) / 1000f;
                applyAmbient(ambientSeconds);
            }
        });
        ambientAnim.start();
    }

    private void applyAmbient(float t) {
        final float density = getResources().getDisplayMetrics().density;
        if (cardViews != null) {
            for (int i = 0; i < cardViews.length && i < CARD_FLOAT_PERIOD_S.length; i++) {
                View card = cardViews[i];
                if (card == null) continue;
                card.setTranslationY((float) Math.sin(2.0 * Math.PI * t / CARD_FLOAT_PERIOD_S[i]
                        + CARD_FLOAT_PHASE[i]) * CARD_FLOAT_DP * density);
            }
        }
        for (int i = 0; i < badgeBreaths.size(); i++) {
            BadgeBreath b = badgeBreaths.get(i);
            float phase = (float) (2.0 * Math.PI) * t / b.periodS + b.phase;
            b.view.setTranslationY((float) Math.sin(phase) * BADGE_FLOAT_DP * density);
            if (b.drawable != null) {
                b.drawable.setBreath(0.5f + 0.5f * (float) Math.sin(phase * 0.9f + 0.6f));
            }
        }
        applyDecoAmbient(t);
    }

    /**
     * 框上装饰持续微动（与徽章呼吸共用单一 ambient ticker，不另起 ticker）：
     *  幼芽 → 生长感（缩放 0.93↔1.00，周期 5.4s）；叶片 → 轻摆（±5°，周期 4.2s）；
     *  番茄果实 → 呼吸（缩放 0.95↔1.05，周期 3.6s）；小鸟 → 浮动（±3dp + 点头 ±3°，周期 5.0s）。
     * 系统关闭动画时不启动 ticker，四枚装饰停在静态终态（见 resetAmbient）。
     */
    private void applyDecoAmbient(float t) {
        final float density = getResources().getDisplayMetrics().density;
        if (decoAccount != null) {
            float p = (float) (2.0 * Math.PI) * t / DECO_SPROUT_PERIOD_S + DECO_SPROUT_PHASE;
            float s = 0.93f + 0.07f * (0.5f + 0.5f * (float) Math.sin(p));
            decoAccount.setScaleX(s);
            decoAccount.setScaleY(s);
        }
        if (decoPrefs != null) {
            float p = (float) (2.0 * Math.PI) * t / DECO_LEAF_PERIOD_S + DECO_LEAF_PHASE;
            decoPrefs.setRotation((float) Math.sin(p) * 5f);
        }
        if (decoData != null) {
            float p = (float) (2.0 * Math.PI) * t / DECO_BERRY_PERIOD_S + DECO_BERRY_PHASE;
            float s = 1f + 0.05f * (float) Math.sin(p);
            decoData.setScaleX(s);
            decoData.setScaleY(s);
        }
        if (decoAbout != null) {
            float p = (float) (2.0 * Math.PI) * t / DECO_BIRD_PERIOD_S + DECO_BIRD_PHASE;
            decoAbout.setTranslationY((float) Math.sin(p) * 3f * density);
            decoAbout.setRotation((float) Math.sin(p + 1.1f) * 3f);
        }
    }

    private void stopAmbient() {
        if (ambientAnim != null) {
            ambientSecBase = ambientSeconds;
            ambientAnim.cancel();
            ambientAnim = null;
        }
        resetAmbient();
    }

    private void resetAmbient() {
        if (cardViews != null) {
            for (int i = 0; i < cardViews.length; i++) {
                if (cardViews[i] != null) cardViews[i].setTranslationY(0f);
            }
        }
        for (int i = 0; i < badgeBreaths.size(); i++) {
            badgeBreaths.get(i).view.setTranslationY(0f);
        }
        if (decoAccount != null) {
            decoAccount.setScaleX(1f);
            decoAccount.setScaleY(1f);
        }
        if (decoPrefs != null) {
            decoPrefs.setRotation(0f);
        }
        if (decoData != null) {
            decoData.setScaleX(1f);
            decoData.setScaleY(1f);
        }
        if (decoAbout != null) {
            decoAbout.setTranslationY(0f);
            decoAbout.setRotation(0f);
        }
    }

    private MainActivity main() {
        return (MainActivity) requireActivity();
    }

    /** 页面进入：账号卡 + 分组卡错峰 3D 上浮，账号卡高光扫过一次（尊重系统动画开关）。 */
    private void playEntrance() {
        if (entered || getView() == null) return;
        entered = true;
        Motion.enterUp3D(rowAccount, 70L);
        Motion.enterUp3D(cardPrefs, 140L);
        Motion.enterUp3D(cardData, 210L);
        Motion.enterUp3D(cardAbout, 280L);
        if (rowAccount != null) {
            rowAccount.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (getView() == null) return;
                    Motion.sheen(rowAccount, 22f);
                }
            }, 120L);
        }
        if (getView() != null) {
            getView().postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (getView() == null) return;
                    startAmbient();
                }
            }, 520L);
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        if (backdrop != null) backdrop.setVisible(true, false);
        controller = main().controller();
        controller.addListener(this);
        if (controller.state() == null) {
            controller.refresh();
        } else {
            render();
        }
        if (entered) startAmbient();
    }

    @Override
    public void onStop() {
        super.onStop();
        stopAmbient();
        releaseBellRowPress();
        cancelPressAnimations();
        if (backdrop != null) backdrop.setVisible(false, false);
        if (switchTrack != null) switchTrack.stop();
        if (switchThumb != null) switchThumb.stop();
        if (controller != null) {
            controller.removeListener(this);
        }
    }

    @Override
    public void onDestroyView() {
        stopAmbient();
        releaseBellRowPress();
        cancelPressAnimations();
        if (backdrop != null) {
            backdrop.stop();
            backdrop.setVisible(false, false);
        }
        if (switchTrack != null) switchTrack.stop();
        if (switchThumb != null) switchThumb.stop();
        if (settingsScroll != null) {
            settingsScroll.setOnScrollChangeListener(null);
            settingsScroll.setOnTouchListener(null);
        }
        if (swBackgroundRing != null) {
            swBackgroundRing.setOnTouchListener(null);
            swBackgroundRing.setOnCheckedChangeListener(null);
        }
        View[] rows = { rowAccount, rowTimer, rowSync, rowAi, rowExport, rowImport, rowAbout, rowBackgroundRing };
        for (int i = 0; i < rows.length; i++) {
            if (rows[i] != null) rows[i].setOnTouchListener(null);
        }
        badgeBreaths.clear();
        cardViews = null;
        backdrop = null;
        avatarBadge = null;
        decoAccount = null;
        decoPrefs = null;
        decoData = null;
        decoAbout = null;
        timerBadge = null;
        syncBadge = null;
        aiBadge = null;
        bellBadge = null;
        exportBadge = null;
        importBadge = null;
        aboutBadge = null;
        switchTrack = null;
        switchThumb = null;
        entered = false;
        ringRowPressActive = false;
        lastTimerSummary = null;
        lastSyncSummary = null;
        lastAiSummary = null;
        lastAboutVersion = null;
        super.onDestroyView();
    }

    @Override
    public void onChanged() {
        render();
    }

    @Override
    public void onError(String message) {
        Ui.show(getView(), message);
    }

    @Override
    public void onNotice(String message) {
        Ui.show(getView(), message);
    }

    private void render() {
        if (controller == null) return;
        Profile profile = controller.profileStore().load();
        Ui.applyAvatar(tvAvatar, profile);
        tvAvatar.setContentDescription(getString(R.string.account_avatar_desc, profile.nickname));
        tvAccountName.setText(profile.nickname);
        AppState state = controller.state();
        if (state != null) {
            Settings s = state.settings;
            String timerSummary = getString(R.string.settings_timer_summary,
                    s.pomodoroMinutes, s.shortBreakMinutes, s.longBreakMinutes);
            lastTimerSummary = setValueWithAnim(tvTimerSummary, timerSummary, lastTimerSummary);
        }
        lastSyncSummary = setValueWithAnim(tvSyncSummary, controller.syncSummary(), lastSyncSummary);
        // AI 配置状态：只显示是否已配置，不显示接口地址与密钥
        if (tvAiSummary != null && aiConfigStore != null) {
            String aiText = getString(aiConfigStore.load().isConfigured()
                    ? R.string.settings_ai_summary_configured : R.string.settings_ai_summary_unconfigured);
            lastAiSummary = setValueWithAnim(tvAiSummary, aiText, lastAiSummary);
        }
        lastAboutVersion = setValueWithAnim(tvAboutVersion, BuildConfig.VERSION_NAME, lastAboutVersion);
        boolean ring = controller.prefs().backgroundRing();
        if (swBackgroundRing != null && swBackgroundRing.isChecked() != ring) {
            bindingRing = true;
            swBackgroundRing.setChecked(ring);
            bindingRing = false;
        }
    }

    /** 当前值文本变化时轻淡入 + 4dp 上滑（仅变化时；尊重动画开关）。 */
    private String setValueWithAnim(TextView tv, String value, String last) {
        if (tv == null) return last;
        String next = value == null ? "" : value;
        if (next.equals(last)) return last;
        final boolean animate = last != null && entered && isAdded()
                && getContext() != null && Motion.animationsEnabled(requireContext());
        tv.setText(next);
        if (animate) {
            tv.animate().cancel();
            float density = getResources().getDisplayMetrics().density;
            tv.setAlpha(0f);
            tv.setTranslationY(4f * density);
            tv.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(220L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        } else {
            tv.setAlpha(1f);
            tv.setTranslationY(0f);
        }
        return next;
    }

    private static final class BadgeBreath {
        final View view;
        final GlassBadgeDrawable drawable;
        final float phase;
        final float periodS;

        BadgeBreath(View view, GlassBadgeDrawable drawable, float phase, float periodS) {
            this.view = view;
            this.drawable = drawable;
            this.phase = phase;
            this.periodS = periodS;
        }
    }

    // ---------------- 导出 ----------------

    private void startExport() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, BackupFiles.defaultExportName(LocalDate.now()));
        try {
            startActivityForResult(intent, REQ_EXPORT);
        } catch (RuntimeException e) {
            feedback(getString(R.string.backup_export_failed, messageOf(e)));
        }
    }

    private void doExport(final Uri uri) {
        final Context ctx = requireContext().getApplicationContext();
        controller.exportStateJson(new AppController.StateCallback() {
            @Override
            public void onReady(final String json) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            BackupFiles.writeText(ctx, uri, json);
                            postResult(getString(R.string.backup_export_done));
                        } catch (IOException e) {
                            postResult(getString(R.string.backup_export_failed, messageOf(e)));
                        }
                    }
                }).start();
            }

            @Override
            public void onError(String message) {
                feedback(getString(R.string.backup_export_failed, message == null ? "" : message));
            }
        });
    }

    // ---------------- 导入 ----------------

    private void startImportPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{ "application/json", "text/plain", "application/octet-stream" });
        try {
            startActivityForResult(intent, REQ_IMPORT);
        } catch (RuntimeException e) {
            feedback(getString(R.string.backup_import_failed, messageOf(e)));
        }
    }

    private void confirmImport(final Uri uri) {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.backup_import_title)
                .setMessage(R.string.backup_import_message)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.backup_import_confirm, (dialog, which) -> readAndImport(uri))
                .show();
    }

    private void readAndImport(final Uri uri) {
        final Context ctx = requireContext().getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String text;
                try {
                    text = BackupFiles.readText(ctx, uri);
                } catch (IOException e) {
                    postResult(getString(R.string.backup_read_failed, messageOf(e)));
                    return;
                }
                Activity activity = getActivity();
                if (activity == null) return;
                activity.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!isAdded() || controller == null) return;
                        controller.importStateJson(text, new AppController.DoneCallback() {
                            @Override
                            public void onDone(boolean ok, String message) {
                                feedback(message);
                            }
                        });
                    }
                });
            }
        }).start();
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == REQ_EXPORT) {
            doExport(data.getData());
        } else if (requestCode == REQ_IMPORT) {
            confirmImport(data.getData());
        }
    }

    private static String messageOf(Throwable e) {
        if (e == null) return "";
        return e.getMessage() == null ? e.toString() : e.getMessage();
    }

    /** 后台线程把结果投递回主线程显示（Fragment 已分离则忽略） */
    private void postResult(final String message) {
        Activity activity = getActivity();
        if (activity == null) return;
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (!isAdded()) return;
                feedback(message);
            }
        });
    }

    private void feedback(String message) {
        if (message == null || message.isEmpty()) return;
        Ui.show(getView(), message);
    }
}
