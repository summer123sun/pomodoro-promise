package com.xy.promisepromise.local;

import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;
import com.xy.promisepromise.model.CommittedEntry;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 今日承诺任务的显示顺序（按档案分区、按日期分键）。
 *
 * 顺序只影响界面呈现，不改动引擎里的业务状态：
 *   - 引擎 today.committed 的顺序是「提交顺序」，业务语义固定；
 *   - 对等同步按 activityId 逐条合并，协议里不携带列表顺序；
 * 所以顺序存在本机扩展元数据里（meta_<profileId>_task_order_<yyyy-MM-dd>），
 * 与 AI 复盘结果同一套分区口径：切换档案读到的是本档案自己的顺序，重置本机数据时一起清除。
 */
public final class TaskOrderStore {

    /** LocalStore 扩展元数据键前缀（分区后形如 meta_p_xxx_task_order_2026-12-30）。 */
    public static final String KEY_PREFIX = "task_order_";

    private final LocalStore store;

    public TaskOrderStore(LocalStore store) {
        this.store = store;
    }

    /** 读取某天的显示顺序（没有记录过则返回空表）。 */
    public List<String> load(String date) {
        List<String> out = new ArrayList<String>();
        if (store == null || date == null || date.isEmpty()) return out;
        String raw;
        synchronized (LocalStore.LOCK) {
            raw = store.loadMeta(KEY_PREFIX + date);
        }
        if (raw == null || raw.trim().isEmpty()) return out;
        Object parsed;
        try {
            parsed = Json.parse(raw);
        } catch (RuntimeException e) {
            return out;
        }
        if (!(parsed instanceof List)) return out;
        for (Object o : (List<?>) parsed) {
            if (o == null) continue;
            String id = String.valueOf(o);
            if (!id.isEmpty() && !out.contains(id)) out.add(id);
        }
        return out;
    }

    /** 写入某天的显示顺序（空表表示回到引擎的提交顺序）。 */
    public void save(String date, List<String> ids) {
        if (store == null || date == null || date.isEmpty()) return;
        List<Object> payload = new ArrayList<Object>();
        if (ids != null) {
            for (String id : ids) {
                if (id == null) continue;
                String trimmed = id.trim();
                if (!trimmed.isEmpty()) payload.add(trimmed);
            }
        }
        String text = JsonWriter.write(payload);
        synchronized (LocalStore.LOCK) {
            store.saveMeta(KEY_PREFIX + date, text);
        }
    }

    /**
     * 把承诺条目按已存顺序重排：顺序表里出现过的条目排在前面，其余按原顺序追加。
     * 顺序表里指向已不存在条目的 id 直接忽略。
     */
    public static List<CommittedEntry> apply(List<CommittedEntry> entries, List<String> order) {
        List<CommittedEntry> out = new ArrayList<CommittedEntry>();
        if (entries == null || entries.isEmpty()) return out;
        if (order == null || order.isEmpty()) {
            out.addAll(entries);
            return out;
        }
        LinkedHashSet<String> used = new LinkedHashSet<String>();
        for (String id : order) {
            if (id == null) continue;
            for (CommittedEntry entry : entries) {
                if (entry == null) continue;
                if (id.equals(entry.activityId) && !used.contains(id)) {
                    out.add(entry);
                    used.add(id);
                    break;
                }
            }
        }
        for (CommittedEntry entry : entries) {
            if (entry == null) continue;
            if (!used.contains(entry.activityId)) out.add(entry);
        }
        return out;
    }
}