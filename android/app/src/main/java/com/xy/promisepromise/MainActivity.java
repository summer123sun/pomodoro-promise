package com.xy.promisepromise;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;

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
import com.xy.promisepromise.ui.OnboardingActivity;
import com.xy.promisepromise.ui.ReviewFragment;
import com.xy.promisepromise.ui.SettingsFragment;
import com.xy.promisepromise.ui.SyncSettingsFragment;
import com.xy.promisepromise.ui.TimerSettingsFragment;
import com.xy.promisepromise.ui.TodayFragment;

/**
 * 应用入口：单 Activity + 底部四个 Tab（今日 / 清单 / 回顾 / 设置）。
 * 持有全局 AppController（状态仓库 + 本地账号 + 后台线程 + 计时轮询）。
 * 首次启动先进入引导页；通知权限延后到首次开始计时前再申请。
 */
public class MainActivity extends AppCompatActivity {

    private static final int REQ_NOTIFICATIONS = 1001;

    private AppController controller;
    private boolean notificationRequested;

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
        applyTopInset(findViewById(R.id.root));

        BottomNavigationView nav = findViewById(R.id.nav);
        nav.setOnItemSelectedListener(new NavigationBarView.OnItemSelectedListener() {
            @Override
            public boolean onNavigationItemSelected(@NonNull MenuItem item) {
                showTab(item.getItemId());
                return true;
            }
        });

        if (savedInstanceState == null) {
            showTab(R.id.nav_today);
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
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (controller != null) {
            controller.pause();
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
     * 状态栏 / 导航栏图标随主题反转（SPEC §15.3）：
     * 浅色主题用深色图标，深色主题用浅色图标，两套都必须正确。
     */
    /** 全面屏（targetSdk 35+ 强制 edge-to-edge）下让页头避开状态栏与挖孔 */
    private void applyTopInset(View root) {
        ViewCompat.setOnApplyWindowInsetsListener(root, new androidx.core.view.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsetsCompat onApplyWindowInsets(View view, WindowInsetsCompat insets) {
                Insets bars = insets.getInsets(
                        WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, view.getPaddingBottom());
                return insets;
            }
        });
    }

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
        BottomNavigationView nav = findViewById(R.id.nav);
        if (nav != null && nav.getSelectedItemId() != itemId) {
            nav.setSelectedItemId(itemId);
            return;
        }
        showTab(itemId);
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
