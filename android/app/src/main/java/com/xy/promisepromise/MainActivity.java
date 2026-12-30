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
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.time.LocalDate;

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
import com.xy.promisepromise.ui.AiSettingsFragment;
import com.xy.promisepromise.ui.AppController;
import com.xy.promisepromise.ui.ListFragment;
import com.xy.promisepromise.ui.Motion;
import com.xy.promisepromise.ui.ActiveIndicatorDrawable;
import com.xy.promisepromise.ui.NavBlurBackdropView;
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
 * 本轮改造 §C：底部导航图标条保持透明——玻璃胶囊（ui/NavCapsuleDrawable）已整体下线，
 * nav_shell 与 nav 均无底色 / 无描边，图标与标签共用同一颜色 @color/ink（无 selector 状态差异，
 * 点击与选中都不变色）；选中态只由标签的极小上浮位移做非颜色提示。
 * 底栏区域另有一层毛玻璃（ui/NavFrostDrawable 挂在 nav_frost 上）：半透明浅色玻璃 + 细亮边 +
 * 顶部内高光 + 底部内阴影 + 柔和外落影 + 极细磨砂颗粒 + 左右边缘折射亮线；该层只作背景，不拦截触摸。
 * 系统栏 inset 只作用于 root 的左右 / 上 padding 与 nav_shell 的底部 margin；
 * container 不再预留底部 padding（那会截断页面背景并露出 root 平色带），底部空间改由四页滚动内容承担。
 */
public class MainActivity extends AppCompatActivity {

    private static final int REQ_NOTIFICATIONS = 1001;
    /** PLAN-12 F1：任务详情页「开始专注 / 回到计时」返回主界面时切到计时 Tab */
    public static final String EXTRA_SELECT_TAB = "select_tab";
    public static final String TAB_TODAY = "nav_today";
    /** 跨页传参：清单页点某一天 → 回顾页选中该日（回顾页 Fragment 每次切页都重建，靠这个持有者传过去）。 */
    private LocalDate pendingReviewDate;
    /** 底栏 Tab 顺序（与 menu_bottom_nav 一致：清单第一 / 计时 / 回顾 / 设置；指示器按此计算位置） */
    private static final int[] TAB_IDS = {
            R.id.nav_list, R.id.nav_today, R.id.nav_review, R.id.nav_settings
    };
    /** 底栏距屏幕底的最小间距（dp） */
    private static final int NAV_BOTTOM_MARGIN_DP = 14;

    /** 底栏 item 修补（SPEC §15.6 触控目标 / §20.2 悬浮胶囊）：图标区顶部内缩（dp） */
    private static final int NAV_ITEM_PADDING_TOP_DP = 12;
    /** 底栏 item 底部内缩（dp；Material 标签组另有 4dp 内边距） */
    private static final int NAV_ITEM_PADDING_BOTTOM_DP = 4;
    /** 图标与文字之间的目标间距（dp）：两者读作一个紧凑整体。 */
    private static final int NAV_LABEL_GAP_DP = 3;
    /** 底栏 item 最小高度（dp；SPEC §15.6 要求 ≥ 48dp，实际撑满 64dp 内高） */
    private static final int NAV_ITEM_MIN_HEIGHT_DP = 48;

    /** PLAN-18 §4 L3：底栏整体极缓浮动 ±1.5dp / 5.2s */
    private static final float NAV_FLOAT_AMP_DP = 1.5f;
    private static final float NAV_FLOAT_PERIOD_S = 5.2f;
    /** 导航项按压缩放（作用在图标上） */
    private static final float NAV_PRESS_SCALE = 0.90f;
    /** 选中项的极小上浮位移（dp）：唯一的非颜色选中提示 */
    private static final int NAV_SELECTED_LIFT_DP = 2;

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
    private View rootView;
    private View navShell;
    private ViewGroup navFrost;
    private BottomNavigationView nav;
    /** 底栏真模糊背板：抓取底栏正后方的页面内容并模糊，作为毛玻璃的真实底图。 */
    private NavBlurBackdropView navBlur;
    private int currentItemId = R.id.nav_list;

    /** 滚动回调：底栏模糊层跟随内容滚动更新（内部按 ≥90ms 节流）。 */
    private final ViewTreeObserver.OnScrollChangedListener navBlurScrollListener =
            new ViewTreeObserver.OnScrollChangedListener() {
                @Override
                public void onScrollChanged() {
                    if (navBlur != null) navBlur.requestRefresh();
                }
            };

    /** 全局布局回调：页面数据刷新导致重排后，底栏模糊层同步更新。 */
    private final ViewTreeObserver.OnGlobalLayoutListener navBlurLayoutListener =
            new ViewTreeObserver.OnGlobalLayoutListener() {
                @Override
                public void onGlobalLayout() {
                    if (navBlur != null) navBlur.requestRefresh();
                }
            };

