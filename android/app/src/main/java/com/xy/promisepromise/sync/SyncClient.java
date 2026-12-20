package com.xy.promisepromise.sync;

import com.xy.promisepromise.model.J;
import com.xy.promisepromise.net.ApiClient;
import com.xy.promisepromise.net.ApiException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 同步协议客户端（SPEC §14.6）。
 *
 * 只做两件事：把本地改动**带时间戳**推上去、把服务端返回的值**回填**到本地。
 * **不做任何规则裁决**——LWW 一律以服务端返回为准（SPEC §12.1）。
 */
public final class SyncClient {

    /** 拉取结果 */
    public static final class PullResult {
        public final long rev;
        public final List<Map<String, Object>> changes;
        public final boolean hasMore;
        public final boolean truncated;
        /** truncated 时服务端返回的全量状态；否则为 null */
        public final Map<String, Object> fullState;

        PullResult(long rev, List<Map<String, Object>> changes, boolean hasMore, boolean truncated,
                   Map<String, Object> fullState) {
            this.rev = rev;
            this.changes = changes;
            this.hasMore = hasMore;
            this.truncated = truncated;
            this.fullState = fullState;
        }
    }

    /** 推送结果 */
    public static final class PushResult {
        public final long rev;
        public final Map<String, Object> state;
        public final List<String> conflicts;
        public final List<String> errors;

        PushResult(long rev, Map<String, Object> state, List<String> conflicts, List<String> errors) {
            this.rev = rev;
            this.state = state;
            this.conflicts = conflicts;
            this.errors = errors;
        }
    }

    private final ApiClient api;

    public SyncClient(String server, String token) {
        this(new ApiClient(server, token));
    }

    /** 供 JVM 单测注入替身 ApiClient（不改变协议与生产调用路径）。 */
    SyncClient(ApiClient api) {
        this.api = api;
    }

    /** 增量拉取（since = 最后同步到的 rev）；truncated 时自动退回全量。 */
    public PullResult pull(long since) throws ApiException {
        Map<String, Object> res = api.get("/api/sync/changes?since=" + since);
        J j = J.of(res);
        long rev = (long) j.d("rev", 0);
        boolean hasMore = j.b("hasMore", false);
        boolean truncated = j.b("truncated", false);
        List<Map<String, Object>> changes = new ArrayList<Map<String, Object>>();
        for (J c : j.list("changes")) {
            changes.add(c.raw());
        }
        Map<String, Object> full = null;
        if (truncated) {
            Map<String, Object> stateRes = api.get("/api/sync/state");
            Object s = stateRes.get("state");
            if (s instanceof Map) full = castMap(s);
            rev = (long) J.of(stateRes).d("rev", rev);
        }
        return new PullResult(rev, changes, hasMore, truncated, full);
    }

    /** 推送本地改动；返回服务端合并后的权威状态与冲突 / 拒绝清单。 */
    public PushResult push(long baseRev, List<Map<String, Object>> queue) throws ApiException {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("baseRev", baseRev);
        body.put("changes", queue);
        Map<String, Object> res = api.post("/api/sync/push", body);
        J j = J.of(res);
        List<String> conflicts = new ArrayList<String>();
        for (J c : j.list("conflicts")) {
            conflicts.add(c.str("path", "") + " 的 " + c.str("field", "") + " 被服务端较新版本覆盖");
        }
        List<String> errors = new ArrayList<String>();
        for (J c : j.list("errors")) {
            errors.add(c.str("path", "") + "：" + c.str("error", ""));
        }
        Object state = res.get("state");
        return new PushResult((long) j.d("rev", 0),
                state instanceof Map ? castMap(state) : null, conflicts, errors);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object o) {
        return (Map<String, Object>) o;
    }
}
