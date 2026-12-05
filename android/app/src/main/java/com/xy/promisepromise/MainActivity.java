package com.xy.promisepromise;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.MenuItem;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.navigation.NavigationBarView;
import com.xy.promisepromise.ui.AboutFragment;
import com.xy.promisepromise.ui.AppController;
import com.xy.promisepromise.ui.ListFragment;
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

    private void showTab(int itemId) {
        androidx.fragment.app.Fragment fragment;
        if (itemId == R.id.nav_list) {
            fragment = new ListFragment();
        } else if (itemId == R.id.nav_review) {
            fragment = new ReviewFragment();
        } else if (itemId == R.id.nav_settings) {
            fragment = new SettingsFragment();
        } else {
            fragment = new TodayFragment();
        }
        getSupportFragmentManager()
                .beginTransaction()
                .replace(R.id.container, fragment)
                .commit();
    }
}
