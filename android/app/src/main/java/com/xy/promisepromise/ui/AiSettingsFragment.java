package com.xy.promisepromise.ui;

import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.xy.promisepromise.R;
import com.xy.promisepromise.ai.AiClient;
import com.xy.promisepromise.ai.AiConfig;
import com.xy.promisepromise.ai.AiConfigStore;
import com.xy.promisepromise.ai.AiException;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 「AI 分析设置」子页（需求 §1.1）。
 *
 * 配置项：接口地址（Base URL）、模型名、API Key（掩码输入、不回显）、
 * 高级项（允许明文 HTTP、请求超时秒数、System 提示词）、测试连接与保存。
 *
 * 存储：独立 SharedPreferences 文件 pomodoro_promise_ai（设备级），
 * 与业务状态、档案分区和对等同步账本都无关，配置不会随同步分发。
 *
 * 安全约定：API Key 只写进本机配置文件与鉴权请求头，不进日志、不进错误提示、不在界面回显。
 */
public class AiSettingsFragment extends Fragment {

    /** 已保存密钥时的掩码占位（界面不回显明文）。 */
    private static final String KEY_MASK = "••••••••";

    private AiConfigStore store;
    private EditText etBaseUrl;
    private EditText etModel;
    private EditText etApiKey;
    private EditText etTimeout;
    private EditText etSystemPrompt;
    private TextView tvKeyState;
    private TextView tvPlaintextWarning;
    private TextView tvStatus;
    private SwitchCompat swPlaintext;
    private MaterialButton btnTest;
    private MaterialButton btnSave;

