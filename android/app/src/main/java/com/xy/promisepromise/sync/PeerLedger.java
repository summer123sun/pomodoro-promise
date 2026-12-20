package com.xy.promisepromise.sync;

import com.xy.promisepromise.engine.Rules;
import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * 对等同步账本：meta[path] = 实体信封 { value, updatedAt, fieldUpdatedAt }。
 *   - value 为业务字段对象：实体存在；
 *   - value 为 null：删除墓碑（删除能传播到对端）。
 * 每次本地状态写入后由 recordState 按字段与账本比较，仅给变化字段打时间戳；
 * 同步合并后的快照由 replaceMerged 整体覆盖账本（不打新时间戳）。
 * 与 Windows PomodoroPromise.Domain.PeerLedger 同一口径。
 */
public final class PeerLedger {

    public static final int PROTOCOL_VERSION = 1;

    private int version = PROTOCOL_VERSION;
    private String lastSyncAt = "";
    private Map<String, Object> meta = new LinkedHashMap<String, Object>();

    public int version() {
        return version;
    }

    public String lastSyncAt() {
        return lastSyncAt;
    }

    public void setLastSyncAt(String at) {
        lastSyncAt = at == null ? "" : at;
    }

    public boolean metaEmpty() {
        return meta.isEmpty();
    }

    /** 规范化后的账本快照副本（路径字典序、信封规范化）。 */
    public Map<String, Object> snapshot() {
        return SymmetricMerge.normalizeSnapshot(meta);
    }

    /**
     * 用当前状态刷新账本：
     *   - 新实体：全部字段打 now（首次启动 seedMissingAsBaseline=true 时以 null 时间戳做基线，不当作本地写入）；
     *   - 已存在实体：仅变化字段打新时间戳，未变字段保留原时间戳；
     *   - 本机状态中消失的实体：写为墓碑 { value:null, updatedAt:now, fieldUpdatedAt:{} }；
     *   - 恒等时返回 false（不落盘）。
     */
    public boolean recordState(Map<String, Object> state, String now, boolean seedMissingAsBaseline) {
        Map<String, Map<String, Object>> live = SyncEntities.extractEntities(state);
        Map<String, Object> old = SymmetricMerge.normalizeSnapshot(meta);
        TreeSet<String> paths = new TreeSet<String>();
        paths.addAll(live.keySet());
        paths.addAll(old.keySet());

        Map<String, Object> next = new LinkedHashMap<String, Object>();
        for (String path : paths) {
            Map<String, Object> curValue = live.get(path);
            Map<String, Object> oldEnv = Values.asMap(old.get(path));

            if (curValue != null) {
                if (oldEnv == null) {
                    if (seedMissingAsBaseline) {
                        next.put(path, SymmetricMerge.makeEnvelope(curValue, null, new LinkedHashMap<String, Object>()));
                    } else {
                        next.put(path, envelopeAllFields(curValue, nextStamp(now, null)));
                    }
                    continue;
                }

                Map<String, Object> oldValue = Values.asMap(oldEnv.get("value"));
                if (oldValue == null) {
                    // 墓碑之后重新出现（复活或同路径新建）：全部字段打新时间戳，确保盖过墓碑。
                    next.put(path, envelopeAllFields(curValue, nextStamp(now, oldEnv)));
                    continue;
                }

                List<String> changed = new ArrayList<String>();
                TreeSet<String> fieldUnion = new TreeSet<String>();
                fieldUnion.addAll(oldValue.keySet());
                fieldUnion.addAll(curValue.keySet());
                for (String field : fieldUnion) {
                    boolean inOld = oldValue.containsKey(field);
                    boolean inCur = curValue.containsKey(field);
                    if (inOld != inCur) {
                        changed.add(field);
                        continue;
                    }
                    if (!SyncEntities.deepEqual(oldValue.get(field), curValue.get(field))) changed.add(field);
                }

                if (changed.isEmpty()) {
                    next.put(path, Values.deepCopyMap(oldEnv));
                    continue;
                }

                String stamp = nextStamp(now, oldEnv);
                Map<String, Object> oldFt = Values.asMap(oldEnv.get("fieldUpdatedAt"));
                Map<String, Object> newFt = new LinkedHashMap<String, Object>();
                for (String field : SymmetricMerge.sortedKeys(curValue)) {
                    if (changed.contains(field)) {
                        newFt.put(field, stamp);
                    } else {
                        String oldTs = oldFt == null ? null : Values.strOrNull(oldFt, field);
                        if (oldTs != null) newFt.put(field, oldTs);
                    }
                }
                next.put(path, SymmetricMerge.makeEnvelope(curValue, stamp, SymmetricMerge.sortedFieldTs(newFt)));
                continue;
            }

            if (oldEnv != null) {
                if (oldEnv.get("value") == null) {
                    next.put(path, Values.deepCopyMap(oldEnv));
                } else {
                    next.put(path, SymmetricMerge.makeEnvelope(null, nextStamp(now, oldEnv),
                            new LinkedHashMap<String, Object>()));
                }
            }
        }

        String oldText = JsonWriter.write(old);
        String newText = JsonWriter.write(next);
        if (oldText.equals(newText)) return false;
        meta = next;
        return true;
    }

