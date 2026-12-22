package com.xy.promisepromise.local;

import android.content.Context;
import android.content.SharedPreferences;

import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;

import java.util.Map;

/**
 * 本机状态持久化（零新依赖，SharedPreferences 存一份完整 state JSON）。
 * 业务状态只保存在本机；对等同步的元数据另存扩展键。
 */
public final class LocalStore {

    /** 进程内串行锁：AppController 与 PomodoroService 共用同一份状态。 */
    public static final Object LOCK = new Object();

    private static final String FILE = "pomodoro_promise_local";
    private static final String KEY_STATE = "state_json";
    private static final String KEY_LAST_SYNC = "last_sync_at";

    public interface Persistence {
        String load();

        void save(String value);

        String loadMeta(String key);

        void saveMeta(String key, String value);

        /** 清空本机状态与全部元数据（账号与同步设置不在本文件内，不受影响）。 */
        void clear();
    }

    private final Persistence persistence;

    public LocalStore(Context context) {
        this(new PrefsPersistence(context));
    }

    public LocalStore(Persistence persistence) {
        this.persistence = persistence;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> loadState() {
        String raw = persistence.load();
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            Object parsed = Json.parse(raw);
            return (parsed instanceof Map) ? (Map<String, Object>) parsed : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    public void saveState(Map<String, Object> state) {
        persistence.save(JsonWriter.write(state));
    }

    /** 读取扩展元数据键（对等账本等，与业务状态分开存放）。 */
    public String loadMeta(String key) {
        String v = persistence.loadMeta(key);
        return v == null ? "" : v;
    }

    public void saveMeta(String key, String value) {
        persistence.saveMeta(key, value == null ? "" : value);
    }

    public String lastSyncAt() {
        String v = persistence.loadMeta(KEY_LAST_SYNC);
        return v == null ? "" : v;
    }

    public void setLastSyncAt(String iso) {
        persistence.saveMeta(KEY_LAST_SYNC, iso == null ? "" : iso);
    }

    /** 清空本机状态、同步账本与上次同步时间。 */
    public void clear() {
        persistence.clear();
    }

    private static final class PrefsPersistence implements Persistence {
        private final SharedPreferences sp;

        PrefsPersistence(Context context) {
            this.sp = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
        }

        @Override
        public String load() {
            String v = sp.getString(KEY_STATE, "");
            return v == null ? "" : v;
        }

        @Override
        public void save(String value) {
            sp.edit().putString(KEY_STATE, value == null ? "" : value).commit();
        }

        @Override
        public String loadMeta(String key) {
            String v = sp.getString(key, "");
            return v == null ? "" : v;
        }

        @Override
        public void saveMeta(String key, String value) {
            sp.edit().putString(key, value == null ? "" : value).commit();
        }

        @Override
        public void clear() {
            sp.edit().clear().commit();
        }
    }
}
