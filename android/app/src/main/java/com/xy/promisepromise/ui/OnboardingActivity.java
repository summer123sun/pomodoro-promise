package com.xy.promisepromise.ui;

import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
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

import java.util.ArrayList;
import java.util.List;

/**
 * 首次启动引导：分步形态（每屏只讲一个功能点）。
 *
 * 结构：页头 + 舞台区（card_step1~card_step4 四张同构步骤卡，每张 = 屏幕标题 + 一个示例按钮 +
 * 按钮旁的说明）+ 收尾资料卡 card_profile（昵称 / 头像色）+ 进度点 + 底部「下一步」/「开始使用·保存」/「跳过」。
 * 切换：旧屏淡出 + 上移，新屏淡入 + 上移，屏内元素按 标题 → 按钮 → 说明 → 进度点 错峰入场；
 * 示例按钮在当前屏有循环扫光的呼吸高光；一切动画尊重 Motion.animationsEnabled（关闭时直接落位）。
 *
 * 也用于账号页的「重看新手引导」（EXTRA_REPLAY）：同样逐屏浏览，主按钮为「保存」，不写 onboarded。
 */
public class OnboardingActivity extends AppCompatActivity {

    public static final String EXTRA_REPLAY = "replay";
    /** 重建时保存当前屏序。 */
    private static final String KEY_SCREEN = "onboarding_screen";
    /** 窄屏阈值（dp）：量不到行宽时的兜底判定。 */
    private static final float NARROW_WIDTH_DP = 360f;
    /** 说明文字与按钮并排时的最小可用宽度（dp）：低于此值说明换行到按钮下方。 */
    private static final float DESC_MIN_WIDTH_DP = 150f;

    private ProfileStore store;
    private Profile profile;
    private OnboardingFlow flow;
    private boolean replay;
    private String avatarKey;

    private View stage;
    private LinearLayout progressRow;
    private TextView tvTitle;
    private TextView tvSubtitle;
    private TextView tvHint;
    private EditText etNickname;
    private MaterialButton btnNext;
    private MaterialButton btnStart;
    private MaterialButton btnSkip;
    private MaterialButton optTomato;
    private MaterialButton optOk;
    private MaterialButton optInk;

    /** 功能屏页面容器（与 OnboardingSteps 顺序一致）。 */
    private final List<View> pages = new ArrayList<View>();
    /** 进度点。 */
    private final List<View> dots = new ArrayList<View>();
    private View profilePage;
    private int screenIndex;
    /** 是否已经渲染过一屏（用于区分首次落位与真正的切屏）。 */
    private boolean hasRendered;

    private final Runnable hideHint = new Runnable() {
        @Override
        public void run() {
            fadeHintOut();
        }
    };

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
        flow = new OnboardingFlow(replay ? OnboardingFlow.Mode.REPLAY : OnboardingFlow.Mode.FIRST_RUN);

        tvTitle = findViewById(R.id.tv_onboarding_title);
        tvSubtitle = findViewById(R.id.tv_onboarding_subtitle);
        tvHint = findViewById(R.id.tv_step_hint);
        etNickname = findViewById(R.id.et_nickname);
        btnNext = findViewById(R.id.btn_onboarding_next);
        btnStart = findViewById(R.id.btn_onboarding_start);
        btnSkip = findViewById(R.id.btn_onboarding_skip);
        optTomato = findViewById(R.id.avatar_tomato);
        optOk = findViewById(R.id.avatar_ok);
        optInk = findViewById(R.id.avatar_ink);
        stage = findViewById(R.id.onboarding_stage);
        progressRow = findViewById(R.id.onboarding_progress);
        profilePage = findViewById(R.id.card_profile);