    /** 本轮改造 §C：底栏为一条完全透明的裸图标条，这里只缓存 4 个导航项视图与各自的图标视图。 */
    private final View[] navItemViews = new View[TAB_IDS.length];
    private final View[] navIconViews = new View[TAB_IDS.length];
    /** 选中态指示器（自绘珊瑚色圆角方块，同时包住图标与文字）。 */
    private final ActiveIndicatorDrawable[] navIndicators = new ActiveIndicatorDrawable[TAB_IDS.length];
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
        rootView = root;
        containerView = findViewById(R.id.container);
        navShell = findViewById(R.id.nav_shell);
        nav = findViewById(R.id.nav);
        navFrost = findViewById(R.id.nav_frost);
        // 本轮改造 §C：底栏图标条本身保持透明——nav_shell 只作为定位容器（无背景、无描边、无 elevation），
        // 玻璃胶囊（ui/NavCapsuleDrawable）已整体下线，导航项也不再挂任何背景。
        navShell.setBackground(null);
        navShell.setElevation(0f);
        // 底栏真模糊：NavBlurBackdropView 抓取底栏正后方的一条页面内容并模糊，作为毛玻璃的真实底图，
        // 再由 NavFrostDrawable 叠上 tint、颗粒、亮边与落影，合成后是通透白玻璃而不是半透明灰板。
        // 它挂在 nav_frost 内（nav_frost 位于 nav_shell 内、BottomNavigationView 之下），
        // 模糊底图因此始终在导航图标之下；只画背景，不设 OnTouchListener、不设 clickable，
        // 导航点击与切换行为与本轮之前完全一致。
        navFrost.setBackground(null);
        navBlur = new NavBlurBackdropView(this);
        navBlur.setSourceView(containerView);
        navFrost.addView(navBlur, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        navFrost.setElevation(0f);
        // 底栏已由 nav_shell 的底部 margin 避开系统导航条；屏蔽 BottomNavigationView 自带的
        // window inset 监听器，否则它会再给 nav 加底部 inset padding（约 24dp），把内容区压成 40dp
        ViewCompat.setOnApplyWindowInsetsListener(nav, new androidx.core.view.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsetsCompat onApplyWindowInsets(View view, WindowInsetsCompat insets) {
                return insets;
            }
        });
        // 选中态改由自绘指示器承担（ui/ActiveIndicatorDrawable，珊瑚色圆角方块同时包住图标与文字）：
        // 关掉 Material 自带的那一枚（只包住图标），并把图标容器与标签之间的间距归零，
        // 让图标与文字贴成一个紧凑整体。
        nav.setItemActiveIndicatorEnabled(false);
        nav.setActiveIndicatorLabelPadding(0);
        // 首帧布局前就把 Material 内部菜单视图与 item 撑满 nav 内高（幂等，首帧即生效）
        applyNavItemLayout();
        applyNavSelection(currentItemId);
        applyTopInset(root);

