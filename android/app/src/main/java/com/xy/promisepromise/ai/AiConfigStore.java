package com.xy.promisepromise.ai;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * AI 配置持久化（设备级独立 SharedPreferences 文件 {@value #FILE}）。
 *
 * 依据需求 §1.1：配置独立于业务状态与档案分区，也不参与对等同步分发
 * （对等同步只走 LocalStore 的状态与账本键空间，本文件不在其中）。
 *
 * 存储抽象做成接口，便于 JVM 单元测试在无 Android 环境下读写同一套键值规则。
 */
public final class AiConfigStore {

    /** 独立配置文件名（与业务状态文件 pomodoro_promise_local、账号文件 pomodoro_promise_account 分离）。 */
    public static final String FILE = "pomodoro_promise_ai";

    private static final String KEY_BASE_URL = "ai_base_url";
    private static final String KEY_MODEL = "ai_model";
    private static final String KEY_API_KEY = "ai_api_key";
    private static final String KEY_ALLOW_PLAINTEXT = "ai_allow_plaintext_http";
    private static final String KEY_TIMEOUT_SECONDS = "ai_timeout_seconds";
    private static final String KEY_SYSTEM_PROMPT = "ai_system_prompt";
    /** 隐私说明已确认标记（设备级，一次性确认后不再重复询问）。 */
    private static final String KEY_PRIVACY_ACK = "ai_privacy_ack";

    /** 存储抽象（纯 Java 接口，便于 JVM 单元测试）。 */
    public interface Persistence {
        String getString(String key, String def);

        void putString(String key, String value);

        boolean getBoolean(String key, boolean def);

        void putBoolean(String key, boolean value);
    }

    private final Persistence persistence;

    public AiConfigStore(Context context) {
        this(new PrefsPersistence(context));
    }

    public AiConfigStore(Persistence persistence) {
        this.persistence = persistence;
    }

    /** 读取当前配置（缺项回落默认值，不抛出）。 */
    public AiConfig load() {
        String baseUrl = persistence.getString(KEY_BASE_URL, "");
        String model = persistence.getString(KEY_MODEL, "");
        String key = persistence.getString(KEY_API_KEY, "");
        boolean plaintext = persistence.getBoolean(KEY_ALLOW_PLAINTEXT, false);
        int timeout = parseInt(persistence.getString(KEY_TIMEOUT_SECONDS, ""), AiConfig.DEFAULT_TIMEOUT_SECONDS);
        String prompt = persistence.getString(KEY_SYSTEM_PROMPT, "");
        return new AiConfig(baseUrl, model, key, plaintext, timeout, prompt);
    }

    /** 保存配置（整体覆盖；空字段回落默认值）。 */
    public void save(AiConfig config) {
        AiConfig c = (config == null) ? AiConfig.empty() : config;
        persistence.putString(KEY_BASE_URL, c.baseUrl);
        persistence.putString(KEY_MODEL, c.model);
        persistence.putString(KEY_API_KEY, c.apiKey);
        persistence.putBoolean(KEY_ALLOW_PLAINTEXT, c.allowPlaintextHttp);
        persistence.putString(KEY_TIMEOUT_SECONDS, String.valueOf(c.timeoutSeconds));
        persistence.putString(KEY_SYSTEM_PROMPT, c.systemPrompt);
    }

    /** 隐私说明是否已确认（设备级一次性确认）。 */
    public boolean privacyAcknowledged() {
        return persistence.getBoolean(KEY_PRIVACY_ACK, false);
    }

    /** 记录隐私说明已确认。 */
    public void setPrivacyAcknowledged(boolean acknowledged) {
        persistence.putBoolean(KEY_PRIVACY_ACK, acknowledged);
    }

    private static int parseInt(String raw, int def) {
        if (raw == null) return def;
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** SharedPreferences 实现（应用私有模式）。 */
    private static final class PrefsPersistence implements Persistence {
        private final SharedPreferences sp;

        PrefsPersistence(Context context) {
            this.sp = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
        }

        @Override
        public String getString(String key, String def) {
            String v = sp.getString(key, def);
            return (v == null) ? def : v;
        }

        @Override
        public void putString(String key, String value) {
            sp.edit().putString(key, value == null ? "" : value).apply();
        }

        @Override
        public boolean getBoolean(String key, boolean def) {
            return sp.getBoolean(key, def);
        }

        @Override
        public void putBoolean(String key, boolean value) {
            sp.edit().putBoolean(key, value).apply();
        }
    }
}