        if (replay) {
            tvTitle.setText(R.string.account_replay_onboarding);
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
        btnNext.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (flow.next()) {
                    goTo(flow.index(), true);
                }
            }
        });

        bindStepPages();
        buildDots();

        final int restored = savedInstanceState == null ? 0 : savedInstanceState.getInt(KEY_SCREEN, 0);
        // 首屏：页头与底部按钮错峰入场，示例按钮随后开始呼吸扫光
        final View header = findViewById(R.id.onboarding_header);
        findViewById(R.id.root).post(new Runnable() {
            @Override
            public void run() {
                applyRowLayout();
                goTo(restored, false);
                Motion.enterStagger(70L, header, btnNext, btnSkip);
            }
        });
    }

    /**
     * 绑定每个功能屏：按 OnboardingSteps 的数组取文案与视图，装配示例按钮的按压回弹与点按反馈。
     * 示例按钮只做视觉反馈（扫光 + 一行提示），不写任何业务状态，也不跳转到真实业务页。
     */
    private void bindStepPages() {
        for (OnboardingSteps.Step step : OnboardingSteps.all()) {
            final OnboardingSteps.Step item = step;
            View page = findViewById(step.pageId);
            if (page == null) continue;
            pages.add(page);
            TextView title = page.findViewById(step.titleViewId);
            TextView desc = page.findViewById(step.descViewId);
            MaterialButton demo = page.findViewById(step.demoViewId);
            if (title != null) title.setText(step.titleRes);
            if (desc != null) desc.setText(step.descRes);
            if (demo != null) {
                demo.setText(step.demoRes);
                Motion.pressSquash(demo);
                demo.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        onDemoTapped(item);
                    }
                });
            }
        }
    }

    /** 生成进度点（功能屏 + 资料屏）。 */
    private void buildDots() {
        progressRow.removeAllViews();
        dots.clear();
        int count = flow.screenCount();
        int size = dp(8);
        for (int i = 0; i < count; i++) {
            View dot = new View(this);
            GradientDrawable shape = new GradientDrawable();
            shape.setShape(GradientDrawable.OVAL);
            shape.setColor(ContextCompat.getColor(this, R.color.line_strong));
            dot.setBackground(shape);
            dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMargins(dp(5), 0, dp(5), 0);
            dot.setLayoutParams(lp);
            progressRow.addView(dot);
            dots.add(dot);
        }
    }

    /** 点按示例按钮：扫光 + 显示一行提示（短暂反馈，不落库、不跳转）。 */
    private void onDemoTapped(OnboardingSteps.Step step) {
        View demo = findViewById(step.demoViewId);
        if (demo != null) {
            Motion.sheen(demo, 22f);
        }
        showHint(step.hintRes);
    }

    private void showHint(int textRes) {
        tvHint.removeCallbacks(hideHint);
        tvHint.setText(textRes);
        if (Motion.animationsEnabled(this)) {
            tvHint.animate().cancel();
            tvHint.setAlpha(0f);
            tvHint.animate().alpha(1f).setDuration(160L).start();
        } else {
            tvHint.setAlpha(1f);
        }
        tvHint.postDelayed(hideHint, 2400L);
    }

    private void fadeHintOut() {
        if (Motion.animationsEnabled(this)) {
            tvHint.animate().cancel();
            tvHint.animate().alpha(0f).setDuration(220L).start();
        } else {
            tvHint.setAlpha(0f);
        }
    }

    /**
     * 切屏：旧屏淡出 + 上移并隐藏，新屏淡入 + 上移，屏内元素按 标题 → 按钮 → 说明 → 进度点 错峰。
     * 系统关闭动画时直接落位，不播任何动画。
     */
    private void goTo(int target, boolean animate) {
        int next = target;
        if (next < 0) next = 0;
        if (next > flow.screenCount() - 1) next = flow.screenCount() - 1;
        if (hasRendered && next == screenIndex) return;
        int prev = screenIndex;
        hasRendered = true;
        screenIndex = next;
        flow.seek(next);

        final View old = pageAt(prev);
        final int hidden = prev;
        if (animate && old != null && old.getVisibility() == View.VISIBLE) {
            Motion.stepExit(old);
            old.postDelayed(new Runnable() {
                @Override
                public void run() {
                    // 快速往返时该屏可能已重新显示，此时不再隐藏
                    if (screenIndex != hidden) {
                        old.setVisibility(View.GONE);
                        Motion.resetStepTransform(old);
                    }
                }
            }, Motion.STEP_EXIT);
        }

        for (int i = 0; i < pages.size(); i++) {
            pages.get(i).setVisibility(i == screenIndex ? View.VISIBLE : View.GONE);
        }
        boolean onProfile = flow.isProfileScreen();
        profilePage.setVisibility(onProfile ? View.VISIBLE : View.GONE);
        btnNext.setVisibility(onProfile ? View.GONE : View.VISIBLE);
        btnStart.setVisibility(onProfile ? View.VISIBLE : View.GONE);
        tvHint.removeCallbacks(hideHint);
        tvHint.setText("");
        tvHint.setAlpha(0f);
        updateDots(screenIndex);

        View current = pageAt(screenIndex);
        if (current != null) {
            current.setVisibility(View.VISIBLE);
            current.animate().cancel();
        }
        if (animate && Motion.animationsEnabled(this)) {
            if (current != null) {
                Motion.stepEnter(current);
            }
            OnboardingSteps.Step step = flow.current();
            if (step != null && current != null) {
                Motion.elementEnter(current.findViewById(step.titleViewId), 0L);
                Motion.elementEnter(current.findViewById(step.demoViewId), Motion.STEP_STAGGER);
                Motion.elementEnter(current.findViewById(step.descViewId), Motion.STEP_STAGGER * 2);
            }
            Motion.elementEnter(progressRow, Motion.STEP_STAGGER * 3);
            Motion.elementEnter(onProfile ? btnStart : btnNext, Motion.STEP_STAGGER * 3);
        } else {
            if (current != null) {
                Motion.resetStepTransform(current);
            }
            btnNext.setAlpha(1f);
            btnStart.setAlpha(1f);
        }
        updateBreathing();
    }

    /** 进度点：当前点放大并换成番茄红，其余缩到 0.68（切换有缩放动画）。 */
    private void updateDots(int index) {
        for (int i = 0; i < dots.size(); i++) {
            boolean active = i == index;
            View dot = dots.get(i);
            if (dot.getBackground() instanceof GradientDrawable) {
                GradientDrawable shape = (GradientDrawable) dot.getBackground();
                shape.setColor(ContextCompat.getColor(this, active ? R.color.tomato : R.color.line_strong));
            }
            Motion.dotState(dot, active);
        }
    }

    /** 呼吸高光只跑在当前屏的示例按钮上，离开该屏即停。 */
    private void updateBreathing() {
        for (int i = 0; i < pages.size(); i++) {
            OnboardingSteps.Step step = OnboardingSteps.at(i);
            if (step == null) continue;
            View demo = pages.get(i).findViewById(step.demoViewId);
            if (demo == null) continue;
            Motion.sheenLoopStop(demo);
            if (i == screenIndex) {
                Motion.sheenLoop(demo, 22f, Motion.STEP_BREATH);
            }
        }
    }

    /** 第 index 屏的容器；资料屏返回 card_profile。 */
    private View pageAt(int index) {
        if (index >= 0 && index < pages.size()) return pages.get(index);
        return profilePage;
    }

    /**
     * 行排版：说明文字紧邻示例按钮（并排）；当并排后说明可用宽度不足 DESC_MIN_WIDTH_DP 时，
     * 说明换行到按钮下方（窄屏自然换行）。
     * 判定用实测宽度：行宽 - 按钮宽 - 间距；量不到时退回舞台宽度阈值。
     * 只在首帧排版一次，避免反复触发布局。
     */
    private void applyRowLayout() {
        int stageWidth = stage.getWidth();
        if (stageWidth <= 0) return;
        for (OnboardingSteps.Step step : OnboardingSteps.all()) {
            View page = findViewById(step.pageId);
            if (page == null) continue;
            View desc = page.findViewById(step.descViewId);
            View demo = page.findViewById(step.demoViewId);
            if (desc == null || demo == null) continue;
            ViewParent parent = desc.getParent();
            if (!(parent instanceof LinearLayout)) continue;
            LinearLayout row = (LinearLayout) parent;
            int rowWidth = row.getWidth();
            int buttonWidth = demo.getWidth();
            boolean narrow;
            if (rowWidth > 0 && buttonWidth > 0) {
                int descWidth = rowWidth - buttonWidth - dp(12);
                narrow = descWidth < dp(DESC_MIN_WIDTH_DP);
            } else {
                narrow = stageWidth < dp(NARROW_WIDTH_DP);
            }
            row.setOrientation(narrow ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) desc.getLayoutParams();
            if (narrow) {
                // 说明换行到按钮下方：占满整行宽度
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                lp.weight = 0f;
                lp.setMarginStart(0);
                lp.topMargin = dp(12);
            } else {
                // 说明与按钮并排：靠权重占满按钮右侧空间
                lp.width = 0;
                lp.weight = 1f;
                lp.setMarginStart(dp(12));
                lp.topMargin = 0;
            }
            desc.setLayoutParams(lp);
            if (demo.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams demoLp = (LinearLayout.LayoutParams) demo.getLayoutParams();
                demoLp.gravity = narrow ? Gravity.CENTER_HORIZONTAL : Gravity.CENTER_VERTICAL;
                demo.setLayoutParams(demoLp);
            }
        }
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

    /**
     * 结束引导：
     *  - 首次启动：无论「开始使用」还是「跳过」，都写 onboarded=true 并进主界面；
     *  - 重看模式：只保存昵称 / 头像（onboarded 原样保留），保存后返回结果码，取消则不落库。
     */
    private void complete(boolean saveInput) {
        Profile result = flow.complete(profile, etNickname.getText().toString(), avatarKey, saveInput);
        if (result != null) {
            store.save(result);
        }
        if (replay) {
            if (saveInput) {
                setResult(RESULT_OK);
            }
            finish();
            return;
        }
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(KEY_SCREEN, screenIndex);
    }

    @Override
    public void onBackPressed() {
        if (flow.previous()) {
            goTo(flow.index(), true);
            return;
        }
        if (replay) {
            finish();
            return;
        }
        complete(false);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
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
