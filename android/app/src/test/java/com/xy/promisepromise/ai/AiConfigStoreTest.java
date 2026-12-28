package com.xy.promisepromise.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

/** AI 配置读写的单测（设备级存储，独立于业务状态与档案分区）。 */
public class AiConfigStoreTest {

    /** 内存版存储（与 Android SharedPreferences 同一套键值规则）。 */
    private static final class MemStore implements AiConfigStore.Persistence {
        final Map<String, String> strings = new LinkedHashMap<String, String>();
        final Map<String, Boolean> bools = new LinkedHashMap<String, Boolean>();

        @Override
        public String getString(String key, String def) {
            String v = strings.get(key);
            return (v == null) ? def : v;
        }

        @Override
        public void putString(String key, String value) {
            strings.put(key, value == null ? "" : value);
        }

        @Override
        public boolean getBoolean(String key, boolean def) {
            Boolean v = bools.get(key);
            return (v == null) ? def : v.booleanValue();
        }

        @Override
        public void putBoolean(String key, boolean value) {
            bools.put(key, Boolean.valueOf(value));
        }
    }

    @Test
    public void 没有配置时返回空配置() {
        AiConfig config = new AiConfigStore(new MemStore()).load();
        assertFalse(config.isConfigured());
        assertEquals("", config.baseUrl);
        assertEquals("", config.model);
        assertEquals("", config.apiKey);
        assertFalse(config.allowPlaintextHttp);
        assertEquals(AiConfig.DEFAULT_TIMEOUT_SECONDS, config.timeoutSeconds);
    }

    @Test
    public void 保存后可以原样读回() {
        MemStore mem = new MemStore();
        AiConfigStore store = new AiConfigStore(mem);
        store.save(new AiConfig("https://api.example.com/v1/", "demo-model", "sk-secret",
                true, 90, "系统提示"));
        AiConfig config = store.load();
        assertTrue(config.isConfigured());
        assertEquals("https://api.example.com/v1", config.baseUrl);
        assertEquals("demo-model", config.model);
        assertEquals("sk-secret", config.apiKey);
        assertTrue(config.allowPlaintextHttp);
        assertEquals(90, config.timeoutSeconds);
        assertEquals("系统提示", config.systemPrompt);
    }

    @Test
    public void 超时超出区间时收敛到边界() {
        MemStore mem = new MemStore();
        AiConfigStore store = new AiConfigStore(mem);
        store.save(new AiConfig("https://x/v1", "m", "k", false, 1, ""));
        assertEquals(AiConfig.MIN_TIMEOUT_SECONDS, store.load().timeoutSeconds);
        store.save(new AiConfig("https://x/v1", "m", "k", false, 9999, ""));
        assertEquals(AiConfig.MAX_TIMEOUT_SECONDS, store.load().timeoutSeconds);
    }

    @Test
    public void 明文地址判定与放行开关() {
        AiConfig plain = new AiConfig("http://192.168.1.10:11434/v1", "m", "k", false, 30, "");
        assertTrue(plain.isPlaintext());
        assertTrue(plain.isPlaintextBlocked());
        AiConfig allowed = new AiConfig("http://192.168.1.10:11434/v1", "m", "k", true, 30, "");
        assertFalse(allowed.isPlaintextBlocked());
        AiConfig secure = new AiConfig("https://api.example.com/v1", "m", "k", false, 30, "");
        assertFalse(secure.isPlaintext());
        assertFalse(secure.isPlaintextBlocked());
    }

    @Test
    public void 隐私说明标记读写() {
        MemStore mem = new MemStore();
        AiConfigStore store = new AiConfigStore(mem);
        assertFalse(store.privacyAcknowledged());
        store.setPrivacyAcknowledged(true);
        assertTrue(store.privacyAcknowledged());
    }

    @Test
    public void 接口地址补全为对话补全地址() {
        AiConfig config = new AiConfig("https://api.example.com/v1", "m", "k", false, 30, "");
        assertEquals("https://api.example.com/v1/chat/completions", config.chatCompletionsUrl());
    }
}