    /** 已保存的 API Key（界面只显示掩码，保存时原样带回）。 */
    private String savedApiKey = "";
    /** 密钥输入框是否被改动过（未改动时保存沿用已保存的密钥）。 */
    private boolean apiKeyEdited;
    /** 明文 HTTP 开关的当前值（与开关状态同步，用于持续风险提示）。 */
    private boolean allowPlaintext;
    /** 开关回填标记（避免程序化设置触发二次确认）。 */
    private boolean bindingPlaintext;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean testing;
    private boolean entered;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_ai_settings, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        v.findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                getParentFragmentManager().popBackStack();
            }
        });
        ((TextView) v.findViewById(R.id.tv_subpage_title)).setText(R.string.ai_settings_title);

        etBaseUrl = v.findViewById(R.id.et_ai_base_url);
        etModel = v.findViewById(R.id.et_ai_model);
        etApiKey = v.findViewById(R.id.et_ai_api_key);
        etTimeout = v.findViewById(R.id.et_ai_timeout);
        etSystemPrompt = v.findViewById(R.id.et_ai_system_prompt);
        tvKeyState = v.findViewById(R.id.tv_ai_key_state);
        tvPlaintextWarning = v.findViewById(R.id.tv_ai_plaintext_warning);
        tvStatus = v.findViewById(R.id.tv_ai_status);
        swPlaintext = v.findViewById(R.id.sw_ai_plaintext);
        btnTest = v.findViewById(R.id.btn_ai_test);
        btnSave = v.findViewById(R.id.btn_ai_save);

        store = new AiConfigStore(requireContext().getApplicationContext());
        bindConfig(store.load());

        etApiKey.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                apiKeyEdited = true;
            }
        });

        swPlaintext.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                if (bindingPlaintext) return;
                if (!isChecked) {
                    allowPlaintext = false;
                    updatePlaintextWarning();
                    return;
                }
                // 明文 HTTP 需要二次确认：确认前先回滚开关状态
                bindingPlaintext = true;
                swPlaintext.setChecked(false);
                bindingPlaintext = false;
                confirmPlaintext();
            }
        });

        btnSave.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                saveConfig();
            }
        });
        btnTest.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                testConnection();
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

    /** 页面进入：标题 + 配置卡 + 状态卡错峰上浮。 */
    private void playEntrance() {
        if (entered || getView() == null) return;
        entered = true;
        Motion.enterStagger(70L, getView().findViewById(R.id.ai_header),
                getView().findViewById(R.id.ai_form_card), getView().findViewById(R.id.ai_status_card));
    }

    /** 回填已保存的配置（密钥以掩码显示，明文不落界面）。 */
    private void bindConfig(AiConfig config) {
        if (config == null) config = AiConfig.empty();
        etBaseUrl.setText(config.baseUrl);
        etModel.setText(config.model);
        etTimeout.setText(String.valueOf(config.timeoutSeconds));
        etSystemPrompt.setText(config.systemPrompt);
        savedApiKey = config.apiKey;
        apiKeyEdited = false;
        if (savedApiKey.isEmpty()) {
            etApiKey.setText("");
            tvKeyState.setText(R.string.ai_settings_key_empty);
        } else {
            etApiKey.setText(KEY_MASK);
            tvKeyState.setText(R.string.ai_settings_key_saved);
        }
        allowPlaintext = config.allowPlaintextHttp;
        bindingPlaintext = true;
        swPlaintext.setChecked(allowPlaintext);
        bindingPlaintext = false;
        updatePlaintextWarning();
    }

    /** 明文 HTTP 开启时持续显示风险提示。 */
    private void updatePlaintextWarning() {
        if (tvPlaintextWarning == null) return;
        tvPlaintextWarning.setVisibility(allowPlaintext ? View.VISIBLE : View.GONE);
    }

    /** 明文 HTTP 的二次确认。 */
    private void confirmPlaintext() {
        if (!isAdded()) return;
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.ai_settings_plaintext_confirm_title)
                .setMessage(R.string.ai_settings_plaintext_confirm_message)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.ai_settings_plaintext_confirm_ok,
                        new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface dialog, int which) {
                                allowPlaintext = true;
                                bindingPlaintext = true;
                                swPlaintext.setChecked(true);
                                bindingPlaintext = false;
                                updatePlaintextWarning();
                            }
                        })
                .show();
    }

    /**
     * 读取界面上的配置。
     *
     * @return 合法的配置；不合法时返回 null 并给出提示。
     */
    private AiConfig collectConfig() {
        String baseUrl = AiConfig.normalizeBaseUrl(etBaseUrl.getText().toString());
        String model = etModel.getText().toString().trim();
        if (baseUrl.isEmpty()) {
            Ui.show(getView(), getString(R.string.ai_settings_need_base_url));
            return null;
        }
        if (model.isEmpty()) {
            Ui.show(getView(), getString(R.string.ai_settings_need_model));
            return null;
        }
        if (baseUrl.regionMatches(true, 0, "http://", 0, "http://".length()) && !allowPlaintext) {
            Ui.show(getView(), getString(R.string.ai_settings_need_https));
            return null;
        }
        int timeout = AiConfig.DEFAULT_TIMEOUT_SECONDS;
        String timeoutText = etTimeout.getText().toString().trim();
        if (!timeoutText.isEmpty()) {
            try {
                timeout = Integer.parseInt(timeoutText);
            } catch (NumberFormatException e) {
                Ui.show(getView(), getString(R.string.ai_settings_timeout_invalid));
                return null;
            }
            if (timeout < AiConfig.MIN_TIMEOUT_SECONDS || timeout > AiConfig.MAX_TIMEOUT_SECONDS) {
                Ui.show(getView(), getString(R.string.ai_settings_timeout_invalid));
                return null;
            }
        }
        String key;
        if (apiKeyEdited) {
            String typed = etApiKey.getText().toString();
            key = KEY_MASK.equals(typed) ? savedApiKey : typed.trim();
        } else {
            key = savedApiKey;
        }
        String prompt = etSystemPrompt.getText().toString().trim();
        return new AiConfig(baseUrl, model, key, allowPlaintext, timeout, prompt);
    }

    /** 保存配置。 */
    private void saveConfig() {
        AiConfig config = collectConfig();
        if (config == null) return;
        store.save(config);
        savedApiKey = config.apiKey;
        apiKeyEdited = false;
        etApiKey.setText(savedApiKey.isEmpty() ? "" : KEY_MASK);
        tvKeyState.setText(savedApiKey.isEmpty()
                ? getString(R.string.ai_settings_key_empty) : getString(R.string.ai_settings_key_saved));
        tvStatus.setText(R.string.ai_settings_saved);
        Ui.show(getView(), getString(R.string.ai_settings_saved));
    }

    /** 测试连接：用界面上的配置发一次最小请求（后台线程执行）。 */
    private void testConnection() {
        if (testing) return;
        final AiConfig config = collectConfig();
        if (config == null) return;
        testing = true;
        Ui.setEnabledVisible(btnTest, false);
        tvStatus.setText(R.string.ai_settings_testing);
        executor.execute(new Runnable() {
            @Override
            public void run() {
                String message;
                boolean ok = false;
                try {
                    String reply = new AiClient().requestCompletion(config, "只回复 OK。", "只回复 OK。");
                    message = getString(R.string.ai_settings_test_ok, excerpt(reply));
                    ok = true;
                } catch (AiException e) {
                    message = getString(R.string.ai_settings_test_failed, e.getMessage());
                } catch (RuntimeException e) {
                    message = getString(R.string.ai_settings_test_failed, getString(R.string.ai_review_error_generic));
                }
                final String text = message;
                final boolean success = ok;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        testing = false;
                        if (!isAdded() || getView() == null) return;
                        Ui.setEnabledVisible(btnTest, true);
                        tvStatus.setText(text);
                        if (success) {
                            Motion.sheen(btnTest, 24f);
                        }
                    }
                });
            }
        });
    }

    /** 模型回复摘录（界面只显示前一小段）。 */
    private static String excerpt(String reply) {
        if (reply == null) return "";
        String text = reply.trim().replace('\n', ' ');
        if (text.length() > 40) text = text.substring(0, 40) + "…";
        return text;
    }

    @Override
    public void onDestroy() {
        // 线程池随 Fragment 生命周期结束：视图重建（onDestroyView）不关闭，避免返回后再进来无法测试连接
        executor.shutdownNow();
        super.onDestroy();
    }
}
