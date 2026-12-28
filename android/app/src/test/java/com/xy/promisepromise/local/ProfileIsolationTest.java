package com.xy.promisepromise.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.account.Profile;
import com.xy.promisepromise.account.ProfileStore;
import com.xy.promisepromise.engine.Clock;
import com.xy.promisepromise.engine.Values;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 设备内多档案的数据隔离：
 *   - 旧数据迁移（state_json 与全部既有 meta 键归入默认档案，幂等且不产生空档案）
 *   - 档案切换后两个档案的记录互不可见、互不覆盖
 *   - 对等同步账本按档案分区，档案之间互不影响
 *   - 重置只清当前档案的数据
 */
public class ProfileIsolationTest {

    private static final long T0 = 1796263200000L; // 2026-12-03T02:00:00.000Z
    private static final String NOW = "2026-12-29T00:00:00.000Z";

    /** 本机状态存储的内存实现（支持键空间枚举，迁移与分区清理需要）。 */
    private static final class MemLocal implements LocalStore.Persistence, LocalStore.KeySpace {
        final Map<String, String> values = new LinkedHashMap<String, String>();

        @Override
        public String load() {
            return get(LocalStore.LEGACY_STATE_KEY);
        }

        @Override
        public void save(String value) {
            put(LocalStore.LEGACY_STATE_KEY, value);
        }

        @Override
        public String loadMeta(String key) {
            return get(key);
        }

        @Override
        public void saveMeta(String key, String value) {
            put(key, value);
        }

        @Override
        public void clear() {
            values.clear();
        }

        @Override
        public Set<String> keys() {
            return new LinkedHashSet<String>(values.keySet());
        }

        @Override
        public void remove(String key) {
            values.remove(key);
        }

        private String get(String key) {
            String v = values.get(key);
            return v == null ? "" : v;
        }

        private void put(String key, String value) {
            values.put(key, value == null ? "" : value);
        }
    }

    /** 账号文件的内存实现。 */
    private static final class MemAccount implements ProfileStore.Persistence {
        String value = "";

        @Override
        public String load() {
            return value;
        }

        @Override
        public void save(String v) {
            value = v == null ? "" : v;
        }
    }

    private static final class MutableClock implements Clock {
        long ms;

        MutableClock(long ms) {
            this.ms = ms;
        }

        @Override
        public long nowMs() {
            return ms;
        }
    }

    private static Map<String, Object> stateOf(Map<String, Object> res) {
        return Values.asMap(res.get("state"));
    }

    private static Map<String, Object> activityBody(String title) {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("title", title);
        body.put("estimate", Values.L(2));
        return body;
    }

    @Test
    public void 迁移把旧状态与旧账本归入默认档案() {
        MemLocal local = new MemLocal();
        local.save("{\"version\":1}");
        local.saveMeta("peer_ledger", "{\"version\":1,\"meta\":{}}");
        local.saveMeta("last_sync_at", "2026-12-20T00:00:00.000Z");

        MemAccount account = new MemAccount();
        account.value = "{\"nickname\":\"小明\",\"avatarKey\":\"ok\","
                + "\"createdAt\":\"2026-12-01T00:00:00.000Z\",\"onboarded\":true}";

        ProfileStore profiles = new ProfileStore(account);
        LocalStore store = new LocalStore(local);
        String scopeId = ProfileMigration.migrate(profiles, store, NOW);

        assertFalse(scopeId.isEmpty());
        assertEquals(1, profiles.profiles().size());
        Profile migrated = profiles.profiles().get(0);
        // 昵称与头像沿用旧账号
        assertEquals("小明", migrated.nickname);
        assertEquals(Profile.AVATAR_OK, migrated.avatarKey);

        // 旧键已归入档案分区，旧键本身被清理
        assertTrue(local.keys().contains(LocalStore.scopedStateKey(scopeId)));
        assertTrue(local.keys().contains(LocalStore.scopedMetaKey(scopeId, "peer_ledger")));
        assertTrue(local.keys().contains(LocalStore.scopedMetaKey(scopeId, "last_sync_at")));
        assertFalse(local.keys().contains(LocalStore.LEGACY_STATE_KEY));
        assertFalse(local.keys().contains("peer_ledger"));
        assertFalse(local.keys().contains("last_sync_at"));

        // 分区内可读回旧数据
        store.setScope(scopeId);
        assertNotNull(store.loadState());
        assertEquals("{\"version\":1,\"meta\":{}}", store.loadMeta("peer_ledger"));
        assertEquals("2026-12-20T00:00:00.000Z", store.lastSyncAt());
    }

    @Test
    public void 迁移幂等不会重复建档案也不会覆盖分区数据() {
        MemLocal local = new MemLocal();
        local.save("{\"version\":1}");
        MemAccount account = new MemAccount();
        account.value = "{\"nickname\":\"小明\",\"onboarded\":true}";

        ProfileStore profiles = new ProfileStore(account);
        LocalStore store = new LocalStore(local);
        String first = ProfileMigration.migrate(profiles, store, NOW);
        // 分区内再写一份数据，模拟迁移完成后档案继续使用
        store.setScope(first);
        store.saveMeta("peer_ledger", "{\"version\":1,\"meta\":{\"a\":1}}");

        String second = ProfileMigration.migrate(profiles, store, NOW);
        assertEquals(first, second);
        assertEquals(1, profiles.profiles().size());
        assertEquals("{\"version\":1,\"meta\":{\"a\":1}}", store.loadMeta("peer_ledger"));

        // 迁移完成后旧键不再保留：重新出现的旧键会被清掉，避免与分区状态形成两个数据源
        local.save("{\"version\":1}");
        local.saveMeta("peer_ledger", "{\"version\":1,\"meta\":{}}");
        ProfileMigration.migrate(profiles, store, NOW);
        assertFalse(local.keys().contains(LocalStore.LEGACY_STATE_KEY));
        assertFalse(local.keys().contains("peer_ledger"));
        assertTrue(local.keys().contains(LocalStore.scopedStateKey(first)));
        assertEquals("{\"version\":1,\"meta\":{\"a\":1}}", store.loadMeta("peer_ledger"));
    }

