package com.xy.promisepromise.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.xy.promisepromise.BuildConfig;
import com.xy.promisepromise.R;

/**
 * 「关于」页：版本、构建时间、许可证、规则来源说明（子页带返回按钮）。
 */
public class AboutFragment extends Fragment {

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_about, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        v.findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                getParentFragmentManager().popBackStack();
            }
        });
        ((TextView) v.findViewById(R.id.tv_subpage_title)).setText(R.string.settings_about);
        TextView body = v.findViewById(R.id.about_body);
        body.setText(buildBody());
    }

    private String buildBody() {
        StringBuilder sb = new StringBuilder();
        sb.append("番茄承诺（Pomodoro Promise）\n");
        sb.append("版本 ").append(BuildConfig.VERSION_NAME)
                .append("（versionCode ").append(BuildConfig.VERSION_CODE).append("）\n");
        sb.append("构建时间 ").append(BuildConfig.BUILD_TIME).append("\n");
        sb.append("包名 ").append(BuildConfig.APPLICATION_ID).append("\n\n");

        sb.append("规则来源\n");
        sb.append("本应用的番茄工作法规则（R1~R15：原子性、预估序列、中断标记、计数口径、");
        sb.append("鼓-缓冲区-绳子等）全部来自《番茄工作法图解》（Staffan Nöteberg）。\n");
        sb.append("安卓端（Java）与桌面端（Windows，C#）各自内置完整规则实现，并共同回放仓库冻结的 golden 夹具钉死一致性。\n\n");

        sb.append("本地账号\n");
        sb.append("昵称与头像只保存在设备本地，不上传、不随同步传输，也不进入状态文件与同步账本。\n\n");

        sb.append("同步说明\n");
        sb.append("手机与电脑各自保存完整数据与同步账本，都能完全离线独立使用；");
        sb.append("需要互通时通过局域网做对称字段级同步（字段级后写覆盖 + 删除墓碑，无权威端），");
        sb.append("在「设置 → 局域网同步」填写电脑端地址与配对令牌后点「立即同步」。\n\n");

        sb.append("许可证\n");
        sb.append("本项目为移动开发课程期末作业，源码仅供学习与答辩演示使用。\n");
        sb.append("《番茄工作法图解》原著版权归 Staffan Nöteberg 所有；");
        sb.append("本应用未包含原书插图与音频，仅实现其方法论。\n");
        sb.append("响铃使用系统默认通知音，不附带任何外部音频文件。\n");
        return sb.toString();
    }
}
