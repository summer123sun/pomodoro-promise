package com.xy.promisepromise;

import android.Manifest;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.view.MenuItem;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.navigation.NavigationBarView;
import com.xy.promisepromise.ui.AboutFragment;
import com.xy.promisepromise.ui.AppController;
import com.xy.promisepromise.ui.ListFragment;
import com.xy.promisepromise.ui.Motion;
import com.xy.promisepromise.ui.ReviewFragment;
import com.xy.promisepromise.ui.SettingsFragment;
import com.xy.promisepromise.ui.TodayFragment;

/**
 * 应用入口：单 Activity + 底部四个 Tab（今日 / 清单 / 回顾 / 设置）。
 * 持有全局 AppController（状态仓库 + 后台线程 + 计时轮询）。
 */
public class MainActivity extends AppCompatActivity {

    private AppController controller;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        controller = new AppController(this);
        applySystemBarAppearance();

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

        // 运行时申请通知权限（后台响铃需要常驻通知，Android 13+ 必须显式申请）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1001);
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
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (controller != null) {
            controller.pause();
        }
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

    /** 打开「关于」页（返回栈里可退回设置页） */
    public void showAbout() {
        getSupportFragmentManager()
                .beginTransaction()
                .replace(R.id.container, new AboutFragment())
                .addToBackStack("about")
                .commit();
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
        FragmentTransaction tx = getSupportFragmentManager().beginTransaction();
        // 页面切换淡入 120ms（SPEC §15.5）；系统关闭动画时一律不播
        if (Motion.animationsEnabled(this)) {
            tx.setCustomAnimations(R.anim.fade_in, R.anim.fade_out);
        }
        tx.replace(R.id.container, fragment).commit();
    }
}
