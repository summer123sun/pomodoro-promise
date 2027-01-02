package com.xy.promisepromise.local;

import android.content.Context;

import com.xy.promisepromise.account.ProfileStore;
import com.xy.promisepromise.engine.Clock;
import com.xy.promisepromise.engine.RuleException;
import com.xy.promisepromise.engine.Rules;
import com.xy.promisepromise.engine.SystemClock;
import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.json.JsonWriter;
import com.xy.promisepromise.sync.PeerLedger;
import com.xy.promisepromise.sync.SymmetricMerge;
import com.xy.promisepromise.sync.SyncEntities;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 本地引擎门面：加载/保存本机状态、惰性日切、惰性结算，并把请求路由到 LocalEndpoints。
 * 全部操作在 LocalStore.LOCK 内串行执行，写失败不落盘（写操作事务语义）。
 * 每次真实本地状态变化后同步更新对等同步账本（字段级时间戳 + 墓碑），
 * 同步网络请求在锁外进行，由 snapshotForSync / applyPeerSnapshot 进出锁。
 */
public final class LocalEngine {

    private static final String KEY_LEDGER = "peer_ledger";

    private final Clock clock;
    private final LocalStore store;
    private final LocalEndpoints endpoints;
    private PeerLedger ledger;
    private boolean ledgerLoaded;
    private boolean persistedLedgerPresent;
    /**
     * 进程内唯一的状态真源：请求之间复用，不再每次读盘 + 全量 JSON 解析。
     * 为 null 表示缓存失效（下次请求从磁盘重新载入）。
     */
    private Map<String, Object> cached;
    /** 缓存态的规范化 JSON：落盘基准（与 cached 同步更新，用来判断状态是否真的变了）。 */
    private String cachedJson;

    public LocalEngine(Context context) {
        this(new SystemClock(), scopedStore(context));
    }

    /**
     * 按当前档案建存储（设备内多档案：业务状态与同步账本都按档案分区，
     * 未分区键空间只用于升级迁移）。
     */
    private static LocalStore scopedStore(Context context) {
        LocalStore store = new LocalStore(context);
        store.setScope(new ProfileStore(context.getApplicationContext()).currentProfileId());
        return store;
    }

    public LocalEngine(Clock clock, LocalStore store) {
        this.clock = clock;
        this.store = store;
        this.endpoints = new LocalEndpoints(clock);
    }

    public LocalStore store() {
        return store;
    }

    /**
     * 引擎规则对象（只读引用）。
     *
     * 总结页与成就墙的聚合要走同一套口径，所以规则对象从这里取，不另建一份。
     */
    public Rules rules() {
        return endpoints.rules();
    }

    private PeerLedger ensureLedger() {
        if (!ledgerLoaded) {
            String raw = store.loadMeta(KEY_LEDGER);
            PeerLedger parsed = PeerLedger.parseOrNull(raw);
            ledger = parsed != null ? parsed : new PeerLedger();
            persistedLedgerPresent = parsed != null;
            ledgerLoaded = true;
        }
        return ledger;
    }

    private void saveLedger(PeerLedger ledger) {
        store.saveMeta(KEY_LEDGER, JsonWriter.write(ledger.toJson()));
        persistedLedgerPresent = true;
    }

    /**
     * 本地请求入口：状态真源是进程内缓存（cached），请求之间不再读盘 + 全量解析。
     * 落盘口径不变：状态确实变化才写存储、才重打账本时间戳。
     *
     * 注意：响应里的 state 与缓存是同一个 Map 对象——调用方只读，不得修改响应里的 state。
     */
    public Map<String, Object> request(String method, String path, Object body) {
        synchronized (LocalStore.LOCK) {
            PeerLedger ledger = ensureLedger();
            String now = Rules.isoFromMs(clock.nowMs());
            boolean ledgerChanged = false;

            Map<String, Object> state = currentState();
            if (state == null) {
                // 首次：建初始状态并落盘（基线种子：不存在的时间戳不伪造本地写入）
                state = endpoints.rules().createInitialState();
                endpoints.rules().ensureCurrentDay(state);
                endpoints.timer().settleIfDue(state);
                store.saveState(state);
                ledgerChanged |= ledger.recordState(state, now, true);
                cached = state;
                cachedJson = JsonWriter.write(state);
            } else {
                if (!persistedLedgerPresent) {
                    // 旧状态没有账本：先按基线种子，再执行惰性日切/结算打戳
                    ledgerChanged |= ledger.recordState(state, now, true);
                }
                // 惰性日切与惰性结算：跨日或计时到点都要生效（缓存态上就地更新）
                boolean dirty = endpoints.rules().ensureCurrentDay(state);
                if (endpoints.timer().settleIfDue(state)) dirty = true;
                if (dirty) {
                    store.saveState(state);
                    ledgerChanged |= ledger.recordState(state, now, false);
                    cachedJson = JsonWriter.write(state);
                }
            }
            if (ledgerChanged) saveLedger(ledger);

            Map<String, Object> res;
            try {
                // dispatch 直接改缓存态（不再深拷贝）：异常时丢弃缓存即可保证磁盘不被污染
                res = endpoints.handle(method, path, body, state);
                endpoints.rules().refreshTodayRecord(state);
            } catch (RuntimeException e) {
                // 异常安全：半途改动过的内存态直接丢弃，下次请求从磁盘重新载入，
                // 磁盘上的状态不会被这次失败的请求污染
                cached = null;
                cachedJson = null;
                throw e;
            }
            // 只在状态确实变化时落盘：计时轮询每秒一次，无变化不写存储、不重打时间戳
            String after = JsonWriter.write(state);
            if (!after.equals(cachedJson)) {
                store.saveState(state);
                cachedJson = after;
                if (ledger.recordState(state, now, false)) saveLedger(ledger);
            }
            return res;
        }
    }

