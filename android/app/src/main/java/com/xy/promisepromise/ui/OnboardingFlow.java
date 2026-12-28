package com.xy.promisepromise.ui;

import com.xy.promisepromise.account.Profile;

/**
 * 分步引导的流程状态机（纯 Java，可单测）：
 *  - 屏序 = OnboardingSteps 的功能屏 + 末尾的资料屏（profileScreen()）；
 *  - 完成语义：首次启动写 onboarded=true；重看模式（REPLAY）只保存昵称 / 头像，不写 onboarded。
 *
 * 依据：引导标记属于「当前档案」，首次启动与重看两条路径的落库语义不同，必须在这一层分清，
 * 避免重看时把引导标记写坏或把老档案的标记串到别的档案。
 */
public final class OnboardingFlow {

    /** 引导模式。 */
    public enum Mode {
        /** 首次启动：完成时写 onboarded=true 并进入主界面。 */
        FIRST_RUN,
        /** 重看引导：只保存昵称 / 头像，不写 onboarded。 */
        REPLAY
    }

    private final Mode mode;
    private int index;

    public OnboardingFlow(Mode mode) {
        this.mode = mode == null ? Mode.FIRST_RUN : mode;
    }

    public Mode mode() {
        return mode;
    }

    /** 当前屏序（0 起）。 */
    public int index() {
        return index;
    }

    /** 屏数 = 功能屏数 + 资料屏。 */
    public int screenCount() {
        return OnboardingSteps.count() + 1;
    }

    /** 资料屏（收尾表单）的屏序。 */
    public static int profileScreen() {
        return OnboardingSteps.count();
    }

    /** 当前是否停在资料屏。 */
    public boolean isProfileScreen() {
        return index == profileScreen();
    }

    /** 当前是否是最后一屏。 */
    public boolean isLast() {
        return index >= screenCount() - 1;
    }

    /** 当前屏对应的功能屏数据；资料屏返回 null。 */
    public OnboardingSteps.Step current() {
        return OnboardingSteps.at(index);
    }

    /** 前进一屏；已在最后一屏返回 false。 */
    public boolean next() {
        if (isLast()) return false;
        index++;
        return true;
    }

    /** 回到上一屏；已在第一屏返回 false。 */
    public boolean previous() {
        if (index <= 0) return false;
        index--;
        return true;
    }

    /** 跳到指定屏（越界夹到有效区间）。 */
    public void seek(int target) {
        if (target < 0) {
            index = 0;
        } else if (target > screenCount() - 1) {
            index = screenCount() - 1;
        } else {
            index = target;
        }
    }

    /**
     * 完成语义（落库前的纯计算，不碰存储）：
     *  - 首次启动：无论「开始使用」还是「跳过」，都写 onboarded=true，并保留已填的昵称 / 头像；
     *  - 重看模式：saveInput=true 只保存昵称 / 头像（onboarded 原样保留）；saveInput=false 不落库，返回 null。
     */
    public Profile complete(Profile profile, String nickname, String avatarKey, boolean saveInput) {
        if (mode == Mode.REPLAY) {
            if (!saveInput || profile == null) return null;
            return profile.withNickname(nickname).withAvatarKey(avatarKey);
        }
        Profile base = profile == null ? Profile.fresh("") : profile;
        return base.withNickname(nickname).withAvatarKey(avatarKey).withOnboarded(true);
    }
}
