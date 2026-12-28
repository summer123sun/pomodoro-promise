package com.xy.promisepromise.ui;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.xy.promisepromise.MainActivity;
import com.xy.promisepromise.R;
import com.xy.promisepromise.service.PomodoroService;

/**
 * 局域网同步子页：电脑端地址 / 配对令牌 / 立即同步 / 同步状态 / 后台响铃开关。
 * 地址与令牌只保存在本机（Prefs），点「立即同步」向电脑端发起对等局域网同步。
 */
public class SyncSettingsFragment extends Fragment implements AppController.Listener {

    private AppController controller;
    private EditText etServer;
    private EditText etToken;
    private TextView tvSyncStatus;
    private TextView tvSyncScope;
    private LinearLayout syncEmptyContainer;
    private MaterialButton btnSaveServer;
    private MaterialButton btnSyncNow;
    private SwitchCompat swBackgroundRing;
    private boolean bindingRing;
    private boolean entered;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_sync_settings, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        v.findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                getParentFragmentManager().popBackStack();
            }
        });
        ((TextView) v.findViewById(R.id.tv_subpage_title)).setText(R.string.sync_title);
        etServer = v.findViewById(R.id.et_server);
        etToken = v.findViewById(R.id.et_token);
        tvSyncStatus = v.findViewById(R.id.tv_sync_status);
        tvSyncScope = v.findViewById(R.id.tv_sync_scope);
        syncEmptyContainer = v.findViewById(R.id.sync_empty_container);
        btnSaveServer = v.findViewById(R.id.btn_save_server);
        btnSyncNow = v.findViewById(R.id.btn_sync_now);
        swBackgroundRing = v.findViewById(R.id.sw_background_ring);

        controller = ((MainActivity) requireActivity()).controller();
        // 未保存过电脑端地址时留空，仅显示示例提示；避免把默认占位地址伪装成已配置
        etServer.setText(controller.prefs().hasSavedServer() ? controller.prefs().server() : "");
        etToken.setText(controller.prefs().token());

        btnSaveServer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                saveConnection();
            }
        });
        btnSyncNow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                controller.pullChanges();
                Ui.show(getView(), getString(R.string.sync_syncing));
            }
        });
        swBackgroundRing.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (bindingRing || controller == null || getContext() == null) return;
                controller.prefs().setBackgroundRing(isChecked);
                if (isChecked) {
                    if (getActivity() instanceof MainActivity) {
                        ((MainActivity) getActivity()).ensureNotificationPermission();
                    }
                    PomodoroService.start(requireContext());
                    Ui.show(getView(), getString(R.string.settings_background_ring_on));
                } else {
                    PomodoroService.stop(requireContext());
                    Ui.show(getView(), getString(R.string.settings_background_ring_off));
                }
            }
        });
        v.post(new Runnable() {
            @Override
            public void run() {
                if (getView() == null || !isAdded()) return;
                playEntrance();
            }
        });
    }

    /** 页面进入：返回标题 + 配置卡 + 状态玻璃卡 + 响铃卡 + 立即同步按钮错峰 3D 上浮，状态卡高光扫过一次。 */
    private void playEntrance() {
        if (entered || getView() == null) return;
        entered = true;
        View header = getView().findViewById(R.id.sync_header);
        View formCard = getView().findViewById(R.id.sync_form_card);
        View statusCard = getView().findViewById(R.id.sync_status_card);
        View ringCard = getView().findViewById(R.id.sync_ring_card);
        Motion.enterStagger(70L, header, formCard, statusCard, ringCard, btnSyncNow);
        if (statusCard != null) {
            statusCard.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (getView() == null) return;
                    Motion.sheen(getView().findViewById(R.id.sync_status_card), 24f);
                    if (btnSyncNow != null) Motion.sheen(btnSyncNow, 28f);
                }
            }, 140L);
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        controller = ((MainActivity) requireActivity()).controller();
        controller.addListener(this);
        if (controller.state() == null) {
            controller.refresh();
        } else {
            render();
        }
    }

    @Override
    public void onStop() {
        super.onStop();
        if (controller != null) {
            controller.removeListener(this);
        }
    }

    @Override
    public void onChanged() {
        render();
    }

    @Override
    public void onError(String message) {
        Ui.show(getView(), message);
    }

    @Override
    public void onNotice(String message) {
        Ui.show(getView(), message);
    }

    private void render() {
        if (controller == null) return;
        tvSyncStatus.setText(controller.syncStatus());
        if (tvSyncScope != null) tvSyncScope.setText(controller.syncScopeText());
        Ui.setEnabledVisible(btnSyncNow, controller.prefs().hasSavedServer());
        renderSyncEmpty();
        boolean ring = controller.prefs().backgroundRing();
        if (swBackgroundRing.isChecked() != ring) {
            bindingRing = true;
            swBackgroundRing.setChecked(ring);
            bindingRing = false;
        }
    }

    /** 图形化空状态：还没配置电脑端（SPEC §15.4） */
    private void renderSyncEmpty() {
        if (syncEmptyContainer == null) return;
        syncEmptyContainer.removeAllViews();
        if (controller.prefs().hasSavedServer()) return;
        EmptyStateView empty = new EmptyStateView(requireContext());
        empty.bind(R.drawable.empty_settings,
                getString(R.string.sync_empty),
                getString(R.string.sync_empty_action),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        etServer.requestFocus();
                        InputMethodManager imm = (InputMethodManager) requireContext()
                                .getSystemService(Context.INPUT_METHOD_SERVICE);
                        if (imm != null) {
                            imm.showSoftInput(etServer, InputMethodManager.SHOW_IMPLICIT);
                        }
                    }
                }, true);
        syncEmptyContainer.addView(empty);
    }

    private void saveConnection() {
        String server = etServer.getText().toString().trim();
        String token = etToken.getText().toString().trim();
        if (server.isEmpty()) {
            Ui.show(getView(), getString(R.string.sync_need_server));
            return;
        }
        if (server.contains("localhost") || server.contains("127.0.0.1")) {
            Ui.show(getView(), getString(R.string.sync_localhost_denied));
            return;
        }
        controller.prefs().setServer(server);
        controller.prefs().setToken(token);
        Ui.show(getView(), getString(R.string.sync_saved));
        controller.refresh();
    }
}
