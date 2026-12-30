package com.xy.promisepromise.ui;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.xy.promisepromise.MainActivity;
import com.xy.promisepromise.R;
import com.xy.promisepromise.local.RingtoneStore;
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
    private TextView tvRingtoneValue;

    /** 系统铃声选择器：挑中的 Uri 存本机扩展元数据（不进引擎状态与同步账本）。 */
    private final ActivityResultLauncher<Intent> ringtonePicker =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),
                    new ActivityResultCallback<ActivityResult>() {
                        @Override
                        public void onActivityResult(ActivityResult result) {
                            onRingtonePicked(result);
                        }
                    });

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
        tvRingtoneValue = v.findViewById(R.id.tv_ringtone_value);
        View rowRingtone = v.findViewById(R.id.row_ringtone);
        if (rowRingtone != null) {
            rowRingtone.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    openRingtonePicker();
                }
            });
        }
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
        renderRingtone();
    }

    /** 铃声行右侧显示当前选择：系统默认或铃声名。 */
    private void renderRingtone() {
        if (tvRingtoneValue == null) return;
        RingtoneStore store = controller == null ? null : new RingtoneStore(controller.localStore());
        String uri = store == null ? "" : store.load();
        if (uri == null || uri.isEmpty()) {
            tvRingtoneValue.setText(R.string.settings_ringtone_default);
            return;
        }
        String title = RingtoneStore.displayTitle(requireContext(), uri,
                store == null ? "" : store.loadTitle());
        tvRingtoneValue.setText((title == null || title.isEmpty()) ? uri : title);
    }

    /** 打开系统铃声选择器（可回到「系统默认」）。 */
    private void openRingtonePicker() {
        if (getContext() == null) return;
        try {
            Intent intent = new Intent(RingtoneManager.ACTION_RINGTONE_PICKER);
            intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION);
            intent.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true);
            intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, getString(R.string.settings_ringtone_title));
            ringtonePicker.launch(intent);
        } catch (ActivityNotFoundException e) {
            Ui.show(getView(), getString(R.string.settings_ringtone_default));
        }
    }

    /** 选择结果：系统默认记为空串（用系统通知音），其余记 Uri 字符串。 */
    private void onRingtonePicked(ActivityResult result) {
        if (controller == null) return;
        if (result.getResultCode() != Activity.RESULT_OK) return;
        Intent data = result.getData();
        if (data == null) return;
        Uri uri = data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
        Uri systemDefault = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        // 选「系统默认」时 picker 可能不返回 Uri，也可能返回 settings 授权的默认通知音
        boolean isDefault = (uri == null)
                || (systemDefault != null && systemDefault.equals(uri))
                || (uri != null && "settings".equals(uri.getAuthority())
                        && uri.getPath() != null && uri.getPath().contains("notification_sound"));
        RingtoneStore store = new RingtoneStore(controller.localStore());
        if (isDefault) {
            store.clear();
        } else {
            // 复制到本机私有目录：媒体库 Uri 的授权过期后就读不出声音
            String title = RingtoneStore.displayTitle(requireContext(), uri.toString(), "");
            String local = RingtoneStore.importToLocal(requireContext(), uri);
            store.save(local == null ? uri.toString() : local);
            store.saveTitle(title);
            try {
                requireContext().getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
                // 拿不到长期授权时仍可用本次会话内的 Uri
            }
        }
        renderRingtone();
        Ui.show(getView(), getString(R.string.settings_ringtone_saved));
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