    /** 合并后的快照整体写回账本（规范化、不打时间戳）。 */
    public void replaceMerged(Map<String, Object> merged) {
        meta = SymmetricMerge.normalizeSnapshot(merged);
    }

    private static Map<String, Object> envelopeAllFields(Map<String, Object> value, String stamp) {
        Map<String, Object> ft = new LinkedHashMap<String, Object>();
        for (String field : SymmetricMerge.sortedKeys(value)) ft.put(field, stamp);
        return SymmetricMerge.makeEnvelope(value, stamp, SymmetricMerge.sortedFieldTs(ft));
    }

    /** 保证本地新写入时间戳严格晚于该实体账本里已有的最大时间戳（同毫秒连写/时钟回拨也不倒退）。 */
    private static String nextStamp(String now, Map<String, Object> oldEnv) {
        String max = null;
        if (oldEnv != null) {
            String updated = Values.strOrNull(oldEnv, "updatedAt");
            if (updated != null) max = updated;
            Map<String, Object> ft = Values.asMap(oldEnv.get("fieldUpdatedAt"));
            if (ft != null) {
                for (Object v : ft.values()) {
                    if (v instanceof String && (max == null || ((String) v).compareTo(max) > 0)) {
                        max = (String) v;
                    }
                }
            }
        }
        if (max == null || now.compareTo(max) > 0) return now;
        long parsed = Rules.parseIso(max);
        if (parsed == 0L) return now;
        return Rules.isoFromMs(parsed + 1L);
    }

    // ---------------- 序列化 ----------------

    public Map<String, Object> toJson() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("version", Values.L(version));
        out.put("lastSyncAt", lastSyncAt);
        out.put("meta", SymmetricMerge.normalizeSnapshot(meta));
        return out;
    }

    /** 解析账本 JSON；空串或损坏时回退为全新空账本（不抛出）。 */
    public static PeerLedger parse(String raw) {
        PeerLedger ledger = parseOrNull(raw);
        return ledger != null ? ledger : new PeerLedger();
    }

    /** 解析账本 JSON；空串或损坏返回 null（调用方据此按基线重建账本）。 */
    public static PeerLedger parseOrNull(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            Map<String, Object> obj = Json.parseObject(raw);
            PeerLedger ledger = new PeerLedger();
            ledger.version = (int) Values.lng(obj, "version", PROTOCOL_VERSION);
            ledger.lastSyncAt = Values.str(obj, "lastSyncAt", "");
            ledger.meta = SymmetricMerge.normalizeSnapshot(obj.get("meta"));
            return ledger;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
