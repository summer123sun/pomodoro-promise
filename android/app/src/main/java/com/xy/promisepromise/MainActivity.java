// Lucian UX/UI Prompt #039 Sliding pill tabs · MIT License · https://lucianlabs.dev/uxui-prompt/#039
// Lucian UX/UI Prompt #041 Notched bottom tab bar · MIT License · https://lucianlabs.dev/uxui-prompt/#041
package com.xy.promisepromise;

import android.Manifest;
import android.animation.ValueAnimator;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.navigation.NavigationBarView;
import com.xy.promisepromise.account.ProfileStore;
import com.xy.promisepromise.ui.AboutFragment;
import com.xy.promisepromise.ui.AccountFragment;
import com.xy.promisepromise.ui.AppController;
import com.xy.promisepromise.ui.ListFragment;
import com.xy.promisepromise.ui.Motion;
import com.xy.promisepromise.ui.NavIndicatorDrawable;
import com.xy.promisepromise.ui.OnboardingActivity;
import com.xy.promisepromise.ui.ReviewFragment;
import com.xy.promisepromise.ui.SettingsFragment;
import com.xy.promisepromise.ui.SyncSettingsFragment;
import com.xy.promisepromise.ui.TimerSettingsFragment;
import com.xy.promisepromise.ui.TodayFragment;

/**
 * 应用入口：单 Activity + 底部四个 Tab（清单 / 计时 / 回顾 / 设置；清单为默认页，PLAN-9 §4 / SPEC §20.5）。
 * 持有全局 AppController（状态仓库 + 本地账号 + 后台线程 + 计时轮询）。
 * 首次启动先进入引导页；通知权限延后到首次开始计时前再申请。
 *
 * PLAN-8（SPEC §20.2）：底部导航改为悬浮玻璃胶囊底栏（nav_shell）+ 透明 BottomNavigationView（nav）
 * + 自绘滑动选中指示器（nav_indicator）；系统栏 inset 分别作用于 root 的左右 / 上 padding、
 * container 的底部 padding 与 nav_shell 的底部 margin。
 */
public class MainActivity extends AppCompatActivity {

    private static final int REQ_NOTIFICATIONS = 1001;
    /** PLAN-12 F1：任务详情页「开始专注 / 回到计时」返回主界面时切到计时 Tab */
    public static final String EXTRA_SELECT_TAB = "select_tab";
    public static final String TAB_TODAY = "nav_today";
    /** 底栏 Tab 顺序（与 menu_bottom_nav 一致：清单第一 / 计时 / 回顾 / 设置；指示器按此计算位置） */
    private static final int[] TAB_IDS = {
            R.id.nav_list, R.id.nav_today, R.id.nav_review, R.id.nav_settings
    };
    /** 页面容器底部为悬浮底栏预留的高度（dp） */
    private static final int NAV_CLEARANCE_DP = 104;
    /** 底栏距屏幕底的最小间距（dp） */
    private static final int NAV_BOTTOM_MARGIN_DP = 14;

    /** 底栏 item 修补（SPEC §15.6 触控目标 / §20.2 悬浮胶囊）：图标区顶部内缩（dp） */
    private static final int NAV_ITEM_PADDING_TOP_DP = 8;
    /** 底栏 item 底部内缩（dp；Material 标签组另有 4dp 内边距，合计底部约 8dp） */
    private static final int NAV_ITEM_PADDING_BOTTOM_DP = 6;
    /** 底栏 item 最小高度（dp；SPEC §15.6 要求 ≥ 48dp，实际撑满 64dp 内高） */
    private static final int NAV_ITEM_MIN_HEIGHT_DP = 48;

    /** PLAN-18 §4 L3：底栏整体极缓浮动 ±1.5dp / 5.2s */
    private static final float NAV_FLOAT_AMP_DP = 1.5f;
    private static final float NAV_FLOAT_PERIOD_S = 5.2f;
    /** PLAN-18 §4 L3：导航项按压缩放 / 选中图标上抬 */
    private static final float NAV_PRESS_SCALE = 0.90f;
    private static final float NAV_SELECT_LIFT_DP = 2f;
    /** PLAN-19 §4.4：选中态圆形玻璃珠直径（不再是超宽胶囊） */
    private static final float NAV_BEAD_SIZE_DP = 40f;

