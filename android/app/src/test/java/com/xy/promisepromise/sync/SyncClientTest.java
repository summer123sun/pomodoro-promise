package com.xy.promisepromise.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.net.ApiClient;
import com.xy.promisepromise.net.ApiException;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 同步协议客户端 truncated 全量降级的 JVM 单测（06 台账 L-1 / C-06）。
 * 对照服务端 server/__tests__/sync.test.js 的 truncated 语义：
 * GET /api/sync/changes?since= 在 since < logMinRev 时返回 truncated:true，
 * 客户端必须放弃增量、改拉 GET /api/sync/state 全量状态。
 */
public class SyncClientTest {

    private static final long LOG_MIN_REV = 9L;
    private static final long SERVER_REV = 10L;

    /** 服务端返回 truncated 时（since < logMinRev），客户端必须追加全量拉取并回填 fullState。 */
    @Test
    public void pullFallsBackToFullStateWhenTruncated() throws ApiException {
        FakeSyncApi api = new FakeSyncApi(SERVER_REV, LOG_MIN_REV, 2);
        SyncClient client = new SyncClient(api);

        SyncClient.PullResult result = client.pull(2L);

        assertTrue("since=2 早于 logMinRev=9，必须标记 truncated", result.truncated);
        assertTrue("truncated 响应的 hasMore 为 true", result.hasMore);
        // 关键降级：必须改拉 /api/sync/state，且顺序为 changes -> state
        assertEquals(Arrays.asList("/api/sync/changes?since=2", "/api/sync/state"), api.calls);
        // 全量状态完整返回（包含增量分页里没有的实体），不是只应用增量页
        assertNotNull("truncated 时必须带回全量状态", result.fullState);
        assertSame(api.fullState, result.fullState);
        assertEquals("全量用户名", settings(result.fullState).get("userName"));
        assertEquals(2, ((List<?>) result.fullState.get("activityList")).size());
        // rev 以全量接口返回为准
        assertEquals(SERVER_REV, result.rev);
        // 增量页本身不被改写：仅含 rev 3、4（分页 limit=2），无法覆盖全量状态
        assertEquals(2, result.changes.size());
        assertEquals(3L, ((Number) result.changes.get(0).get("rev")).longValue());
        assertEquals(4L, ((Number) result.changes.get(1).get("rev")).longValue());
    }

    /** 非 truncated（含 since == logMinRev 边界）时只走增量，不请求全量接口。 */
    @Test
    public void pullUsesIncrementalChangesWhenNotTruncated() throws ApiException {
        FakeSyncApi api = new FakeSyncApi(SERVER_REV, LOG_MIN_REV, 2);
        SyncClient client = new SyncClient(api);

        SyncClient.PullResult result = client.pull(LOG_MIN_REV);

        assertFalse("since == logMinRev 不属于 since < logMinRev，不应 truncated", result.truncated);
        assertNull("非 truncated 时不应有全量状态", result.fullState);
        assertEquals(Arrays.asList("/api/sync/changes?since=9"), api.calls);
        assertEquals(SERVER_REV, result.rev);
        assertFalse(result.hasMore);
        assertEquals(1, result.changes.size());
        assertEquals("settings/userName", result.changes.get(0).get("path"));
        assertEquals(10L, ((Number) result.changes.get(0).get("rev")).longValue());
    }

    /** truncated 但全量接口未返回 state 对象时，fullState 保持 null（不误把增量当全量）。 */
    @Test
    public void pullKeepsFullStateNullWhenTruncatedResponseHasNoState() throws ApiException {
        FakeSyncApi api = new FakeSyncApi(SERVER_REV, LOG_MIN_REV, 2);
        api.fullState = null;
        SyncClient client = new SyncClient(api);

        SyncClient.PullResult result = client.pull(2L);

        assertTrue(result.truncated);
        assertNull(result.fullState);
        assertEquals(Arrays.asList("/api/sync/changes?since=2", "/api/sync/state"), api.calls);
        assertEquals(SERVER_REV, result.rev);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> settings(Map<String, Object> state) {
        return (Map<String, Object>) state.get("settings");
    }

    /** 替身传输层：按服务端 api/sync.js 的 getChanges / state 契约返回数据，不发任何网络请求。 */
    private static final class FakeSyncApi extends ApiClient {

        final List<String> calls = new ArrayList<String>();
        Map<String, Object> fullState;
        private final long rev;
        private final long logMinRev;
        private final int pageLimit;
        private final List<Map<String, Object>> log = new ArrayList<Map<String, Object>>();

        FakeSyncApi(long rev, long logMinRev, int pageLimit) {
            super("http://stub.invalid", "");
            this.rev = rev;
            this.logMinRev = logMinRev;
            this.pageLimit = pageLimit;
            for (long r = 1; r <= rev; r++) {
                Map<String, Object> value = new LinkedHashMap<String, Object>();
                value.put("userName", "u" + r);
                Map<String, Object> entry = new LinkedHashMap<String, Object>();
                entry.put("path", "settings/userName");
                entry.put("value", value);
                entry.put("updatedAt", "2026-12-20T00:00:00.000Z");
                entry.put("fieldUpdatedAt", new LinkedHashMap<String, Object>());
                entry.put("rev", Long.valueOf(r));
                log.add(entry);
            }
            Map<String, Object> settings = new LinkedHashMap<String, Object>();
            settings.put("userName", "全量用户名");
            Map<String, Object> activityA = new LinkedHashMap<String, Object>();
            activityA.put("id", "a_1");
            activityA.put("title", "全量活动 1");
            Map<String, Object> activityB = new LinkedHashMap<String, Object>();
            activityB.put("id", "a_2");
            activityB.put("title", "全量活动 2");
            Map<String, Object> state = new LinkedHashMap<String, Object>();
            state.put("settings", settings);
            state.put("activityList", new ArrayList<Object>(Arrays.<Object>asList(activityA, activityB)));
            state.put("records", new ArrayList<Object>());
            this.fullState = state;
        }

        @Override
        public Map<String, Object> get(String path) throws ApiException {
            calls.add(path);
            if (path.startsWith("/api/sync/changes?since=")) {
                long since = Long.parseLong(path.substring("/api/sync/changes?since=".length()));
                boolean truncated = since < logMinRev;
                List<Map<String, Object>> page = new ArrayList<Map<String, Object>>();
                int start = 0;
                while (start < log.size() && revOf(log.get(start)) <= since) start++;
                for (int i = start; i < log.size() && page.size() < pageLimit; i++) {
                    page.add(log.get(i));
                }
                boolean hasMore = truncated || (log.size() - start) > page.size();
                Map<String, Object> res = new LinkedHashMap<String, Object>();
                res.put("ok", Boolean.TRUE);
                res.put("rev", Long.valueOf(rev));
                res.put("changes", page);
                res.put("hasMore", Boolean.valueOf(hasMore));
                res.put("truncated", Boolean.valueOf(truncated));
                return res;
            }
            if ("/api/sync/state".equals(path)) {
                Map<String, Object> res = new LinkedHashMap<String, Object>();
                res.put("ok", Boolean.TRUE);
                res.put("rev", Long.valueOf(rev));
                if (fullState != null) res.put("state", fullState);
                return res;
            }
            throw new ApiException(404, "unexpected GET " + path);
        }

        private static long revOf(Map<String, Object> entry) {
            return ((Number) entry.get("rev")).longValue();
        }
    }
}