    /**
     * 取当前状态真源：优先用进程内缓存；
     * 缓存为空（首次 / 已失效）时从磁盘载入并回填缓存（同时建立落盘基准）。
     */
    private Map<String, Object> currentState() {
        if (cached == null) {
            Map<String, Object> loaded = store.loadState();
            if (loaded != null) {
                cached = loaded;
                cachedJson = JsonWriter.write(loaded);
            }
        }
        return cached;
    }

    /**
     * 导入本机状态（覆盖当前）：校验顶层结构 → 在初始状态上覆盖导入内容 → 惰性日切/结算 →
     * 落盘并重建对等账本基线（所有实体按当前时间记为本地写入），清空上次同步时间。
     */
    public Map<String, Object> importState(Map<String, Object> incoming) {
        synchronized (LocalStore.LOCK) {
            if (incoming == null
                    || !(incoming.get("settings") instanceof Map)
                    || !(incoming.get("activityList") instanceof List)
                    || !(incoming.get("today") instanceof Map)
                    || !(incoming.get("records") instanceof List)
                    || !(incoming.get("timer") instanceof Map)) {
                throw new RuleException("导入的数据格式不正确");
            }
            String now = Rules.isoFromMs(clock.nowMs());
            Map<String, Object> fresh = endpoints.rules().createInitialState();
            fresh.putAll(Values.deepCopyMap(incoming));
            fresh.put("version", Values.L(1));
            endpoints.rules().ensureCurrentDay(fresh);
            endpoints.timer().settleIfDue(fresh);
            store.saveState(fresh);
            // 导入覆盖了磁盘状态：缓存作废（下次请求从磁盘重新载入导入结果）
            cached = null;
            cachedJson = null;

            PeerLedger rebuilt = new PeerLedger();
            rebuilt.recordState(fresh, now, false);
            rebuilt.setLastSyncAt("");
            ledger = rebuilt;
            ledgerLoaded = true;
            saveLedger(rebuilt);
            store.setLastSyncAt("");
            return request("GET", "/api/state", null);
        }
    }

    /** 重置本机数据：清空本机状态与同步账本（保留账号与同步设置），重建初始状态与基线账本。 */
    public Map<String, Object> resetLocalData() {
        synchronized (LocalStore.LOCK) {
            String now = Rules.isoFromMs(clock.nowMs());
            store.clear();
            Map<String, Object> fresh = endpoints.rules().createInitialState();
            endpoints.rules().ensureCurrentDay(fresh);
            endpoints.timer().settleIfDue(fresh);
            store.saveState(fresh);
            // 重置覆盖了磁盘状态：缓存作废（下次请求从磁盘重新载入初始状态）
            cached = null;
            cachedJson = null;

            PeerLedger rebuilt = new PeerLedger();
            rebuilt.recordState(fresh, now, true);
            ledger = rebuilt;
            ledgerLoaded = true;
            saveLedger(rebuilt);
            store.setLastSyncAt("");
            return request("GET", "/api/state", null);
        }
    }

