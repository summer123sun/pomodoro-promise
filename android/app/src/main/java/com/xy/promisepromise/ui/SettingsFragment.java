package com.xy.promisepromise.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.xy.promisepromise.MainActivity;
import com.xy.promisepromise.R;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.Settings;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 设置视图：局域网同步地址与访问令牌存在本机（SharedPreferences），
 * 计时时长与音效开关走本地引擎 PUT /api/settings。
 */
public class SettingsFragment extends Fragment implements AppController.Listener {

    private AppController controller;
    private EditText etServer;
    private EditText etToken;
    private EditText etPomodoro;
    private EditText etShortBreak;
    private EditText etLongBreak;
    private EditText etLongBreakEvery;
    private EditText etBufferDays;
    private SwitchCompat swSound;
    private SwitchCompat swBackgroundRing;
    private TextView tvSyncStatus;
    private android.widget.LinearLayout syncEmptyContainer;
    private MaterialButton btnSaveServer;
    private MaterialButton btnSaveSettings;
    private MaterialButton btnSyncNow;
    private MaterialButton btnAbout;

    /** 只在首次进入时用服务端数据填充，避免刷新时覆盖用户正在输入的内容 */
    private boolean initialized;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        etServer = v.findViewById(R.id.et_server);
        etToken = v.findViewById(R.id.et_token);
        etPomodoro = v.findViewById(R.id.et_pomodoro);
        etShortBreak = v.findViewById(R.id.et_short_break);
        etLongBreak = v.findViewById(R.id.et_long_break);
        etLongBreakEvery = v.findViewById(R.id.et_long_break_every);
        etBufferDays = v.findViewById(R.id.et_buffer_days);
        swSound = v.findViewById(R.id.sw_sound);
        swBackgroundRing = v.findViewById(R.id.sw_background_ring);
        tvSyncStatus = v.findViewById(R.id.tv_sync_status);
        syncEmptyContainer = v.findViewById(R.id.sync_empty_container);
        btnSaveServer = v.findViewById(R.id.btn_save_server);
        btnSaveSettings = v.findViewById(R.id.btn_save_settings);
        btnSyncNow = v.findViewById(R.id.btn_sync_now);
        btnAbout = v.findViewById(R.id.btn_about);

        etServer.setText(controller().prefs().server());
        etToken.setText(controller().prefs().token());

        btnSaveServer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                saveConnection();
            }
        });
        btnSaveSettings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                saveTimerSettings();
            }
        });
        btnSyncNow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                controller().pullChanges();
                toast("已刷新本机数据");
            }
        });
        btnAbout.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).showAbout();
                }
            }
        });
        swBackgroundRing.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                if (controller() == null || getContext() == null) return;
                controller().prefs().setBackgroundRing(isChecked);
                if (isChecked) {
                    com.xy.promisepromise.service.PomodoroService.start(getContext());
                    toast("已开启后台响铃");
                } else {
                    com.xy.promisepromise.service.PomodoroService.stop(getContext());
                    toast("已关闭后台响铃");
                }
            }
        });
    }

    private AppController controller() {
        if (controller == null && getActivity() != null) {
            controller = ((MainActivity) getActivity()).controller();
        }
        return controller;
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
        toast(message);
    }

    @Override
    public void onNotice(String message) {
        toast(message);
    }

    private void render() {
        AppState s = controller.state();
        if (s == null) return;
        // 同步状态与后台响铃开关每次都更新（与「一次性初始化」的那几项分开）
        tvSyncStatus.setText(controller().syncStatus());
        renderSyncEmpty();
        boolean ring = controller().prefs().backgroundRing();
        if (swBackgroundRing.isChecked() != ring) swBackgroundRing.setChecked(ring);
        Settings settings = s.settings;
        if (initialized) return;
        initialized = true;
        etPomodoro.setText(String.valueOf(settings.pomodoroMinutes));
        etShortBreak.setText(String.valueOf(settings.shortBreakMinutes));
        etLongBreak.setText(String.valueOf(settings.longBreakMinutes));
        etLongBreakEvery.setText(String.valueOf(settings.longBreakEvery));
        etBufferDays.setText(String.valueOf(settings.bufferDays));
        swSound.setChecked(settings.soundEnabled);
    }

    /** 图形化空状态：还没配置服务器（SPEC §15.4） */
    private void renderSyncEmpty() {
        if (syncEmptyContainer == null) return;
        syncEmptyContainer.removeAllViews();
        boolean configured = controller.prefs().server() != null && controller.prefs().server().length() > 0;
        if (configured) return;
        EmptyStateView empty = new EmptyStateView(requireContext());
        empty.bind(R.drawable.empty_settings,
                "还没有配置服务器。填上电脑在局域网里的地址，手机就能和电脑双向同步。",
                "填写服务器地址",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        etServer.requestFocus();
                    }
                });
        syncEmptyContainer.addView(empty);
    }

    private void saveConnection() {
        String server = etServer.getText().toString().trim();
        String token = etToken.getText().toString().trim();
        if (server.isEmpty()) {
            toast("请填写服务器地址");
            return;
        }
        if (server.contains("localhost") || server.contains("127.0.0.1")) {
            toast("手机访问不到电脑的 localhost，请填电脑的局域网 IP");
            return;
        }
        controller.prefs().setServer(server);
        controller.prefs().setToken(token);
        toast("同步设置已保存");
        controller.refresh();
    }

    private void saveTimerSettings() {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("pomodoroMinutes", intOf(etPomodoro, 25));
        body.put("shortBreakMinutes", intOf(etShortBreak, 5));
        body.put("longBreakMinutes", intOf(etLongBreak, 20));
        body.put("longBreakEvery", intOf(etLongBreakEvery, 4));
        body.put("bufferDays", intOf(etBufferDays, 10));
        body.put("soundEnabled", swSound.isChecked());
        controller.write("PUT", "/api/settings", body);
    }

    private static int intOf(EditText field, int fallback) {
        try {
            return Integer.parseInt(field.getText().toString().trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void toast(String message) {
        if (message == null || message.isEmpty()) return;
        if (getContext() == null) return;
        Toast.makeText(getContext(), message, Toast.LENGTH_LONG).show();
    }
}
