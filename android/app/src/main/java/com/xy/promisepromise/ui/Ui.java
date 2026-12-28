package com.xy.promisepromise.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.snackbar.Snackbar;
import com.xy.promisepromise.R;
import com.xy.promisepromise.account.Profile;

/**
 * 轻量 UI 工具：统一反馈条（Snackbar，视图已销毁时退回 Toast）、本地账号头像渲染与选项样式。
 * 只复用既有冻结色板 token，不新增颜色。
 */
public final class Ui {

    private Ui() {
    }

    /** 统一反馈：成功 / 失败提示走同一个入口；视图不可用时退回 Toast。 */
    public static void show(View root, String message) {
        if (message == null || message.isEmpty()) return;
        if (root != null && root.isAttachedToWindow()) {
            Snackbar.make(root, message, Snackbar.LENGTH_LONG).show();
            return;
        }
        if (root != null && root.getContext() != null) {
            Toast.makeText(root.getContext(), message, Toast.LENGTH_LONG).show();
        }
    }

    /**
     * 统一「禁用」视觉：MaterialButton 的 backgroundTint 是单色静态覆盖，setEnabled(false) 不会自动变灰，
     * 这里统一用 0.38 透明度表达不可点击，并保留 setEnabled 语义。
     */
    public static void setEnabledVisible(View view, boolean enabled) {
        if (view == null) return;
        view.setEnabled(enabled);
        view.setAlpha(enabled ? 1f : 0.38f);
    }

    /** 头像底色资源：未知 key 回退到番茄红。文字色固定 on_primary（对比度由色板保证）。 */
    public static int avatarColorRes(String avatarKey) {
        if (Profile.AVATAR_OK.equals(avatarKey)) return R.color.ok;
        if (Profile.AVATAR_INK.equals(avatarKey)) return R.color.ink;
        return R.color.tomato_dark;
    }

    /** 昵称首字（按 code point 取，避免截断 emoji）。 */
    public static String initialOf(String nickname) {
        String n = nickname == null ? "" : nickname.trim();
        if (n.isEmpty()) n = Profile.DEFAULT_NICKNAME;
        int cp = n.codePointAt(0);
        return new String(Character.toChars(cp)).toUpperCase();
    }

    /** 把本地账号渲染成圆形字母头像。 */
    public static void applyAvatar(TextView view, Profile profile) {
        if (view == null) return;
        Profile p = (profile == null) ? Profile.fresh("") : profile;
        int color = ContextCompat.getColor(view.getContext(), avatarColorRes(p.avatarKey));
        view.setBackgroundTintList(ColorStateList.valueOf(color));
        view.setText(initialOf(p.nickname));
        view.setTextColor(ContextCompat.getColor(view.getContext(), R.color.on_primary));
    }

    /** 头像色选项样式：选中用番茄淡底 + 番茄描边 + 墨色文字，未选中用次要文字 + 常规描边。 */
    public static void styleAvatarOption(MaterialButton button, boolean selected) {
        if (button == null) return;
        Context ctx = button.getContext();
        if (selected) {
            button.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.tomato_soft)));
            button.setTextColor(ContextCompat.getColor(ctx, R.color.ink));
            button.setStrokeColor(ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.tomato)));
        } else {
            button.setBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
            button.setTextColor(ContextCompat.getColor(ctx, R.color.muted_ink));
            button.setStrokeColor(ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.line_strong)));
        }
    }
}
