package com.xy.promisepromise.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.engine.Clock;
import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;
import com.xy.promisepromise.sync.PeerLedger;
import com.xy.promisepromise.sync.SymmetricMerge;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 对等账本接入本地引擎：基线种子、字段级时间戳、墓碑、同毫秒单调与合并应用不重戳。 */
public class PeerLedgerTest {

    private static final long T0 = 1796263200000L; // 2026-12-03T02:00:00.000Z
    private static final String ISO0 = "2026-12-03T02:00:00.000Z";

    private static final class Mem implements LocalStore.Persistence {
        String state = "";
        final Map<String, String> meta = new HashMap<String, String>();

        @Override
        public String load() {
            return state;
        }

        @Override
        public void save(String value) {
            state = value == null ? "" : value;
        }

        @Override
        public String loadMeta(String key) {
            String v = meta.get(key);
            return v == null ? "" : v;
        }

        @Override
        public void saveMeta(String key, String value) {
            meta.put(key, value == null ? "" : value);
        }

        @Override
        public void clear() {
            state = "";
            meta.clear();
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

    private static Map<String, Object> ledgerMeta(Mem mem) {
        Map<String, Object> ledger = Json.parseObject(mem.meta.get("peer_ledger"));
        return Values.asMap(ledger.get("meta"));
    }

    private static Map<String, Object> env(Map<String, Object> meta, String path) {
        return Values.asMap(meta.get(path));
    }

    private static String createActivity(LocalEngine engine, String title, long estimate) {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("title", title);
        body.put("estimate", Values.L(estimate));
        Map<String, Object> res = engine.request("POST", "/api/activities", body);
        return Values.str(Values.asMap(res.get("activity")), "id", "");
    }

    @Test
    public void 基线种子与字段级时间戳墓碑() {
        Mem mem = new Mem();
        MutableClock clock = new MutableClock(T0);
        LocalEngine engine = new LocalEngine(clock, new LocalStore(mem));
        engine.request("GET", "/api/state", null);

        Map<String, Object> meta0 = ledgerMeta(mem);
        Map<String, Object> settingsEnv = env(meta0, "settings/pomodoroMinutes");
        assertNotNull(settingsEnv);
        assertNull(settingsEnv.get("updatedAt"));
        assertTrue(Values.asMap(settingsEnv.get("fieldUpdatedAt")).isEmpty());
        assertEquals(25L, Values.lng(Values.asMap(settingsEnv.get("value")), "pomodoroMinutes", 0));

        String id = createActivity(engine, "写报告", 2);
        Map<String, Object> meta1 = ledgerMeta(mem);
        Map<String, Object> actEnv = env(meta1, "activityList/" + id);
        assertNotNull(actEnv);
        assertEquals(ISO0, Values.strOrNull(actEnv, "updatedAt"));
        assertEquals(ISO0, Values.strOrNull(Values.asMap(actEnv.get("fieldUpdatedAt")), "title"));
        assertNull(env(meta1, "settings/pomodoroMinutes").get("updatedAt"));

        clock.ms = T0 + 1000L;
        Map<String, Object> patch = new LinkedHashMap<String, Object>();
        patch.put("title", "写季度报告");
        engine.request("PATCH", "/api/activities/" + id, patch);
        Map<String, Object> actEnv2 = env(ledgerMeta(mem), "activityList/" + id);
        assertEquals("2026-12-03T02:00:01.000Z", Values.strOrNull(actEnv2, "updatedAt"));
        Map<String, Object> ft2 = Values.asMap(actEnv2.get("fieldUpdatedAt"));
        assertEquals("2026-12-03T02:00:01.000Z", Values.strOrNull(ft2, "title"));
        assertEquals(ISO0, Values.strOrNull(ft2, "estimate"));
        assertEquals(ISO0, Values.strOrNull(ft2, "createdAt"));

        clock.ms = T0 + 2000L;
        engine.request("DELETE", "/api/activities/" + id, null);
        Map<String, Object> tomb = env(ledgerMeta(mem), "activityList/" + id);
        assertNull(tomb.get("value"));
        assertEquals("2026-12-03T02:00:02.000Z", Values.strOrNull(tomb, "updatedAt"));
        assertTrue(Values.asMap(tomb.get("fieldUpdatedAt")).isEmpty());

        LocalEngine reopened = new LocalEngine(clock, new LocalStore(mem));
        Map<String, Object> snapTomb = Values.asMap(reopened.snapshotForSync().get("activityList/" + id));
        assertNull(snapTomb.get("value"));
        assertEquals("2026-12-03T02:00:02.000Z", Values.strOrNull(snapTomb, "updatedAt"));
    }

    @Test
    public void 旧状态首次启动按基线种子不覆盖对端旧值() {
        Mem mem = new Mem();
        MutableClock clock = new MutableClock(T0);
        LocalEngine engine = new LocalEngine(clock, new LocalStore(mem));
        engine.request("GET", "/api/state", null);
        mem.meta.remove("peer_ledger"); // 模拟没有账本的历史本机状态

        clock.ms = T0 + 60000L;
        LocalEngine reopened = new LocalEngine(clock, new LocalStore(mem));
        reopened.request("GET", "/api/state", null);
        Map<String, Object> meta = ledgerMeta(mem);
        Map<String, Object> localEnv = env(meta, "settings/userName");
        assertNotNull(localEnv);
        assertNull(localEnv.get("updatedAt"));
        assertTrue(Values.asMap(localEnv.get("fieldUpdatedAt")).isEmpty());

        Map<String, Object> remoteEnv = new LinkedHashMap<String, Object>();
        Map<String, Object> rv = new LinkedHashMap<String, Object>();
        rv.put("userName", "旧对端");
        remoteEnv.put("value", rv);
        remoteEnv.put("updatedAt", "2026-01-01T00:00:00.000Z");
        Map<String, Object> rft = new LinkedHashMap<String, Object>();
        rft.put("userName", "2026-01-01T00:00:00.000Z");
        remoteEnv.put("fieldUpdatedAt", rft);

        Map<String, Object> merged = SymmetricMerge.mergeEnvelope(
                reopened.snapshotForSync().get("settings/userName"), remoteEnv);
        assertEquals("旧对端", Values.str(Values.asMap(Values.asMap(merged.get("value"))), "userName", ""));
    }

    @Test
    public void 同毫秒连续写时间戳严格递增() {
        Mem mem = new Mem();
        MutableClock clock = new MutableClock(T0);
        LocalEngine engine = new LocalEngine(clock, new LocalStore(mem));
        String id = createActivity(engine, "甲", 1);

        Map<String, Object> p1 = new LinkedHashMap<String, Object>();
        p1.put("title", "乙");
        engine.request("PATCH", "/api/activities/" + id, p1);
        String t1 = Values.strOrNull(Values.asMap(env(ledgerMeta(mem), "activityList/" + id).get("fieldUpdatedAt")), "title");

        Map<String, Object> p2 = new LinkedHashMap<String, Object>();
        p2.put("title", "丙");
        engine.request("PATCH", "/api/activities/" + id, p2);
        String t2 = Values.strOrNull(Values.asMap(env(ledgerMeta(mem), "activityList/" + id).get("fieldUpdatedAt")), "title");

        assertTrue(t1 != null && t1.compareTo(ISO0) > 0);
        assertTrue(t2 != null && t2.compareTo(t1) > 0);
    }

    @Test
    public void 应用远端合并快照保留计时与笔记且不重戳() {
        Mem mem = new Mem();
        MutableClock clock = new MutableClock(T0);
        LocalEngine engine = new LocalEngine(clock, new LocalStore(mem));
        String id = createActivity(engine, "本地活动", 1);
        List<Object> ids = new ArrayList<Object>();
        ids.add(id);
        Map<String, Object> commit = new LinkedHashMap<String, Object>();
        commit.put("activityIds", ids);
        engine.request("POST", "/api/today/commit", commit);
        Map<String, Object> start = new LinkedHashMap<String, Object>();
        start.put("kind", "focus");
        start.put("minutes", Values.L(25));
        start.put("activityId", id);
        engine.request("POST", "/api/timer/start", start);

        Map<String, Object> saved = Json.parseObject(mem.state);
        Values.asMap(saved.get("today")).put("notes", "今日笔记保留");
        mem.state = JsonWriter.write(saved);

        Map<String, Object> remote = new LinkedHashMap<String, Object>();
        Map<String, Object> remoteAct = new LinkedHashMap<String, Object>();
        Map<String, Object> raValue = new LinkedHashMap<String, Object>();
        raValue.put("id", "a_remote");
        raValue.put("title", "远端活动");
        raValue.put("estimate", Values.L(2));
        raValue.put("deadline", null);
        raValue.put("unplanned", Boolean.FALSE);
        raValue.put("done", Boolean.FALSE);
        raValue.put("doneAt", null);
        raValue.put("createdAt", ISO0);
        raValue.put("committedOn", null);
        remoteAct.put("value", raValue);
        remoteAct.put("updatedAt", ISO0);
        Map<String, Object> raft = new LinkedHashMap<String, Object>();
        for (String key : raValue.keySet()) raft.put(key, ISO0);
        remoteAct.put("fieldUpdatedAt", raft);
        remote.put("activityList/a_remote", remoteAct);

        Map<String, Object> userEnv = new LinkedHashMap<String, Object>();
        Map<String, Object> uv = new LinkedHashMap<String, Object>();
        uv.put("userName", "远端名");
        userEnv.put("value", uv);
        userEnv.put("updatedAt", ISO0);
        Map<String, Object> uft = new LinkedHashMap<String, Object>();
        uft.put("userName", ISO0);
        userEnv.put("fieldUpdatedAt", uft);
        remote.put("settings/userName", userEnv);

        Map<String, Object> merged = SymmetricMerge.mergeSnapshots(engine.snapshotForSync(), remote);
        clock.ms = T0 + 5000L;
        engine.applyPeerSnapshot(merged);

        Map<String, Object> afterState = stateOf(engine.request("GET", "/api/state", null));
        assertEquals("running", Values.str(Values.asMap(afterState.get("timer")), "status", ""));
        assertEquals("今日笔记保留", Values.str(Values.asMap(afterState.get("today")), "notes", ""));
        assertEquals("远端名", Values.str(Values.asMap(afterState.get("settings")), "userName", ""));
        assertEquals(2, Values.asList(afterState.get("activityList")).size());

        String ledgerBefore = mem.meta.get("peer_ledger");
        Map<String, Object> metaAfter = ledgerMeta(mem);
        Map<String, Object> userFt = Values.asMap(Values.asMap(metaAfter.get("settings/userName")).get("fieldUpdatedAt"));
        assertEquals(ISO0, Values.strOrNull(userFt, "userName"));
        Map<String, Object> actFt = Values.asMap(env(metaAfter, "activityList/" + id).get("fieldUpdatedAt"));
        assertEquals(ISO0, Values.strOrNull(actFt, "title"));

        engine.request("GET", "/api/state", null);
        engine.request("GET", "/api/timer/state", null);
        assertEquals(ledgerBefore, mem.meta.get("peer_ledger"));
    }

    @Test
    public void 应用远端墓碑删除本地活动并保留删除记录() {
        Mem mem = new Mem();
        MutableClock clock = new MutableClock(T0);
        LocalEngine engine = new LocalEngine(clock, new LocalStore(mem));
        String id = createActivity(engine, "待删活动", 1);

        Map<String, Object> tomb = new LinkedHashMap<String, Object>();
        tomb.put("value", null);
        tomb.put("updatedAt", "2026-12-03T03:00:00.000Z");
        tomb.put("fieldUpdatedAt", new LinkedHashMap<String, Object>());
        Map<String, Object> remote = new LinkedHashMap<String, Object>();
        remote.put("activityList/" + id, tomb);

        Map<String, Object> merged = SymmetricMerge.mergeSnapshots(engine.snapshotForSync(), remote);
        Map<String, Object> snapshot = engine.applyPeerSnapshot(merged);
        Map<String, Object> state = stateOf(engine.request("GET", "/api/state", null));
        assertTrue(Values.asList(state.get("activityList")).isEmpty());
        assertNull(Values.asMap(snapshot.get("activityList/" + id)).get("value"));

        LocalEngine reopened = new LocalEngine(new MutableClock(T0), new LocalStore(mem));
        assertNull(Values.asMap(reopened.snapshotForSync().get("activityList/" + id)).get("value"));
    }

    @Test
    public void 远端墓碑删除活动时级联清理今日待办与当前活动() {
        Mem mem = new Mem();
        MutableClock clock = new MutableClock(T0);
        LocalEngine engine = new LocalEngine(clock, new LocalStore(mem));
        String id = createActivity(engine, "活动甲", 1);
        List<Object> ids = new ArrayList<Object>();
        ids.add(id);
        Map<String, Object> commit = new LinkedHashMap<String, Object>();
        commit.put("activityIds", ids);
        engine.request("POST", "/api/today/commit", commit);
        Map<String, Object> pick = new LinkedHashMap<String, Object>();
        pick.put("activityId", id);
        engine.request("POST", "/api/today/pick", pick);

        Map<String, Object> tomb = new LinkedHashMap<String, Object>();
        tomb.put("value", null);
        tomb.put("updatedAt", "2026-12-03T03:00:00.000Z");
        tomb.put("fieldUpdatedAt", new LinkedHashMap<String, Object>());
        Map<String, Object> remote = new LinkedHashMap<String, Object>();
        remote.put("activityList/" + id, tomb);

        Map<String, Object> merged = SymmetricMerge.mergeSnapshots(engine.snapshotForSync(), remote);
        engine.applyPeerSnapshot(merged);
        Map<String, Object> state = stateOf(engine.request("GET", "/api/state", null));
        assertTrue(Values.asList(state.get("activityList")).isEmpty());
        Map<String, Object> today = Values.asMap(state.get("today"));
        assertTrue(Values.asList(today.get("committed")).isEmpty());
        assertNull(today.get("currentActivityId"));

        Map<String, Object> snap = engine.snapshotForSync();
        assertNull(Values.asMap(snap.get("activityList/" + id)).get("value"));
        assertNull(Values.asMap(snap.get("today/committed/" + id)).get("value"));
        Map<String, Object> curValue = Values.asMap(Values.asMap(snap.get("today/currentActivityId")).get("value"));
        assertTrue(curValue.containsKey("currentActivityId"));
        assertNull(curValue.get("currentActivityId"));
    }

    @Test
    public void 损坏账本回退为空账本并按基线重建() {
        PeerLedger broken = PeerLedger.parse("{not json");
        assertTrue(broken.metaEmpty());
        assertEquals("", broken.lastSyncAt());

        Mem mem = new Mem();
        MutableClock clock = new MutableClock(T0);
        LocalEngine engine = new LocalEngine(clock, new LocalStore(mem));
        engine.request("GET", "/api/state", null);
        mem.meta.put("peer_ledger", "{broken");
        LocalEngine reopened = new LocalEngine(clock, new LocalStore(mem));
        reopened.request("GET", "/api/state", null);
        Map<String, Object> meta = ledgerMeta(mem);
        Map<String, Object> settingsEnv = env(meta, "settings/pomodoroMinutes");
        assertNotNull(settingsEnv);
        assertNull(settingsEnv.get("updatedAt"));
    }
}