    /**
     * 切换档案分区：换绑存储作用域并丢弃已缓存的对等同步账本。
     * 账本按档案分区存放，切换后读到的是目标档案自己的账本，两个档案互不影响。
     */
    public void switchProfile(String profileId) {
        synchronized (LocalStore.LOCK) {
            store.setScope(profileId);
            ledger = null;
            ledgerLoaded = false;
            persistedLedgerPresent = false;
            // 档案换了：存储作用域变了，缓存作废（下次请求从新档案的键空间重新载入）
            cached = null;
            cachedJson = null;
        }
    }

    /** 本机账本快照副本（发给对端参与合并的信封映射）。 */
    public Map<String, Object> snapshotForSync() {
        synchronized (LocalStore.LOCK) {
            request("GET", "/api/state", null);
            return ensureLedger().snapshot();
        }
    }

    /**
     * 应用对端合并后的完整快照：逐路径写回本地状态（保留 timer 与 today.notes），
     * 账本整体替换为合并结果（不打新时间戳），原子落盘。
     */
    public Map<String, Object> applyPeerSnapshot(Map<String, Object> mergedRaw) {
        synchronized (LocalStore.LOCK) {
            PeerLedger ledger = ensureLedger();
            String now = Rules.isoFromMs(clock.nowMs());
            // 合并是低频重操作：以磁盘上的最新状态为基准（合并来稿按路径写回），
            // 合并写回后再把缓存同步成合并结果
            Map<String, Object> base = store.loadState();
            if (base == null) {
                base = endpoints.rules().createInitialState();
                endpoints.rules().ensureCurrentDay(base);
                store.saveState(base);
                ledger.recordState(base, now, true);
            } else if (!persistedLedgerPresent) {
                ledger.recordState(base, now, true);
            }

            Map<String, Object> merged = SymmetricMerge.normalizeSnapshot(mergedRaw);
            List<String> paths = new ArrayList<String>(merged.keySet());
            Collections.sort(paths);
            for (String path : paths) {
                Map<String, Object> env = Values.asMap(merged.get(path));
                if (env == null) continue;
                Map<String, Object> valueObj = Values.asMap(env.get("value"));
                Map<String, Object> value = valueObj == null ? null : Values.deepCopyMap(valueObj);
                SyncEntities.applyEntity(base, path, value);
            }

            Map<String, Object> reconciled = reconcileLedger(base, merged);
            ledger.replaceMerged(reconciled);
            boolean dayChanged = endpoints.rules().ensureCurrentDay(base);
            ledger.setLastSyncAt(now);
            if (dayChanged) ledger.recordState(base, now, false);
            store.saveState(base);
            saveLedger(ledger);
            store.setLastSyncAt(now);
            // 合并来稿已写回状态：缓存与磁盘保持一致（下次请求直接用缓存）
            cached = base;
            cachedJson = JsonWriter.write(base);
            return ledger.snapshot();
        }
    }

    /**
     * 把合并快照对齐到本地状态抽取后的实体形状：模型默认字段补进信封值时沿用实体既有时间戳，
     * 不把补默认字段当作本地新写入，避免下一次本地写操作给合并结果补打时间戳。
     */
    private static Map<String, Object> reconcileLedger(Map<String, Object> stateNode, Map<String, Object> merged) {
        Map<String, Map<String, Object>> live = SyncEntities.extractEntities(stateNode);
        Map<String, Object> output = new LinkedHashMap<String, Object>();
        List<String> paths = new ArrayList<String>(merged.keySet());
        Collections.sort(paths);
        for (String path : paths) {
            Map<String, Object> env = Values.asMap(merged.get(path));
            if (env == null) continue;
            String updatedAt = Values.strOrNull(env, "updatedAt");
            Map<String, Object> mergedValue = Values.asMap(env.get("value"));
            Map<String, Object> liveValue = live.get(path);

            if (env.get("value") == null || liveValue == null) {
                Map<String, Object> normalized = SymmetricMerge.normalizeEnvelope(env);
                output.put(path, normalized != null ? normalized : SymmetricMerge.emptyEnvelope());
                continue;
            }

            Map<String, Object> oldFt = SymmetricMerge.sortedFieldTs(env.get("fieldUpdatedAt"));
            Map<String, Object> newFt = new LinkedHashMap<String, Object>();
            for (String field : SymmetricMerge.sortedKeys(liveValue)) {
                String ts = Values.strOrNull(oldFt, field);
                if (ts == null && mergedValue != null && !mergedValue.containsKey(field) && updatedAt != null) {
                    ts = updatedAt;
                }
                if (ts != null) newFt.put(field, ts);
            }
            output.put(path, SymmetricMerge.makeEnvelope(liveValue, updatedAt, SymmetricMerge.sortedFieldTs(newFt)));
        }
        return output;
    }
}