    /** 选中图标待机动效：摆动角度（度）与周期（ms），只作用 rotation / rotationX / rotationY */
    private static final float NAV_IDLE_LEAF_DEG = 6f;          // 清单（叶）：左右摆动
    private static final long NAV_IDLE_LEAF_MS = 3400L;
    private static final float NAV_IDLE_TOMATO_DEG = 4f;        // 计时（番茄）：3D 呼吸
    private static final long NAV_IDLE_TOMATO_MS = 2200L;
    private static final float NAV_IDLE_BUTTERFLY_DEG = 8f;     // 回顾（蝴蝶）：振翅
    private static final long NAV_IDLE_BUTTERFLY_MS = 2800L;
    private static final float NAV_IDLE_FLOWER_DEG = 10f;       // 设置（花）：极缓往复
    private static final long NAV_IDLE_FLOWER_MS = 6000L;

    private AppController controller;
    private boolean notificationRequested;

    private View containerView;
    private View navShell;
    private View navIndicator;
    private BottomNavigationView nav;
    private int currentItemId = R.id.nav_list;

    /** PLAN-19 §4.4：底栏改为「无框独立导航栏」（不再有整条大玻璃框），
     *  只保留跟随选中项的圆形玻璃珠指示器 + 4 个导航项缓存。 */
    private NavIndicatorDrawable navIndicatorDrawable;
    private final View[] navItemViews = new View[TAB_IDS.length];
    private final View[] navIconViews = new View[TAB_IDS.length];
    private ValueAnimator navFloatAnim;
    private long navFloatBaseMs;