        nav.setOnItemSelectedListener(new NavigationBarView.OnItemSelectedListener() {
            @Override
            public boolean onNavigationItemSelected(@NonNull MenuItem item) {
                currentItemId = item.getItemId();
                applyNavItemLayout();
                applyNavSelection(currentItemId);
                updateNavIdle(currentItemId);
                showTab(currentItemId);
                if (navBlur != null) navBlur.requestRefresh();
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
                    applyNavSelection(currentItemId);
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
        // 首次布局完成后同步胶囊形态（不带动画）
        nav.post(new Runnable() {
            @Override
            public void run() {
                applyNavItemLayout();
                applyNavSelection(currentItemId);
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
                    applyNavSelection(currentItemId);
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
        // 页面可见：恢复底栏抓取并补一次刷新
        if (navBlur != null) navBlur.setActive(true);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (controller != null) {
            controller.pause();
        }
        // 页面不可见：停止底栏抓取
        if (navBlur != null) navBlur.setActive(false);
    }

    @Override
    protected void onStart() {
        super.onStart();
        startNavFloat();
        updateNavIdle(currentItemId);
        // 注册底栏模糊的刷新源：滚动（节流 ≥90ms）与页面数据刷新导致的全局重排
        if (rootView != null && navBlur != null) {
            ViewTreeObserver vto = rootView.getViewTreeObserver();
            if (vto.isAlive()) {
                vto.addOnScrollChangedListener(navBlurScrollListener);
                vto.addOnGlobalLayoutListener(navBlurLayoutListener);
            }
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopNavFloat();
        stopNavIdle();
        if (rootView != null && navBlur != null) {
            ViewTreeObserver vto = rootView.getViewTreeObserver();
            if (vto.isAlive()) {
                vto.removeOnScrollChangedListener(navBlurScrollListener);
                vto.removeOnGlobalLayoutListener(navBlurLayoutListener);
            }
        }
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
                    // 本轮改造 §A1：容器不再预留底栏高度（那会截断页面背景、在底栏上方露出 root 平色带）；
                    // 底部空间由四页滚动内容的 nav_content_bottom 内边距承担，内容可滚到悬浮胶囊之下。
                    containerView.setPadding(containerView.getPaddingLeft(), containerView.getPaddingTop(),
                            containerView.getPaddingRight(), 0);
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

    /** 打开「AI 分析设置」子页（模型接口地址 / 模型名 / API Key 等设备级配置） */
    public void showAiSettings() {
        openSubPage(new AiSettingsFragment(), "ai");
    }

    /** 子页统一入返回栈（返回键 / 返回按钮回到设置页） */
    private void openSubPage(Fragment fragment, String tag) {
        FragmentTransaction tx = getSupportFragmentManager().beginTransaction();
        if (Motion.animationsEnabled(this)) {
            tx.setCustomAnimations(R.anim.fade_in, R.anim.fade_out);
        }
        tx.replace(R.id.container, fragment).addToBackStack(tag).commit();
    }

    /** 清单页日期条点某一天：把该日传给回顾页（下次进入回顾页时生效）。 */
    public void setPendingReviewDate(LocalDate date) {
        pendingReviewDate = date;
    }

    /** 取走待显示的回顾日期（只生效一次）。 */
    public LocalDate consumePendingReviewDate() {
        LocalDate date = pendingReviewDate;
        pendingReviewDate = null;
        return date;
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
            int index = tabIndex(id);
            if (index >= 0) {
                bindNavIndicator(index, item);
            }
        }
        bindNavItems();
        compactNavItems();
    }

    /**
     * 本轮改造 §C：绑定 4 个导航项——不挂任何背景（底栏整条透明，玻璃胶囊已下线），
     * 只缓存图标与标签视图。
     * 按压 0.90 + 弹簧回弹作用在图标上（OnTouchListener 返回 false 不拦截点击），
     * 按压不产生任何颜色变化（itemRippleColor 已设为透明）。
     */
    private void bindNavItems() {
        if (nav == null) return;
        for (int i = 0; i < TAB_IDS.length; i++) {
            if (navItemViews[i] != null) continue;
            View item = nav.findViewById(TAB_IDS[i]);
            if (item == null) continue;
            navItemViews[i] = item;
            navIconViews[i] = findIconView(item);
            final View icon = navIconViews[i];
            item.setOnTouchListener(new View.OnTouchListener() {
                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    int action = event.getActionMasked();
                    View target = icon != null ? icon : v;
                    if (action == MotionEvent.ACTION_DOWN) {
                        if (target.isEnabled() && Motion.animationsEnabled(target.getContext())) {
                            target.animate().cancel();
                            target.animate().scaleX(NAV_PRESS_SCALE).scaleY(NAV_PRESS_SCALE)
                                    .setDuration(110L)
                                    .setInterpolator(new DecelerateInterpolator())
                                    .start();
                        }
                    } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        if (Motion.animationsEnabled(target.getContext())) {
                            target.animate().cancel();
                            target.animate().scaleX(1f).scaleY(1f)
                                    .setDuration(400L)
                                    .setInterpolator(Motion.springInterpolator())
                                    .start();
                        } else {
                            target.setScaleX(1f);
                            target.setScaleY(1f);
                        }
                    }
                    return false;
                }
            });
        }
    }

    /**
     * 绑定选中态指示器：一枚珊瑚色圆角方块同时包住图标与文字，
     * 画在导航项背景层（图标与标签之下），位置按实际布局实时推算，
     * 选中态上浮时随之移动。
     */
    private void bindNavIndicator(int index, View item) {
        ActiveIndicatorDrawable indicator = navIndicators[index];
        if (indicator == null) {
            indicator = new ActiveIndicatorDrawable(this);
            navIndicators[index] = indicator;
        }
        View icon = navIconViews[index] != null ? navIconViews[index] : findIconView(item);
        indicator.bind(item, icon);
        if (item.getBackground() != indicator) {
            item.setBackground(indicator);
        }
    }

    /**
     * 紧凑化：把「图标 + 文字」拉成一个紧凑整体，并让四个导航项的图标基线一致。
     * Material 把图标锚在导航项顶部、标签锚在底部，两者之间留出大片空隙；
     * 这里按实际测量把标签上移到图标正下方，并抵消选中项图标自带的下移。
     */
    private void compactNavItems() {
        int count = navItemViews.length;
        boolean ready = true;
        int[] tops = new int[count];
        for (int i = 0; i < count; i++) {
            View item = navItemViews[i];
            View icon = navIconViews[i];
            int[] pos = new int[2];
            if (item == null || icon == null || icon.getHeight() <= 0 || !offsetIn(item, icon, pos)) {
                ready = false;
                break;
            }
            tops[i] = pos[1];
        }
        if (!ready) return;
        int baseline = tops[0];
        for (int i = 1; i < count; i++) {
            baseline = Math.min(baseline, tops[i]);
        }
        for (int i = 0; i < count; i++) {
            View item = navItemViews[i];
            View icon = navIconViews[i];
            if (item == null || icon == null) continue;
            ViewGroup container = icon.getParent() instanceof ViewGroup
                    ? (ViewGroup) icon.getParent() : null;
            if (container != null) {
                int[] pos = new int[2];
                if (offsetIn(item, icon, pos)) {
                    float next = container.getTranslationY() + (baseline - pos[1]);
                    if (Math.abs(next - container.getTranslationY()) > 0.5f) {
                        container.setTranslationY(next);
                    }
                }
            }
            compactNavLabels(item, icon);
        }
    }

    /**
     * 紧凑化单个导航项：把标签上移到图标正下方，两者之间的间距收敛到目标值。
     */
    private void compactNavLabels(View item, View icon) {
        View label = findVisibleLabel(item);
        if (label == null || icon == null) return;
        int[] iconPos = new int[2];
        int[] labelPos = new int[2];
        if (!offsetIn(item, icon, iconPos) || !offsetIn(item, label, labelPos)) return;
        if (icon.getHeight() <= 0 || label.getHeight() <= 0) return;
        float gap = labelPos[1] - (iconPos[1] + icon.getHeight());
        float target = dp(NAV_LABEL_GAP_DP);
        float delta = gap - target;
        // 标签所在分组自带固定高度，直接位移标签会被裁切，这里改为位移它的分组。
        View host = label.getParent() instanceof ViewGroup ? (View) label.getParent() : label;
        if (host == item) host = label;
        float next = host.getTranslationY() - delta;
        if (Math.abs(next - host.getTranslationY()) > 0.5f) {
            host.setTranslationY(next);
        }
    }

    /** 取导航项内当前可见的标签（Material 在小标签与大标签之间切换，取可见且有文字的那个）。 */
    private View findVisibleLabel(View item) {
        View found = null;
        if (item instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) item;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                View candidate = null;
                if (child instanceof TextView) {
                    TextView text = (TextView) child;
                    if (text.getVisibility() == View.VISIBLE && text.getText().length() > 0) {
                        candidate = text;
                    }
                }
                if (candidate == null) {
                    candidate = findVisibleLabel(child);
                }
                if (candidate instanceof TextView) {
                    TextView candidateText = (TextView) candidate;
                    if (found == null || candidateText.getTextSize() > ((TextView) found).getTextSize()) {
                        found = candidateText;
                    }
                }
            }
        }
        return found;
    }

    /** 取子视图相对祖先视图的左上角偏移（含各级 translation）。 */
    private static boolean offsetIn(View ancestor, View child, int[] out) {
        int x = 0;
        int y = 0;
        View current = child;
        while (current != null && current != ancestor) {
            x += current.getLeft() + Math.round(current.getTranslationX());
            y += current.getTop() + Math.round(current.getTranslationY());
            ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        if (current != ancestor) return false;
        out[0] = x;
        out[1] = y;
        return true;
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

    /**
     * 本轮改造 §C：选中态不做任何颜色变化（图标与标签共用 @color/ink，无 selector 状态差异），
     * 只给选中项一个极小的上浮位移作为非颜色提示：
     *   选中：整项（图标 + 标签）上浮 2dp；未选中：回到原位。
     * 位移作用在导航项本身，图标内部的按压缩放与待机动效（见 bindNavItems 与 updateNavIdle）不受影响。
     */
    private void applyNavSelection(int itemId) {
        if (nav == null) return;
        for (int i = 0; i < TAB_IDS.length; i++) {
            View item = navItemViews[i];
            if (item == null) continue;
            item.setTranslationY(TAB_IDS[i] == itemId ? -dp(NAV_SELECTED_LIFT_DP) : 0f);
            ActiveIndicatorDrawable indicator = navIndicators[i];
            if (indicator != null) {
                indicator.setSelected(TAB_IDS[i] == itemId);
                indicator.refresh();
            }
        }
        compactNavItems();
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
        stopNavFloat();
        stopNavIdle();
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