    @Test
    public void 没有旧数据时不产生空档案() {
        MemLocal local = new MemLocal();
        MemAccount account = new MemAccount();
        ProfileStore profiles = new ProfileStore(account);
        LocalStore store = new LocalStore(local);

        String scopeId = ProfileMigration.migrate(profiles, store, NOW);

        assertEquals("", scopeId);
        assertEquals(0, profiles.profiles().size());
        assertTrue(local.keys().isEmpty());
    }

    @Test
    public void 切换档案后两个档案的记录互不可见() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        LocalEngine engine = new LocalEngine(new MutableClock(T0), store);

        // 档案 A：建一条任务
        engine.switchProfile("p_a");
        engine.request("GET", "/api/state", null);
        engine.request("POST", "/api/activities", activityBody("档案 A 的任务"));

        // 档案 B：空数据起步，看不到 A 的任务
        engine.switchProfile("p_b");
        engine.request("GET", "/api/state", null);
        Map<String, Object> stateB = stateOf(engine.request("GET", "/api/state", null));
        assertEquals(0, Values.asList(stateB.get("activityList")).size());

        // 切回 A：任务仍在，没被 B 覆盖
        engine.switchProfile("p_a");
        Map<String, Object> stateA = stateOf(engine.request("GET", "/api/state", null));
        assertEquals(1, Values.asList(stateA.get("activityList")).size());
        Map<String, Object> activity = Values.asMap(Values.asList(stateA.get("activityList")).get(0));
        assertEquals("档案 A 的任务", Values.str(activity, "title", ""));
    }

    @Test
    public void 同步账本按档案分区互不影响() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        LocalEngine engine = new LocalEngine(new MutableClock(T0), store);

        engine.switchProfile("p_a");
        engine.request("GET", "/api/state", null);
        Map<String, Object> created = engine.request("POST", "/api/activities", activityBody("档案 A 的任务"));
        String id = Values.str(Values.asMap(created.get("activity")), "id", "");
        Map<String, Object> snapA = engine.snapshotForSync();
        assertTrue(snapA.containsKey("activityList/" + id));

        // 档案 B 的账本里没有 A 的实体
        engine.switchProfile("p_b");
        engine.request("GET", "/api/state", null);
        Map<String, Object> snapB = engine.snapshotForSync();
        assertFalse(snapB.containsKey("activityList/" + id));

        // 账本与上次同步时间都按档案分区存放
        assertTrue(local.keys().contains("meta_p_a_peer_ledger"));
        assertTrue(local.keys().contains("meta_p_b_peer_ledger"));
        assertFalse(local.keys().contains("peer_ledger"));
        assertFalse(local.keys().contains("last_sync_at"));
    }

    @Test
    public void 重置只清当前档案的数据() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        LocalEngine engine = new LocalEngine(new MutableClock(T0), store);

        engine.switchProfile("p_a");
        engine.request("GET", "/api/state", null);
        engine.request("POST", "/api/activities", activityBody("档案 A 的任务"));
        engine.switchProfile("p_b");
        engine.request("GET", "/api/state", null);
        engine.request("POST", "/api/activities", activityBody("档案 B 的任务"));

        engine.switchProfile("p_a");
        engine.resetLocalData();
        Map<String, Object> stateA = stateOf(engine.request("GET", "/api/state", null));
        assertEquals(0, Values.asList(stateA.get("activityList")).size());

        // 档案 B 的数据不受影响
        engine.switchProfile("p_b");
        Map<String, Object> stateB = stateOf(engine.request("GET", "/api/state", null));
        assertEquals(1, Values.asList(stateB.get("activityList")).size());
        Map<String, Object> activity = Values.asMap(Values.asList(stateB.get("activityList")).get(0));
        assertEquals("档案 B 的任务", Values.str(activity, "title", ""));
    }

    @Test
    public void 档案索引可新建切换与改名() {
        MemAccount account = new MemAccount();
        ProfileStore profiles = new ProfileStore(account);

        Profile first = profiles.createProfile("小明", Profile.AVATAR_OK, NOW);
        assertEquals(1, profiles.profiles().size());
        assertEquals(first.id, profiles.currentProfileId());

        Profile second = profiles.createProfile("小红", Profile.AVATAR_INK, NOW);
        assertEquals(2, profiles.profiles().size());
        assertEquals(second.id, profiles.currentProfileId());
        assertFalse(first.id.equals(second.id));

        assertTrue(profiles.switchTo(first.id, NOW));
        assertEquals(first.id, profiles.currentProfileId());
        assertEquals("小明", profiles.current().nickname);

        assertTrue(profiles.updateProfile(second.id, "小红红", Profile.AVATAR_TOMATO, NOW));
        assertEquals("小红红", profiles.findById(second.id).nickname);
        assertEquals(Profile.AVATAR_TOMATO, profiles.findById(second.id).avatarKey);

        // 重新打开账号文件后索引仍在
        ProfileStore reopened = new ProfileStore(account);
        assertEquals(2, reopened.profiles().size());
        assertEquals(first.id, reopened.currentProfileId());
    }
}
