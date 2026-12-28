package com.xy.promisepromise.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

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
 * 计时设置子页：番茄钟 / 短休息 / 长休息 / 长休息间隔 / 缓冲区天数 / 音效，
 * 保存走本地引擎 PUT /api/settings（校验范围由本地引擎负责）。
 */
public class TimerSettingsFragment extends Fragment implements AppController.Listener {

    private AppController controller;
    private EditText etPomodoro;
    private EditText etShortBreak;
    private EditText etLongBreak;
    private EditText etLongBreakEvery;
    private EditText etBufferDays;
    private SwitchCompat swSound;
    private MaterialButton btnSaveSettings;

    /** 只在首次进入时用本机数据填充，避免刷新时覆盖用户正在输入的内容 */
    private boolean initialized;
    private boolean savePending;
    private boolean entered;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_timer_settings, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        v.findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                getParentFragmentManager().popBackStack();
            }
        });
        ((android.widget.TextView) v.findViewById(R.id.tv_subpage_title)).setText(R.string.timer_title);
        etPomodoro = v.findViewById(R.id.et_pomodoro);
        etShortBreak = v.findViewById(R.id.et_short_break);
        etLongBreak = v.findViewById(R.id.et_long_break);
        etLongBreakEvery = v.findViewById(R.id.et_long_break_every);
        etBufferDays = v.findViewById(R.id.et_buffer_days);
        swSound = v.findViewById(R.id.sw_sound);
        btnSaveSettings = v.findViewById(R.id.btn_save_settings);
        btnSaveSettings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                saveTimerSettings();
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

    /** 页面进入：返回标题 + 表单卡 + 保存主按钮错峰 3D 上浮，主按钮高光扫过一次（尊重系统动画开关）。 */
    private void playEntrance() {
        if (entered || getView() == null) return;
        entered = true;
        Motion.enterStagger(70L, getView().findViewById(R.id.timer_header),
                getView().findViewById(R.id.timer_form_card), btnSaveSettings);
        if (btnSaveSettings != null) {
            btnSaveSettings.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (getView() == null) return;
                    Motion.sheen(btnSaveSettings, 28f);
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
        if (savePending) {
            savePending = false;
            Ui.show(getView(), getString(R.string.timer_saved));
        }
    }

    @Override
    public void onError(String message) {
        savePending = false;
        Ui.show(getView(), message);
    }

    @Override
    public void onNotice(String message) {
        Ui.show(getView(), message);
    }

    private void render() {
        AppState s = controller.state();
        if (s == null || initialized) return;
        initialized = true;
        Settings settings = s.settings;
        etPomodoro.setText(String.valueOf(settings.pomodoroMinutes));
        etShortBreak.setText(String.valueOf(settings.shortBreakMinutes));
        etLongBreak.setText(String.valueOf(settings.longBreakMinutes));
        etLongBreakEvery.setText(String.valueOf(settings.longBreakEvery));
        etBufferDays.setText(String.valueOf(settings.bufferDays));
        swSound.setChecked(settings.soundEnabled);
    }

    private void saveTimerSettings() {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("pomodoroMinutes", intOf(etPomodoro, 25));
        body.put("shortBreakMinutes", intOf(etShortBreak, 5));
        body.put("longBreakMinutes", intOf(etLongBreak, 20));
        body.put("longBreakEvery", intOf(etLongBreakEvery, 4));
        body.put("bufferDays", intOf(etBufferDays, 10));
        body.put("soundEnabled", swSound.isChecked());
        savePending = true;
        controller.write("PUT", "/api/settings", body);
    }

    private static int intOf(EditText field, int fallback) {
        try {
            return Integer.parseInt(field.getText().toString().trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
