package com.xy.promisepromise.ui;

import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.view.OnApplyWindowInsetsListener;

import com.google.android.material.button.MaterialButton;
import com.xy.promisepromise.MainActivity;
import com.xy.promisepromise.R;
import com.xy.promisepromise.account.Profile;
import com.xy.promisepromise.account.ProfileStore;

/**
 * 首次启动引导：一步式欢迎卡（3 步简介 + 昵称 / 头像色可跳过）+「开始使用」/「跳过」。
 * 也用于账号页的「重看新手引导」（EXTRA_REPLAY，只编辑昵称 / 头像色）。
 */
public class OnboardingActivity extends AppCompatActivity {

    public static final String EXTRA_REPLAY = "replay";

    private ProfileStore store;
    private Profile profile;
    private boolean replay;
    private String avatarKey;

    private EditText etNickname;
    private MaterialButton btnStart;
    private MaterialButton btnSkip;
    private MaterialButton optTomato;
    private MaterialButton optOk;
    private MaterialButton optInk;
    private TextView tvTitle;
    private TextView tvSubtitle;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_onboarding);
        applySystemBarAppearance();
        // 全面屏下让标题避开状态栏与挖孔
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root), new OnApplyWindowInsetsListener() {
            @Override
            public WindowInsetsCompat onApplyWindowInsets(View view, WindowInsetsCompat insets) {
                Insets bars = insets.getInsets(
                        WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, view.getPaddingBottom());
                return insets;
            }
        });
        store = new ProfileStore(this);
        profile = store.load();
        replay = getIntent().getBooleanExtra(EXTRA_REPLAY, false);
        avatarKey = profile.avatarKey;

        tvTitle = findViewById(R.id.tv_onboarding_title);
        tvSubtitle = findViewById(R.id.tv_onboarding_subtitle);
        etNickname = findViewById(R.id.et_nickname);
        btnStart = findViewById(R.id.btn_onboarding_start);
        btnSkip = findViewById(R.id.btn_onboarding_skip);
        optTomato = findViewById(R.id.avatar_tomato);
        optOk = findViewById(R.id.avatar_ok);
        optInk = findViewById(R.id.avatar_ink);

        if (replay) {
            tvTitle.setText(R.string.account_edit_title);
            tvSubtitle.setText(R.string.account_local_hint);
            btnStart.setText(R.string.onboarding_save);
            btnSkip.setText(R.string.common_cancel);
            etNickname.setText(profile.nickname);
            etNickname.setSelection(etNickname.getText().length());
        }
        refreshAvatarOptions();

        optTomato.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                selectAvatar(Profile.AVATAR_TOMATO);
            }
        });
        optOk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                selectAvatar(Profile.AVATAR_OK);
            }
        });
        optInk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                selectAvatar(Profile.AVATAR_INK);
            }
        });
        btnStart.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                complete(true);
            }
        });
        btnSkip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                complete(false);
            }
        });
        final View header = findViewById(R.id.onboarding_header);
        final View step1 = findViewById(R.id.card_step1);
        final View step2 = findViewById(R.id.card_step2);
        final View step3 = findViewById(R.id.card_step3);
        final View profileCard = findViewById(R.id.card_profile);
        findViewById(R.id.root).post(new Runnable() {
            @Override
            public void run() {
                Motion.enterStagger(70L, header, step1, step2, step3, profileCard, btnStart, btnSkip);
                profileCard.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        Motion.sheen(profileCard, 24f);
                        Motion.sheen(btnStart, 28f);
                    }
                }, 140L);
            }
        });
    }

    private void selectAvatar(String key) {
        avatarKey = key;
        refreshAvatarOptions();
    }

    private void refreshAvatarOptions() {
        applyAvatarOption(optTomato, Profile.AVATAR_TOMATO.equals(avatarKey));
        applyAvatarOption(optOk, Profile.AVATAR_OK.equals(avatarKey));
        applyAvatarOption(optInk, Profile.AVATAR_INK.equals(avatarKey));
    }

    /** 头像色选项：选中 = tomato_soft 底 + tomato 描边 + ink 字 + 弹簧放大 1.04；尊重系统动画开关。 */
    private void applyAvatarOption(MaterialButton button, boolean selected) {
        Ui.styleAvatarOption(button, selected);
        float target = selected ? 1.04f : 1f;
        if (Motion.animationsEnabled(this)) {
            button.animate().scaleX(target).scaleY(target)
                    .setDuration(260L).setInterpolator(Motion.springInterpolator()).start();
        } else {
            button.setScaleX(target);
            button.setScaleY(target);
        }
    }

    private void complete(boolean saveInput) {
        if (replay) {
            if (!saveInput) {
                finish();
                return;
            }
            store.save(profile
                    .withNickname(etNickname.getText().toString())
                    .withAvatarKey(avatarKey));
            setResult(RESULT_OK);
            finish();
            return;
        }
        // 跳过也写入引导完成标记；已填写的昵称 / 头像选择保留，默认值兜底
        Profile updated = profile
                .withNickname(etNickname.getText().toString())
                .withAvatarKey(avatarKey)
                .withOnboarded(true);
        store.save(updated);
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }

    @Override
    public void onBackPressed() {
        if (replay) {
            finish();
            return;
        }
        complete(false);
    }

    private void applySystemBarAppearance() {
        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        WindowInsetsControllerCompat bars =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(!night);
        bars.setAppearanceLightNavigationBars(!night);
    }
}
