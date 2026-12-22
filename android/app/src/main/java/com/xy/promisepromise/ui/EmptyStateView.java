package com.xy.promisepromise.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;
import com.xy.promisepromise.R;

/**
 * 图形化空状态（SPEC §15.4）：
 * 自绘矢量图标 + 一句引导 + **一个主行动按钮**。
 *
 * 图标是**装饰性**的（信息由引导语承担），因此对 TalkBack 标记为不可聚焦，
 * 但仍然设置 contentDescription（清单要求：图标必须有 contentDescription）。
 */
public class EmptyStateView extends LinearLayout {

    private ImageView icon;
    private TextView message;
    private MaterialButton action;

    public EmptyStateView(Context context) {
        this(context, null);
    }

    public EmptyStateView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        setPadding(dp(12), dp(16), dp(12), dp(16));

        icon = new ImageView(context);
        icon.setLayoutParams(new LayoutParams(dp(88), dp(88)));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(icon);

        message = new TextView(context);
        message.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        message.setGravity(Gravity.CENTER);
        message.setTextSize(13f);
        message.setTextColor(ContextCompat.getColor(context, R.color.muted));
        message.setLineSpacing(dp(3), 1f);
        message.setPadding(0, dp(10), 0, 0);
        addView(message);

        action = new MaterialButton(context);
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        action.setLayoutParams(lp);
        action.setMinHeight(dp(48));
        action.setInsetTop(0);
        action.setInsetBottom(0);
        action.setCornerRadius(dp(12));
        action.setTextColor(ContextCompat.getColor(context, R.color.on_primary));
        action.setBackgroundTintList(ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.tomato_dark)));
        addView(action);
    }

    /**
     * 绑定空状态内容。
     *
     * @param iconRes  自绘矢量图标
     * @param text     一句引导
     * @param action   主行动按钮文案（空串则不显示按钮）
     * @param listener 主行动点击回调（可为 null）
     */
    public void bind(int iconRes, String text, String action, View.OnClickListener listener) {
        icon.setImageResource(iconRes);
        icon.setContentDescription(text);
        message.setText(text);
        if (action == null || action.length() == 0) {
            this.action.setVisibility(GONE);
            this.action.setOnClickListener(null);
        } else {
            this.action.setVisibility(VISIBLE);
            this.action.setText(action);
            this.action.setOnClickListener(listener);
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
