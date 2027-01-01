package com.xy.promisepromise.sync;

import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.net.ApiClient;
import com.xy.promisepromise.net.ApiException;
import com.xy.promisepromise.net.LanHostGuard;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 对等同步客户端：手机作为发起方，直连电脑端监听的局域网端口交换快照。
 * 协议（与 Windows PeerHttpServer 一致）：
 *   GET  /api/peer/ping → { ok:true, app:"pomodoro-promise", protocol:1 }
 *   POST /api/peer/sync → 请求 { snapshot: { path: envelope } }
 *                         响应 { ok:true, protocol:1, snapshot: { path: 合并后 envelope } }
 * 配置了配对令牌时由 ApiClient 自动带 Authorization: Bearer <token>。
 */
public final class PeerSyncClient {

    public static final String APP_NAME = "pomodoro-promise";
    public static final int PROTOCOL_VERSION = 1;

    private final ApiClient api;

    public PeerSyncClient(String server, String token) {
        this(new ApiClient(server, token));
    }

    /** 供 JVM 单测注入替身 ApiClient（不改变协议与生产调用路径）。 */
    PeerSyncClient(ApiClient api) {
        this.api = api;
    }

    /** 连通性与协议探测。 */
    public Map<String, Object> ping() throws ApiException {
        // 明文收口：发起请求前先过局域网闸门，非局域网地址不允许走明文 http
        LanHostGuard.ensureAllowed(api.baseUrl());
        Map<String, Object> res = api.get("/api/peer/ping");
        if (!Values.bool(res, "ok", false)) {
            throw new ApiException(200, "电脑端响应异常");
        }
        if (!APP_NAME.equals(Values.str(res, "app", ""))) {
            throw new ApiException(200, "对端不是番茄承诺电脑端");
        }
        long protocol = Values.lng(res, "protocol", 0);
        if (protocol != PROTOCOL_VERSION) {
            throw new ApiException(200, "协议版本不匹配：" + protocol);
        }
        return res;
    }

    /** 发送本机快照并返回对端合并后的快照（发生在网络线程，不持有本地状态锁）。 */
    public Map<String, Object> sync(Map<String, Object> localSnapshot) throws ApiException {
        // 明文收口：发起请求前先过局域网闸门，非局域网地址不允许走明文 http
        LanHostGuard.ensureAllowed(api.baseUrl());
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("snapshot", localSnapshot == null ? new LinkedHashMap<String, Object>() : localSnapshot);
        Map<String, Object> res;
        try {
            res = api.post("/api/peer/sync", body);
        } catch (ApiException e) {
            // 401 不依赖错误响应体（部分 HttpURLConnection 实现不暴露 401 错误流）
            if (e.status() == 401) {
                throw new ApiException(401, "配对令牌不正确或未填写，请核对电脑端「设置 → 局域网同步」里的配对令牌");
            }
            throw e;
        }
        if (!Values.bool(res, "ok", false)) {
            throw new ApiException(200, "电脑端拒绝同步请求");
        }
        long protocol = Values.lng(res, "protocol", 0);
        if (protocol != PROTOCOL_VERSION) {
            throw new ApiException(200, "协议版本不匹配：" + protocol);
        }
        Map<String, Object> snapshot = Values.asMap(res.get("snapshot"));
        if (snapshot == null) {
            throw new ApiException(200, "电脑端响应缺少 snapshot");
        }
        return snapshot;
    }
}
