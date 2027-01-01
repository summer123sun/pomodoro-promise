package com.xy.promisepromise.local;

import android.content.Context;
import android.content.SharedPreferences;

import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 本机状态持久化（零新依赖，SharedPreferences 存一份完整 state JSON）。
 * 业务状态按档案分区保存：每个档案一个分区键，两个档案的记录互不可见、互不覆盖；
 * 对等同步账本与上次同步时间同样按档案分区，档案之间的账本互不影响。
 *
 * 分区键规则：
 *   业务状态   state_&lt;profileId&gt;
 *   扩展元数据 meta_&lt;profileId&gt;_&lt;metaKey&gt;（如 meta_p_..._peer_ledger）
 * 尚未建立档案时（scope 为空）沿用旧键 state_json 与裸 meta 键，
 * 保证既有单测与升级前的键语义不变。
 */
public final class LocalStore {

    public static final Object LOCK = new Object();

    private static final String FILE = "pomodoro_promise_local";
    /** 旧版（未分区）业务状态键：升级后迁移进默认档案分区。 */
    public static final String LEGACY_STATE_KEY = "state_json";
    private static final String KEY_LAST_SYNC = "last_sync_at";

    /** 可选能力：键空间枚举与删除（档案分区清理与旧数据迁移依赖它）。 */
    public interface KeySpace {
        Set<String> keys();

        void remove(String key);
    }

    public interface Persistence {
        String load();

        void save(String value);

        String loadMeta(String key);

        void saveMeta(String key, String value);

        /** 清空本机状态与全部元数据（账号与同步设置不在本文件内，不受影响）。 */
        void clear();
    }

    private final Persistence persistence;

    /** 当前档案 id（空串 = 未分区，沿用旧键空间）。 */
    private String scope = "";

    public LocalStore(Context context) {
        this(new PrefsPersistence(context));
    }

    public LocalStore(Persistence persistence) {
        this.persistence = persistence;
    }

    /** 切换档案分区；空串表示回到未分区（旧键空间）。 */
    public void setScope(String profileId) {
        this.scope = (profileId == null) ? "" : profileId.trim();
    }

    /** 当前档案 id（空串 = 未分区）。 */
    public String scope() {
        return scope;
    }

    /** 业务状态键：分区态 state_&lt;profileId&gt;，未分区态沿用 state_json。 */
    public String stateKey() {
        return scope.isEmpty() ? LEGACY_STATE_KEY : scopedStateKey(scope);
    }

    /** 扩展元数据键：分区态 meta_&lt;profileId&gt;_&lt;key&gt;，未分区态沿用裸键。 */
    public String metaKey(String key) {
        return scope.isEmpty() ? key : scopedMetaKey(scope, key);
    }

    /** 分区状态键（静态规则，供迁移与测试复用）。 */
    public static String scopedStateKey(String profileId) {
        return "state_" + profileId;
    }

