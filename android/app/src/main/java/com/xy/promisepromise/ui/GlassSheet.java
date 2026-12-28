package com.xy.promisepromise.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.xy.promisepromise.R;

/**
 * 玻璃 BottomSheet 辅助（PLAN-9 §3 / 步骤 B）：material 自带 BottomSheetDialog（零新依赖）
 * + 透明容器背景 + 自定义布局（根布局 bg_sheet_panel：28dp 顶部圆角 + card 底 + 顶部 1/3 玻璃高光 + 内嵌把手）。
 * 打开后自动展开并触发一次玻璃高光扫过（Motion.sheen，尊重系统动画开关）。
 */
public final class GlassSheet {

    /** 绑定回调：在 show 之前调用，供页面绑定控件 / 渲染当前数据。 */
    public interface Binder {
        void bind(View content, BottomSheetDialog dialog);
    }

    private GlassSheet() {
    }

    public static BottomSheetDialog show(Context context, int layoutRes, Binder binder) {
        final BottomSheetDialog dialog = new BottomSheetDialog(context);
        final View content = LayoutInflater.from(context).inflate(layoutRes, null, false);
        dialog.setContentView(content);
        // 面板自身 bg_sheet_panel 负责圆角 / 描边 / 高光；去掉 BottomSheet 容器默认背景与阴影
        View sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheet != null) {
            sheet.setBackgroundColor(Color.TRANSPARENT);
        }
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            // scrim token #66292420 ≈ 40% 不透明度
            dialog.getWindow().setDimAmount(0.4f);
        }
        try {
            BottomSheetBehavior<FrameLayout> behavior = dialog.getBehavior();
            behavior.setSkipCollapsed(true);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        } catch (Exception ignored) {
        }
        if (binder != null) {
            binder.bind(content, dialog);
        }
        dialog.show();
        content.post(new Runnable() {
            @Override
            public void run() {
                Motion.sheen(content, 28f);
            }
        });
        return dialog;
    }
}
