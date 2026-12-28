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
 * 「关于」页：版本信息卡 + 规则来源 / 本地账号 / 同步说明 / 许可证 分节卡片（子页带返回按钮）。
 */
public class AboutFragment extends Fragment {

    private boolean entered;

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
        ((TextView) v.findViewById(R.id.about_version)).setText(getString(
                R.string.about_version_fmt, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE));
        ((TextView) v.findViewById(R.id.about_build)).setText(getString(
                R.string.about_build_fmt, BuildConfig.BUILD_TIME));
        ((TextView) v.findViewById(R.id.about_package)).setText(getString(
                R.string.about_package_fmt, BuildConfig.APPLICATION_ID));
        v.post(new Runnable() {
            @Override
            public void run() {
                if (getView() == null || !isAdded()) return;
                playEntrance();
            }
        });
    }

    /** 页面进入：返回标题 + 版本玻璃卡 + 四张说明卡错峰 3D 上浮，版本卡高光扫过一次（尊重系统动画开关）。 */
    private void playEntrance() {
        if (entered || getView() == null) return;
        entered = true;
        final View versionCard = getView().findViewById(R.id.about_version_card);
        Motion.enterStagger(70L, getView().findViewById(R.id.about_header), versionCard,
                getView().findViewById(R.id.card_source), getView().findViewById(R.id.card_account),
                getView().findViewById(R.id.card_sync), getView().findViewById(R.id.card_license));
        if (versionCard != null) {
            versionCard.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (getView() == null) return;
                    Motion.sheen(versionCard, 24f);
                }
            }, 140L);
        }
    }
}
