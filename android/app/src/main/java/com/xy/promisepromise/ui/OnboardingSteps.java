package com.xy.promisepromise.ui;

import com.xy.promisepromise.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 首次引导的分步内容模型（纯数据，不依赖 Android 运行时）：
 * 每一步 = 屏幕标题 + 一个示例按钮 + 按钮旁的说明 + 点按示例按钮后的一行提示，
 * 并记录该步的页面容器与子视图 id，供 OnboardingActivity 按数组驱动地绑定。
 *
 * 依据：引导改为分步形态后，文案全部集中在 res/values/strings.xml，代码侧只持有资源 id，
 * 步骤增删 = 追加一条数据 + 补一段同构布局，不改绑定与动画逻辑。
 */
public final class OnboardingSteps {

    /** 步骤键：稳定标识（单测与后续扩展用），不参与文案。 */
    public static final String KEY_PROMISE = "promise";
    public static final String KEY_FOCUS = "focus";
    public static final String KEY_REVIEW = "review";
    public static final String KEY_PROFILE_AI = "profile_ai";

    /** 一屏引导的内容与视图绑定。 */
    public static final class Step {
        /** 步骤键。 */
        public final String key;
        /** 屏幕标题文案资源。 */
        public final int titleRes;
        /** 示例按钮文案资源。 */
        public final int demoRes;
        /** 按钮旁说明文案资源。 */
        public final int descRes;
        /** 点按示例按钮后的一行提示文案资源。 */
        public final int hintRes;
        /** 该屏的页面容器 id。 */
        public final int pageId;
        /** 屏幕标题视图 id。 */
        public final int titleViewId;
        /** 示例按钮视图 id。 */
        public final int demoViewId;
        /** 说明文字视图 id。 */
        public final int descViewId;

        Step(String key, int titleRes, int demoRes, int descRes, int hintRes,
             int pageId, int titleViewId, int demoViewId, int descViewId) {
            this.key = key;
            this.titleRes = titleRes;
            this.demoRes = demoRes;
            this.descRes = descRes;
            this.hintRes = hintRes;
            this.pageId = pageId;
            this.titleViewId = titleViewId;
            this.demoViewId = demoViewId;
            this.descViewId = descViewId;
        }

        /** 必含要素齐备：标题 / 示例按钮 / 说明 / 点按提示都有资源，且页面与三个子视图都有 id。 */
        public boolean isComplete() {
            return titleRes != 0 && demoRes != 0 && descRes != 0 && hintRes != 0
                    && pageId != 0 && titleViewId != 0 && demoViewId != 0 && descViewId != 0;
        }
    }

    private static final List<Step> STEPS = Collections.unmodifiableList(Arrays.asList(
            new Step(KEY_PROMISE,
                    R.string.onboarding_s1_title, R.string.onboarding_s1_demo,
                    R.string.onboarding_s1_desc, R.string.onboarding_s1_hint,
                    R.id.card_step1, R.id.tv_step1_title, R.id.btn_step1_demo, R.id.tv_step1_desc),
            new Step(KEY_FOCUS,
                    R.string.onboarding_s2_title, R.string.onboarding_s2_demo,
                    R.string.onboarding_s2_desc, R.string.onboarding_s2_hint,
                    R.id.card_step2, R.id.tv_step2_title, R.id.btn_step2_demo, R.id.tv_step2_desc),
            new Step(KEY_REVIEW,
                    R.string.onboarding_s3_title, R.string.onboarding_s3_demo,
                    R.string.onboarding_s3_desc, R.string.onboarding_s3_hint,
                    R.id.card_step3, R.id.tv_step3_title, R.id.btn_step3_demo, R.id.tv_step3_desc),
            new Step(KEY_PROFILE_AI,
                    R.string.onboarding_s4_title, R.string.onboarding_s4_demo,
                    R.string.onboarding_s4_desc, R.string.onboarding_s4_hint,
                    R.id.card_step4, R.id.tv_step4_title, R.id.btn_step4_demo, R.id.tv_step4_desc)));

    private OnboardingSteps() {
    }

    /** 全部功能屏（只读）。 */
    public static List<Step> all() {
        return STEPS;
    }

    /** 功能屏数量（资料屏不在其中，由 OnboardingFlow 追加在末尾）。 */
    public static int count() {
        return STEPS.size();
    }

    /** 取第 index 屏；越界返回 null。 */
    public static Step at(int index) {
        if (index < 0 || index >= STEPS.size()) return null;
        return STEPS.get(index);
    }

    /** 按步骤键查屏序；找不到返回 -1。 */
    public static int indexOfKey(String key) {
        if (key == null) return -1;
        for (int i = 0; i < STEPS.size(); i++) {
            if (key.equals(STEPS.get(i).key)) return i;
        }
        return -1;
    }

    /** 步骤键列表（只读副本），便于调试与单测比对顺序。 */
    public static List<String> keys() {
        List<String> out = new ArrayList<String>();
        for (Step step : STEPS) {
            out.add(step.key);
        }
        return out;
    }
}