    /** 选中图标的待机动效（只动 rotation 类属性，不碰 scale 与上抬占用的 translationY） */
    private ValueAnimator navIdleAnim;
    private int navIdleIndex = -1;
    private float navIdleAmpDeg;
    /** 复用同一个更新监听器，切 Tab 时不新建对象 */
    private final ValueAnimator.AnimatorUpdateListener navIdleListener =
            new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    applyNavIdleFrame((Float) animation.getAnimatedValue());
                }
            };

    // lucian #039 / #041：底栏选中胶囊的弹簧物理状态（x / v / target 均为 px，中心坐标）
    private float indicatorX;
    private float indicatorV;
    private float indicatorTarget;
    private int indicatorWidth;
    private int indicatorHeight;
    /** 选中态玻璃珠中心 Y（相对 nav_shell 坐标） */
    private float indicatorTargetY;
    /** 4 个导航图标中心（相对 nav_shell 坐标）：[i*2]=X，[i*2+1]=Y */
    private final float[] navIconCenters = new float[8];
    private boolean indicatorAnimating;
    private boolean indicatorPositioned;
    private final Choreographer.FrameCallback indicatorFrame = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            stepIndicator();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState == null) {
            ProfileStore profiles = new ProfileStore(this);
            if (!profiles.load().onboarded) {
                startActivity(new Intent(this, OnboardingActivity.class));
                finish();
                return;
            }
        }
        setContentView(R.layout.activity_main);
        controller = new AppController(this);
        applySystemBarAppearance();

        final View root = findViewById(R.id.root);
        containerView = findViewById(R.id.container);
        navShell = findViewById(R.id.nav_shell);
        navIndicator = findViewById(R.id.nav_indicator);
        nav = findViewById(R.id.nav);
        // PLAN-19 §4.4：去掉整条大玻璃 Dock（用户反馈「导航栏在一个方框上面，不要方框」）。
        // nav_shell 只作为定位容器，背景透明；选中态由圆形玻璃珠指示器承担。
        navShell.setBackground(null);
        navShell.setElevation(0f);
        navIndicatorDrawable = new NavIndicatorDrawable(this);
        navIndicator.setBackground(navIndicatorDrawable);
        applyIndicatorSize();
        // 底栏已由 nav_shell 的底部 margin 避开系统导航条；屏蔽 BottomNavigationView 自带的
        // window inset 监听器，否则它会再给 nav 加底部 inset padding（约 24dp），把内容区压成 40dp
        ViewCompat.setOnApplyWindowInsetsListener(nav, new androidx.core.view.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsetsCompat onApplyWindowInsets(View view, WindowInsetsCompat insets) {
                return insets;
            }
        });
        // 首帧布局前就把 Material 内部菜单视图与 item 撑满 nav 内高（幂等，首帧即生效）
        applyNavItemLayout();
        applyNavSelection(currentItemId, false);
        applyTopInset(root);

        nav.setOnItemSelectedListener(new NavigationBarView.OnItemSelectedListener() {
            @Override
            public boolean onNavigationItemSelected(@NonNull MenuItem item) {
                currentItemId = item.getItemId();
                applyNavItemLayout();
                applyNavSelection(currentItemId, true);
                updateNavIdle(currentItemId);
                showTab(currentItemId);
                animateIndicator(currentItemId, true);
                return true;
            }
        });
        // 窗口尺寸变化（如旋转）时重新定位指示器（不带动画）
        nav.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if ((right - left) != (oldRight - oldLeft)
                        || (bottom - top) != (oldBottom - oldTop)) {
                    applyNavItemLayout();
                    animateIndicator(currentItemId, false);
                }
            }
        });

        if (savedInstanceState == null) {
            currentItemId = R.id.nav_list;
            showTab(currentItemId);
        } else {
            currentItemId = nav.getSelectedItemId();
        }
        // PLAN-12 F1：从任务详情页带 extra 返回时切到指定 Tab（冷启动 / 重建同样处理）
        handleSelectTabIntent(getIntent());
        // 首次布局完成后定位指示器（不带动画）
        nav.post(new Runnable() {
            @Override
            public void run() {
                applyNavItemLayout();
                applyNavSelection(currentItemId, false);
                animateIndicator(currentItemId, false);
            }
        });
    }

    @Override
    protected void onRestoreInstanceState(@NonNull Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        // 旋转 / 进程重建后：视图状态恢复完成时同步当前 Tab 与指示器位置
        if (nav != null) {
            currentItemId = nav.getSelectedItemId();
            nav.post(new Runnable() {
                @Override
                public void run() {
                    applyNavItemLayout();
                    applyNavSelection(currentItemId, false);
                    animateIndicator(currentItemId, false);
                }
            });
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleSelectTabIntent(intent);
    }

    /** 处理「切到指定 Tab」extra（当前仅 TaskDetailActivity 开始专注 / 回到计时使用）。 */
    private void handleSelectTabIntent(Intent intent) {
        if (intent == null) return;
        String tab = intent.getStringExtra(EXTRA_SELECT_TAB);
        if (tab == null) return;
        intent.removeExtra(EXTRA_SELECT_TAB);
        if (TAB_TODAY.equals(tab) && nav != null) {
            if (nav.getSelectedItemId() != R.id.nav_today) {
                nav.setSelectedItemId(R.id.nav_today);
            } else {
                currentItemId = R.id.nav_today;
                showTab(R.id.nav_today);
                animateIndicator(R.id.nav_today, true);
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        applySystemBarAppearance();
        if (controller != null) {
            controller.resume();
            controller.refresh();
        }
        // 待机微动效：恢复可见后若处于停止态则重新接管
        if (navIdleAnim == null) updateNavIdle(currentItemId);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (controller != null) {
            controller.pause();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (navIndicatorDrawable != null) navIndicatorDrawable.setVisible(true, false);
        startNavFloat();
        updateNavIdle(currentItemId);
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopNavFloat();
        stopNavIdle();
        if (navIndicatorDrawable != null) navIndicatorDrawable.setVisible(false, false);
    }

    /**
     * 通知权限在用户首次开始番茄钟 / 事务钟前再请求（后台响铃需要常驻通知，Android 13+ 必须显式申请），
     * 避免冷启动即弹窗；用户拒绝时仍可前台计时。
     */
    public void ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return;
        if (notificationRequested) return;
        notificationRequested = true;
        requestPermissions(new String[]{ Manifest.permission.POST_NOTIFICATIONS }, REQ_NOTIFICATIONS);
    }

    /**
     * 全面屏（targetSdk 35+ 强制 edge-to-edge）下避开系统栏与挖孔：
     * root 的左右 / 上 padding 用系统栏 + 挖孔 inset；
     * container 的底部 padding 与 nav_shell 的底部 margin 叠加系统底部 inset，避免悬浮底栏压到手势条。
     */
    private void applyTopInset(View root) {
        ViewCompat.setOnApplyWindowInsetsListener(root, new androidx.core.view.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsetsCompat onApplyWindowInsets(View view, WindowInsetsCompat insets) {
                Insets bars = insets.getInsets(
                        WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, 0);
                if (containerView != null) {
                    containerView.setPadding(containerView.getPaddingLeft(), containerView.getPaddingTop(),
                            containerView.getPaddingRight(), dp(NAV_CLEARANCE_DP) + bars.bottom);
                }
                if (navShell != null) {
                    ViewGroup.LayoutParams raw = navShell.getLayoutParams();
                    if (raw instanceof ViewGroup.MarginLayoutParams) {
                        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) raw;
                        int bottom = dp(NAV_BOTTOM_MARGIN_DP) + bars.bottom;
                        if (lp.bottomMargin != bottom) {
                            lp.bottomMargin = bottom;
                            navShell.setLayoutParams(lp);
                        }
                    }
                }
                return insets;
            }
        });
    }

    /**
     * 状态栏 / 导航栏图标随主题反转（SPEC §15.3）：
     * 浅色主题用深色图标，深色主题用浅色图标，两套都必须正确。
     */
    private void applySystemBarAppearance() {
        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        WindowInsetsControllerCompat bars =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(!night);
        bars.setAppearanceLightNavigationBars(!night);
    }

    /** 打开「关于」页 */
    public void showAbout() {
        openSubPage(new AboutFragment(), "about");
    }

    /** 打开「本地账号」页 */
    public void showAccount() {
        openSubPage(new AccountFragment(), "account");
    }

    /** 打开「局域网同步」子页 */
    public void showSyncSettings() {
        openSubPage(new SyncSettingsFragment(), "sync");
    }

    /** 打开「计时设置」子页 */
    public void showTimerSettings() {
        openSubPage(new TimerSettingsFragment(), "timer");
    }

    /** 子页统一入返回栈（返回键 / 返回按钮回到设置页） */
    private void openSubPage(Fragment fragment, String tag) {
        FragmentTransaction tx = getSupportFragmentManager().beginTransaction();
        if (Motion.animationsEnabled(this)) {
            tx.setCustomAnimations(R.anim.fade_in, R.anim.fade_out);
        }
        tx.replace(R.id.container, fragment).addToBackStack(tag).commit();
    }

    /** 供各 Fragment 取得全局控制器 */
    public AppController controller() {
        return controller;
    }

    /** 供空状态的主行动按钮跳转 Tab（SPEC §15.4） */
    public void selectTab(int itemId) {
        applyNavItemLayout();
        BottomNavigationView nav = findViewById(R.id.nav);
        if (nav != null && nav.getSelectedItemId() != itemId) {
            nav.setSelectedItemId(itemId);
            return;
        }
        currentItemId = itemId;
        showTab(itemId);
    }

    /**
     * 修补底栏 item 高度，使其撑满 nav 的 64dp 内高（视为胶囊内整块可点区域）：
     * BottomNavigationView 自带的 window inset 监听器会给 nav 追加底部 inset padding（本机 24dp），
     * 把内容区压到约 40dp、item 贴顶（< SPEC §15.6 的 48dp 触控目标，点胶囊下半部不触发切页）。
     * 这里：1) 清掉 nav 的 inset padding；2) 把 menuView（nav 的唯一子 View）设为 MATCH_PARENT；
     * 3) 给 4 个 item 设 MATCH_PARENT 高度 + 最小 48dp + 上下内缩（图标 8dp，底部 6dp），
     * 让 BottomNavigationMenuView 按整高测量 / 布局每个 item，22dp 图标与 10sp 标签在胶囊内垂直居中。
     * 幂等，可在首帧布局前 / 布局 / 选中 / 恢复后重复调用。
     */
    private void applyNavItemLayout() {
        if (nav == null) return;
        // 清掉 BottomNavigationView 自动加的 window inset padding（见 onCreate 说明）
        if (nav.getPaddingLeft() != 0 || nav.getPaddingTop() != 0
                || nav.getPaddingRight() != 0 || nav.getPaddingBottom() != 0) {
            nav.setPadding(0, 0, 0, 0);
        }
        View menuView = nav.getChildCount() > 0 ? nav.getChildAt(0) : null;
        if (menuView != null) {
            ViewGroup.LayoutParams mlp = menuView.getLayoutParams();
            if (mlp != null && mlp.height != ViewGroup.LayoutParams.MATCH_PARENT) {
                mlp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                menuView.setLayoutParams(mlp);
            }
        }
        int iconPadding = dp(NAV_ITEM_PADDING_TOP_DP);
        int itemPaddingBottom = dp(NAV_ITEM_PADDING_BOTTOM_DP);
        if (nav.getItemPaddingTop() != iconPadding) {
            nav.setItemPaddingTop(iconPadding);
        }
        if (nav.getItemPaddingBottom() != itemPaddingBottom) {
            nav.setItemPaddingBottom(itemPaddingBottom);
        }
        int minHeight = dp(NAV_ITEM_MIN_HEIGHT_DP);
        for (int id : TAB_IDS) {
            View item = nav.findViewById(id);
            if (item == null) continue;
            ViewGroup.LayoutParams lp = item.getLayoutParams();
            if (lp != null && lp.height != ViewGroup.LayoutParams.MATCH_PARENT) {
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                item.setLayoutParams(lp);
            }
            if (item.getMinimumHeight() != minHeight) {
                item.setMinimumHeight(minHeight);
            }
            if (item.getPaddingTop() != 0 || item.getPaddingBottom() != itemPaddingBottom) {
                item.setPadding(item.getPaddingLeft(), 0, item.getPaddingRight(), itemPaddingBottom);
            }
        }
        bindNavItems();
    }

    /** PLAN-18 §4 L3：绑定 4 个导航项——按压 0.90 + 弹簧回弹（OnTouchListener 返回 false 不拦截点击）。 */
    private void bindNavItems() {
        if (nav == null) return;
        for (int i = 0; i < TAB_IDS.length; i++) {
            if (navItemViews[i] != null) continue;
            View item = nav.findViewById(TAB_IDS[i]);
            if (item == null) continue;
            navItemViews[i] = item;
            navIconViews[i] = findIconView(item);
            item.setOnTouchListener(new View.OnTouchListener() {
                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    int action = event.getActionMasked();
                    if (action == MotionEvent.ACTION_DOWN) {
                        if (v.isEnabled() && Motion.animationsEnabled(v.getContext())) {
                            v.animate().cancel();
                            v.animate().scaleX(NAV_PRESS_SCALE).scaleY(NAV_PRESS_SCALE)
                                    .setDuration(110L)
                                    .setInterpolator(new DecelerateInterpolator())
                                    .start();
                        }
                    } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        if (Motion.animationsEnabled(v.getContext())) {
                            v.animate().cancel();
                            v.animate().scaleX(1f).scaleY(1f)
                                    .setDuration(400L)
                                    .setInterpolator(Motion.springInterpolator())
                                    .start();
                        } else {
                            v.setScaleX(1f);
                            v.setScaleY(1f);
                        }
                    }
                    return false;
                }
            });
        }
    }

    /** 递归取导航项内图标 ImageView（Material NavigationBarItemView 内部结构）；找不到时返回 null。 */
    private View findIconView(View item) {
        if (item instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) item;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child instanceof ImageView) return child;
                View nested = findIconView(child);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    /** 选中项图标上抬 2dp + 弹簧过冲 + 轻缩放回弹（Q 弹）；未选中回落；尊重动画开关。 */
    private void applyNavSelection(int itemId, boolean animate) {
        if (nav == null) return;
        boolean motion = animate && Motion.animationsEnabled(this);
        float lift = NAV_SELECT_LIFT_DP * getResources().getDisplayMetrics().density;
        for (int i = 0; i < TAB_IDS.length; i++) {
            View icon = navIconViews[i];
            if (icon == null) continue;
            boolean selected = TAB_IDS[i] == itemId;
            icon.animate().cancel();
            if (selected) {
                if (motion) {
                    icon.setScaleX(0.86f);
                    icon.setScaleY(0.86f);
                    icon.animate().translationY(-lift).scaleX(1f).scaleY(1f)
                            .setDuration(440L)
                            .setInterpolator(Motion.springInterpolator())
                            .start();
                } else {
                    icon.setTranslationY(-lift);
                    icon.setScaleX(1f);
                    icon.setScaleY(1f);
                }
            } else {
                if (motion) {
                    icon.animate().translationY(0f).scaleX(1f).scaleY(1f)
                            .setDuration(320L)
                            .setInterpolator(Motion.springInterpolator())
                            .start();
                } else {
                    icon.setTranslationY(0f);
                    icon.setScaleX(1f);
                    icon.setScaleY(1f);
                }
            }
        }
    }

    /**
     * 选中图标待机动效（底栏「有生命感」）：只控制 rotation / rotationX / rotationY，
     * 与既有「上抬 2dp + scale 0.86→1 的 440ms spring」不抢属性：
     *   清单（叶）  ：rotationZ ±6°  / 3.4s —— 缓慢左右摆动
     *   计时（番茄）：rotationX ±4°  / 2.2s —— 3D 呼吸感（避开上抬占用的 translationY）
     *   回顾（蝴蝶）：rotationY ±8°  / 2.8s —— 振翅式倾摆
     *   设置（花）  ：rotationZ ±10° / 6.0s —— 极缓慢往复自转
     * 相位从 0 起（正弦零点），切 Tab 时旧图标立即归位、新图标从 0 接管，不跳变；
     * 系统「移除动画」开启时只保留静态终态（旋转归零）。
     */
    private void updateNavIdle(int itemId) {
        stopNavIdle();
        int index = tabIndex(itemId);
        if (index < 0 || index >= navIconViews.length) return;
        View icon = navIconViews[index];
        if (icon == null) return;
        if (!Motion.animationsEnabled(this)) return;
        long period;
        float amp;
        switch (index) {
            case 1:
                period = NAV_IDLE_TOMATO_MS;
                amp = NAV_IDLE_TOMATO_DEG;
                break;
            case 2:
                period = NAV_IDLE_BUTTERFLY_MS;
                amp = NAV_IDLE_BUTTERFLY_DEG;
                break;
            case 3:
                period = NAV_IDLE_FLOWER_MS;
                amp = NAV_IDLE_FLOWER_DEG;
                break;
            default:
                period = NAV_IDLE_LEAF_MS;
                amp = NAV_IDLE_LEAF_DEG;
                break;
        }
        icon.setCameraDistance(8000f * getResources().getDisplayMetrics().density);
        navIdleIndex = index;
        navIdleAmpDeg = amp;
        navIdleAnim = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2.0));
        navIdleAnim.setDuration(period);
        navIdleAnim.setRepeatCount(ValueAnimator.INFINITE);
        navIdleAnim.setInterpolator(new LinearInterpolator());
        navIdleAnim.addUpdateListener(navIdleListener);
        navIdleAnim.start();
    }

    /** 待机动效每帧：正弦摆动（起点为 0），只改旋转类属性，不做对象分配。 */
    private void applyNavIdleFrame(float phase) {
        int index = navIdleIndex;
        if (index < 0 || index >= navIconViews.length) return;
        View icon = navIconViews[index];
        if (icon == null) return;
        float deg = (float) Math.sin(phase) * navIdleAmpDeg;
        if (index == 1) {
            icon.setRotationX(deg);   // 番茄：3D 呼吸
        } else if (index == 2) {
            icon.setRotationY(deg);   // 蝴蝶：振翅
        } else {
            icon.setRotation(deg);    // 叶 / 花：平面摆动
        }
    }

    /** 停止待机动效并让全部图标的旋转类属性归零（切 Tab 时旧选中图标立刻回正）。 */
    private void stopNavIdle() {
        if (navIdleAnim != null) {
            navIdleAnim.removeAllUpdateListeners();
            navIdleAnim.cancel();
            navIdleAnim = null;
        }
        navIdleIndex = -1;
        resetNavIdleTransforms();
    }

    /** 归零所有图标的 rotation / rotationX / rotationY（待机归位用）。 */
    private void resetNavIdleTransforms() {
        for (View icon : navIconViews) {
            if (icon == null) continue;
            icon.setRotation(0f);
            icon.setRotationX(0f);
            icon.setRotationY(0f);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int tabIndex(int itemId) {
        for (int i = 0; i < TAB_IDS.length; i++) {
            if (TAB_IDS[i] == itemId) return i;
        }
        return 0;
    }

    /**
     * 定位 / 滑动底部导航选中指示器（lucian #039 / #041 移植；PLAN-8 §10 / SPEC §20.4）：
     * #039：胶囊宽度 = itemWidth - 12dp，中心对齐选中项（target = itemWidth * index + itemWidth / 2），
     *       translationX = x - width / 2；滑动中轻微 stretch（scaleX 1 → 1.08 → 1）。
     * #041：每帧弹簧物理 a = (target - x) * 0.16 - v * 0.42; v += a; x += v;
     *       |target - x| <= 0.3 且 |v| <= 0.3 时吸附到 target 并结束。
     * 首次布局 / 尺寸变化 / 系统关闭动画时直接落位。
     */
    private void animateIndicator(final int itemId, final boolean animate) {
        if (nav == null || navIndicator == null) return;
        if (nav.getWidth() <= 0) {
            nav.post(new Runnable() {
                @Override
                public void run() {
                    animateIndicator(itemId, false);
                }
            });
            return;
        }
        float itemWidth = nav.getWidth() / (float) TAB_IDS.length;
        applyIndicatorSize();
        computeNavIconCenters();
        int index = tabIndex(itemId);
        float targetCenter = (index >= 0 && index < navIconCenters.length)
                ? navIconCenters[index * 2]
                : index * itemWidth + itemWidth / 2f;
        indicatorTarget = targetCenter;
        boolean motion = animate && indicatorPositioned && Motion.animationsEnabled(this);
        if (motion && navIndicatorDrawable != null) {
            // PLAN-18 §4 L3：切换时滑块 burst（液滴涟漪 / 光晕 + 内部 scaleY 轻挤压）
            navIndicatorDrawable.burst(targetCenter >= indicatorX ? 1 : -1);
        }
        if (!animate || !indicatorPositioned || !Motion.animationsEnabled(this)) {
            Choreographer.getInstance().removeFrameCallback(indicatorFrame);
            indicatorAnimating = false;
            indicatorV = 0f;
            indicatorX = targetCenter;
            indicatorPositioned = true;
            applyIndicator(itemWidth);
            return;
        }
        if (!indicatorAnimating) {
            indicatorAnimating = true;
            Choreographer.getInstance().postFrameCallback(indicatorFrame);
        }
    }

    /** #041 弹簧物理：每帧更新 x / v，未静止则继续下一帧（|target - x| > 0.3 或 |v| > 0.3）。 */
    private void stepIndicator() {
        if (nav == null || navIndicator == null || nav.getWidth() <= 0) {
            indicatorAnimating = false;
            return;
        }
        float itemWidth = nav.getWidth() / (float) TAB_IDS.length;
        float a = (indicatorTarget - indicatorX) * 0.16f - indicatorV * 0.42f;
        indicatorV += a;
        indicatorX += indicatorV;
        if (Math.abs(indicatorTarget - indicatorX) <= 0.3f && Math.abs(indicatorV) <= 0.3f) {
            indicatorX = indicatorTarget;
            indicatorV = 0f;
            indicatorAnimating = false;
            applyIndicator(itemWidth);
            return;
        }
        applyIndicator(itemWidth);
        Choreographer.getInstance().postFrameCallback(indicatorFrame);
    }

    /** 把弹簧状态落到指示器：translationX = 中心 - 宽 / 2；离目标越远略微拉宽（最多 1.08）。 */
    private void applyIndicator(float itemWidth) {
        if (navIndicator == null) return;
        int padLeft = navShell != null ? navShell.getPaddingLeft() : 0;
        int padTop = navShell != null ? navShell.getPaddingTop() : 0;
        navIndicator.setTranslationX(indicatorX - padLeft - indicatorWidth / 2f);
        navIndicator.setTranslationY(indicatorTargetY - padTop - indicatorHeight / 2f);
        if (itemWidth <= 0f || !Motion.animationsEnabled(this)) {
            navIndicator.setScaleX(1f);
            navIndicator.setScaleY(1f);
            return;
        }
        float stretch = Math.min(0.05f, Math.abs(indicatorTarget - indicatorX) / itemWidth * 0.4f);
        navIndicator.setScaleX(1f + stretch);
        navIndicator.setScaleY(1f - stretch * 0.6f);
    }

    /** PLAN-19 §4.4：玻璃珠固定为正圆（直径 NAV_BEAD_SIZE_DP）。 */
    private void applyIndicatorSize() {
        if (navIndicator == null) return;
        int size = dp(Math.round(NAV_BEAD_SIZE_DP));
        ViewGroup.LayoutParams lp = navIndicator.getLayoutParams();
        if (lp.width != size || lp.height != size) {
            lp.width = size;
            lp.height = size;
            navIndicator.setLayoutParams(lp);
        }
        indicatorWidth = size;
        indicatorHeight = size;
    }

    /** PLAN-19 §4.4：实测 4 个导航图标中心（相对 nav_shell 坐标），供玻璃珠对齐。 */
    private void computeNavIconCenters() {
        if (nav == null || navShell == null) return;
        int[] iconLoc = new int[2];
        int[] shellLoc = new int[2];
        navShell.getLocationInWindow(shellLoc);
        boolean measured = false;
        for (int i = 0; i < navIconViews.length; i++) {
            View icon = navIconViews[i];
            if (icon == null || icon.getWidth() <= 0) continue;
            icon.getLocationInWindow(iconLoc);
            navIconCenters[i * 2] = iconLoc[0] - shellLoc[0] + icon.getWidth() / 2f;
            navIconCenters[i * 2 + 1] = iconLoc[1] - shellLoc[1] + icon.getHeight() / 2f;
            measured = true;
        }
        if (!measured) return;
        indicatorTargetY = navIconCenters[1];
    }

    /** 底栏整体极缓浮动 ±1.5dp / 5.2s（只动 translationY，不改 layout margin / 高度与 inset 适配）。 */
    private void startNavFloat() {
        if (navShell == null) return;
        if (!Motion.animationsEnabled(this)) {
            navShell.setTranslationY(0f);
            return;
        }
        if (navFloatAnim != null) return;
        navFloatBaseMs = SystemClock.uptimeMillis();
        final float amp = NAV_FLOAT_AMP_DP * getResources().getDisplayMetrics().density;
        navFloatAnim = ValueAnimator.ofFloat(0f, 1f);
        navFloatAnim.setDuration(1000L);
        navFloatAnim.setRepeatCount(ValueAnimator.INFINITE);
        navFloatAnim.setInterpolator(new LinearInterpolator());
        navFloatAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = (SystemClock.uptimeMillis() - navFloatBaseMs) / 1000f;
                if (navShell != null) {
                    navShell.setTranslationY((float) Math.sin(2.0 * Math.PI * t / NAV_FLOAT_PERIOD_S) * amp);
                }
            }
        });
        navFloatAnim.start();
    }

    private void stopNavFloat() {
        if (navFloatAnim != null) {
            navFloatAnim.cancel();
            navFloatAnim = null;
        }
        if (navShell != null) navShell.setTranslationY(0f);
    }

    @Override
    protected void onDestroy() {
        Choreographer.getInstance().removeFrameCallback(indicatorFrame);
        indicatorAnimating = false;
        stopNavFloat();
        stopNavIdle();
        if (navIndicatorDrawable != null) navIndicatorDrawable.stop();
        super.onDestroy();
    }

    private void showTab(int itemId) {
        // 切 Tab 时清掉设置子页的返回栈，避免返回键在子页与 Tab 之间来回跳
        FragmentManager fm = getSupportFragmentManager();
        if (fm.getBackStackEntryCount() > 0) {
            fm.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
        }
        Fragment fragment;
        if (itemId == R.id.nav_list) {
            fragment = new ListFragment();
        } else if (itemId == R.id.nav_review) {
            fragment = new ReviewFragment();
        } else if (itemId == R.id.nav_settings) {
            fragment = new SettingsFragment();
        } else {
            fragment = new TodayFragment();
        }
        FragmentTransaction tx = fm.beginTransaction();
        // 页面切换淡入 120ms（SPEC §15.5）；系统关闭动画时一律不播
        if (Motion.animationsEnabled(this)) {
            tx.setCustomAnimations(R.anim.fade_in, R.anim.fade_out);
        }
        tx.replace(R.id.container, fragment).commit();
    }
}