    /** 分区元数据键（静态规则，供迁移与测试复用）。 */
    public static String scopedMetaKey(String profileId, String metaKey) {
        return "meta_" + profileId + "_" + metaKey;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> loadState() {
        String raw = scope.isEmpty() ? persistence.load() : persistence.loadMeta(stateKey());
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            Object parsed = Json.parse(raw);
            return (parsed instanceof Map) ? (Map<String, Object>) parsed : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    public void saveState(Map<String, Object> state) {
        String value = JsonWriter.write(state);
        if (scope.isEmpty()) {
            persistence.save(value);
        } else {
            persistence.saveMeta(stateKey(), value);
        }
    }

    /** 读取扩展元数据键（对等账本等，与业务状态分开存放）。 */
    public String loadMeta(String key) {
        String v = persistence.loadMeta(metaKey(key));
        return v == null ? "" : v;
    }

    public void saveMeta(String key, String value) {
        persistence.saveMeta(metaKey(key), value == null ? "" : value);
    }

    public String lastSyncAt() {
        String v = persistence.loadMeta(metaKey(KEY_LAST_SYNC));
        return v == null ? "" : v;
    }

    public void setLastSyncAt(String iso) {
        persistence.saveMeta(metaKey(KEY_LAST_SYNC), iso == null ? "" : iso);
    }

    /** 清空当前档案的业务状态与元数据（未分区时清空整个文件）。 */
    public void clear() {
        if (scope.isEmpty()) {
            persistence.clear();
            return;
        }
        if (persistence instanceof KeySpace) {
            KeySpace ks = (KeySpace) persistence;
            Set<String> keys = new LinkedHashSet<String>(ks.keys());
            for (String key : keys) {
                if (belongsToScope(key)) ks.remove(key);
            }
            return;
        }
        persistence.saveMeta(stateKey(), "");
        persistence.saveMeta(metaKey("peer_ledger"), "");
        persistence.saveMeta(KEY_LAST_SYNC, "");
    }

    /** 键空间枚举（存储实现支持时返回全部键，否则返回空集）。 */
    public Set<String> keys() {
        if (persistence instanceof KeySpace) {
            return new LinkedHashSet<String>(((KeySpace) persistence).keys());
        }
        return new LinkedHashSet<String>();
    }

    /**
     * 把旧版键空间（state_json 与全部既有 meta 键）归入指定档案分区：
     * 只补齐分区里缺失的键，不覆盖分区内已有数据；复制完成后删除旧键。
     * 迁移幂等：重复调用不会改变已经归入的结果。
     */
    public void adoptLegacyInto(String profileId) {
        if (profileId == null || profileId.isEmpty()) return;
        if (!(persistence instanceof KeySpace)) return;
        KeySpace ks = (KeySpace) persistence;
        Set<String> keys = new LinkedHashSet<String>(ks.keys());

        String legacyState = persistence.load();
        if (legacyState != null && !legacyState.trim().isEmpty()) {
            String target = scopedStateKey(profileId);
            String existing = persistence.loadMeta(target);
            if (existing == null || existing.trim().isEmpty()) {
                persistence.saveMeta(target, legacyState);
            }
        }

        for (String key : keys) {
            if (LEGACY_STATE_KEY.equals(key)) continue;
            if (isScopedKey(key)) continue;
            String value = persistence.loadMeta(key);
            if (value == null || value.trim().isEmpty()) continue;
            String target = scopedMetaKey(profileId, key);
            String existing = persistence.loadMeta(target);
            if (existing == null || existing.trim().isEmpty()) {
                persistence.saveMeta(target, value);
            }
        }

        for (String key : keys) {
            if (isScopedKey(key)) continue;
            ks.remove(key);
        }
    }

    /**
     * 清理旧版未分区键：迁移完成后旧键已无来源，留在文件里只会让后续版本误读
     * （旧版未分区状态与分区状态是两个数据源）。
     */
    public void discardLegacyKeys() {
        if (!(persistence instanceof KeySpace)) return;
        KeySpace ks = (KeySpace) persistence;
        for (String key : new LinkedHashSet<String>(ks.keys())) {
            if (isScopedKey(key)) continue;
            ks.remove(key);
        }
    }

    /** 是否为分区键（分区态业务状态与分区态元数据）。 */
    private static boolean isScopedKey(String key) {
        if (key == null) return false;
        if (LEGACY_STATE_KEY.equals(key)) return false;
        return key.startsWith("meta_") || key.startsWith("state_");
    }

    /** 键是否属于当前档案分区。 */
    private boolean belongsToScope(String key) {
        if (key == null) return false;
        if (key.equals(stateKey())) return true;
        return !scope.isEmpty() && key.startsWith("meta_" + scope + "_");
    }

    private static final class PrefsPersistence implements Persistence, KeySpace {
        private final SharedPreferences sp;

        PrefsPersistence(Context context) {
            this.sp = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
        }

        @Override
        public String load() {
            String v = sp.getString(LEGACY_STATE_KEY, "");
            return v == null ? "" : v;
        }

        @Override
        public void save(String value) {
            // apply()：同步更新内存态、异步落盘（同进程随后的读取立刻拿到新值），
            // 不阻塞主线程（差别只在进程被强杀时可能丢最后一次写）
            sp.edit().putString(LEGACY_STATE_KEY, value == null ? "" : value).apply();
        }

        @Override
        public String loadMeta(String key) {
            String v = sp.getString(key, "");
            return v == null ? "" : v;
        }

        @Override
        public void saveMeta(String key, String value) {
            sp.edit().putString(key, value == null ? "" : value).apply();
        }

        @Override
        public void clear() {
            sp.edit().clear().apply();
        }

        @Override
        public Set<String> keys() {
            return sp.getAll().keySet();
        }

        @Override
        public void remove(String key) {
            sp.edit().remove(key).apply();
        }
    }
}
