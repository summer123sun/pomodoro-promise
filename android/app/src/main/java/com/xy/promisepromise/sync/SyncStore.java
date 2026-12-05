package com.xy.promisepromise.sync;

import android.content.Context;
import android.content.SharedPreferences;

import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 本地缓存 + 待推送队列（SPEC §14.8）。
 *
 * 全部存 SharedPreferences：**不引入 Room**，零新依赖。
 * 缓存里放的是最近一次成功同步的**完整 state JSON**（离线时用它渲染界面）；
 * 队列里放的是「带时间戳的本地改动」，等联网后推给服务端。
 */
public final class SyncStore {

    private static final String FILE = "pomodoro_promise_sync";
    private static final String KEY_STATE = "cached_state";
    private static final String KEY_QUEUE = "pending_queue";
    private static final String KEY_REV = "last_rev";
    private static final String KEY_LAST_SYNC = "last_sync_at";

    private final SharedPreferences sp;

    public SyncStore(Context context) {
        this.sp = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** 最近一次成功同步的完整 state JSON（离线时用它渲染界面） */
    public String cachedState() {
        String v = sp.getString(KEY_STATE, "");
        return v == null ? "" : v;
    }

    public void saveState(String json) {
        sp.edit().putString(KEY_STATE, json == null ? "" : json).apply();
    }

    /** 待推送队列（元素：{path, value, updatedAt, fieldUpdatedAt}） */
    public List<Map<String, Object>> pending() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        String raw = sp.getString(KEY_QUEUE, "");
        if (raw == null || raw.isEmpty()) return out;
        try {
            Object parsed = Json.parse(raw);
            if (parsed instanceof List) {
                for (Object o : (List<?>) parsed) {
                    if (o instanceof Map) out.add(castMap(o));
                }
            }
        } catch (RuntimeException e) {
            out.clear();
        }
        return out;
    }

    public void savePending(List<Map<String, Object>> queue) {
        sp.edit().putString(KEY_QUEUE, JsonWriter.write(queue)).apply();
    }

    /** 入队；同一 path 只保留最后一条（后写的覆盖先写的）。 */
    public void enqueue(Map<String, Object> change) {
        List<Map<String, Object>> queue = pending();
        String path = String.valueOf(change.get("path"));
        for (int i = queue.size() - 1; i >= 0; i--) {
            Object p = queue.get(i).get("path");
            if (path.equals(String.valueOf(p))) queue.remove(i);
        }
        queue.add(change);
        savePending(queue);
    }

    public int pendingCount() {
        return pending().size();
    }

    public long lastRev() {
        return sp.getLong(KEY_REV, 0L);
    }

    public void setLastRev(long rev) {
        sp.edit().putLong(KEY_REV, rev).apply();
    }

    public String lastSyncAt() {
        String v = sp.getString(KEY_LAST_SYNC, "");
        return v == null ? "" : v;
    }

    public void setLastSyncAt(String iso) {
        sp.edit().putString(KEY_LAST_SYNC, iso == null ? "" : iso).apply();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object o) {
        return (Map<String, Object>) o;
    }
}
