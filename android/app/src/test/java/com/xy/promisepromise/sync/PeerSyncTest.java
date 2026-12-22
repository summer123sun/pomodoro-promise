package com.xy.promisepromise.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.xy.promisepromise.engine.Clock;
import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;
import com.xy.promisepromise.local.LocalEngine;
import com.xy.promisepromise.local.LocalStore;
import com.xy.promisepromise.net.ApiException;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 对等同步客户端与协议回环：令牌、身份校验、两端快照合并与删除传播。 */
public class PeerSyncTest {

    private static final long T0 = 1796263200000L; // 2026-12-03T02:00:00.000Z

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
        volatile long ms;

        MutableClock(long ms) {
            this.ms = ms;
        }

        @Override
        public long nowMs() {
            return ms;
        }
    }

    /**
     * 用真实 LocalEngine 扮演电脑端监听服务（最小 HTTP/1.1，纯 java.net，零依赖）：
     * GET /api/peer/ping + POST /api/peer/sync（Bearer 可选）。
     */
    private static final class PeerServer implements AutoCloseable {
        private final ServerSocket serverSocket;
        private final Thread thread;
        private final LocalEngine peer;
        private final String token;
        private final boolean badApp;
        private volatile boolean running = true;

        PeerServer(LocalEngine peer, String token, boolean badApp) throws IOException {
            this.peer = peer;
            this.token = token == null ? "" : token;
            this.badApp = badApp;
            this.serverSocket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            this.thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    acceptLoop();
                }
            }, "peer-test-server");
            this.thread.setDaemon(true);
            this.thread.start();
        }

        String url() {
            return "http://127.0.0.1:" + serverSocket.getLocalPort();
        }

        private void acceptLoop() {
            while (running) {
                Socket socket = null;
                try {
                    socket = serverSocket.accept();
                    handle(socket);
                } catch (IOException e) {
                    if (!running) break;
                } catch (RuntimeException e) {
                    // 单个请求处理异常不终止监听（与 Windows PeerHttpServer 一致）
                } finally {
                    if (socket != null) {
                        try {
                            socket.close();
                        } catch (IOException ignored) {
                            // ignore
                        }
                    }
                }
            }
        }

        private void handle(Socket socket) throws IOException {
            InputStream in = socket.getInputStream();
            String requestLine = readLine(in);
            if (requestLine == null || requestLine.isEmpty()) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0];
            String path = parts[1];
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);

            Map<String, String> headers = new HashMap<String, String>();
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    headers.put(line.substring(0, colon).trim().toLowerCase(Locale.US),
                            line.substring(colon + 1).trim());
                }
            }
            int contentLength = 0;
            String cl = headers.get("content-length");
            if (cl != null) {
                try {
                    contentLength = Integer.parseInt(cl.trim());
                } catch (NumberFormatException ignored) {
                    contentLength = 0;
                }
            }
            byte[] bodyBytes = new byte[contentLength];
            int read = 0;
            while (read < contentLength) {
                int n = in.read(bodyBytes, read, contentLength - read);
                if (n < 0) break;
                read += n;
            }
            String bodyText = new String(bodyBytes, 0, read, StandardCharsets.UTF_8);
            OutputStream out = socket.getOutputStream();

            if ("GET".equals(method) && "/api/peer/ping".equals(path)) {
                Map<String, Object> body = new LinkedHashMap<String, Object>();
                body.put("ok", Boolean.TRUE);
                body.put("app", badApp ? "other-app" : PeerSyncClient.APP_NAME);
                body.put("protocol", Values.L(PeerSyncClient.PROTOCOL_VERSION));
                writeResponse(out, 200, body);
                return;
            }

            if ("POST".equals(method) && "/api/peer/sync".equals(path)) {
                String auth = headers.get("authorization");
                if (!token.isEmpty() && !("Bearer " + token).equals(auth == null ? "" : auth.trim())) {
                    writeError(out, 401, "配对令牌不正确");
                    return;
                }
                Map<String, Object> req;
                try {
                    req = Json.parseObject(bodyText);
                } catch (RuntimeException e) {
                    writeError(out, 400, "请求体不是合法 JSON");
                    return;
                }
                Map<String, Object> remote = Values.asMap(req.get("snapshot"));
                if (remote == null) {
                    writeError(out, 400, "请求缺少 snapshot 对象");
                    return;
                }
                try {
                    Map<String, Object> merged = SymmetricMerge.mergeSnapshots(peer.snapshotForSync(), remote);
                    Map<String, Object> stored = peer.applyPeerSnapshot(merged);
                    Map<String, Object> res = new LinkedHashMap<String, Object>();
                    res.put("ok", Boolean.TRUE);
                    res.put("protocol", Values.L(PeerSyncClient.PROTOCOL_VERSION));
                    res.put("snapshot", stored);
                    writeResponse(out, 200, res);
                } catch (RuntimeException e) {
                    writeError(out, 500, "处理同步请求失败：" + e.getMessage());
                }
                return;
            }

            writeError(out, 404, "未知接口");
        }

        private void writeError(OutputStream out, int status, String message) throws IOException {
            Map<String, Object> err = new LinkedHashMap<String, Object>();
            err.put("ok", Boolean.FALSE);
            err.put("error", message);
            writeResponse(out, status, err);
        }

        private void writeResponse(OutputStream out, int status, Map<String, Object> body) throws IOException {
            String reason;
            if (status == 200) reason = "OK";
            else if (status == 400) reason = "Bad Request";
            else if (status == 401) reason = "Unauthorized";
            else if (status == 404) reason = "Not Found";
            else reason = "Internal Server Error";
            byte[] payload = JsonWriter.write(body).getBytes(StandardCharsets.UTF_8);
            String header = "HTTP/1.1 " + status + " " + reason + "\r\n"
                    + "Content-Type: application/json; charset=utf-8\r\n"
                    + "Content-Length: " + payload.length + "\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(header.getBytes(StandardCharsets.UTF_8));
            out.write(payload);
            out.flush();
        }

        private static String readLine(InputStream in) throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            int b;
            while ((b = in.read()) >= 0) {
                if (b == '\n') break;
                if (b != '\r') out.write(b);
            }
            if (b < 0 && out.size() == 0) return null;
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }

        @Override
        public void close() {
            running = false;
            try {
                serverSocket.close();
            } catch (IOException ignored) {
                // ignore
            }
            try {
                thread.join(1000L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static Map<String, Object> stateOf(Map<String, Object> res) {
        return Values.asMap(res.get("state"));
    }

    private static String createActivity(LocalEngine engine, String title, long estimate) {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("title", title);
        body.put("estimate", Values.L(estimate));
        Map<String, Object> res = engine.request("POST", "/api/activities", body);
        return Values.str(Values.asMap(res.get("activity")), "id", "");
    }

    @Test
    public void 双端对等同步合并活动并传播删除() throws Exception {
        Mem memA = new Mem();
        MutableClock clockA = new MutableClock(T0);
        Mem memB = new Mem();
        MutableClock clockB = new MutableClock(T0 + 5000L);
        LocalEngine a = new LocalEngine(clockA, new LocalStore(memA));
        LocalEngine b = new LocalEngine(clockB, new LocalStore(memB));
        a.request("GET", "/api/state", null);
        b.request("GET", "/api/state", null);

        String idA = createActivity(a, "手机上写的", 1);
        String idB = createActivity(b, "电脑上写的", 2);

        try (PeerServer server = new PeerServer(b, "secret", false)) {
            PeerSyncClient client = new PeerSyncClient(server.url(), "secret");
            Map<String, Object> merged = client.sync(a.snapshotForSync());
            a.applyPeerSnapshot(merged);

            Map<String, Object> stateA = stateOf(a.request("GET", "/api/state", null));
            Map<String, Object> stateB = stateOf(b.request("GET", "/api/state", null));
            assertEquals(2, Values.asList(stateA.get("activityList")).size());
            assertEquals(2, Values.asList(stateB.get("activityList")).size());
            assertEquals(SymmetricMerge.canonicalValue(a.snapshotForSync()),
                    SymmetricMerge.canonicalValue(b.snapshotForSync()));

            clockB.ms = T0 + 10000L;
            b.request("DELETE", "/api/activities/" + idA, null);
            Map<String, Object> merged2 = client.sync(a.snapshotForSync());
            a.applyPeerSnapshot(merged2);

            Map<String, Object> stateA2 = stateOf(a.request("GET", "/api/state", null));
            List<Object> listA2 = Values.asList(stateA2.get("activityList"));
            assertEquals(1, listA2.size());
            assertEquals(idB, Values.str(Values.asMap(listA2.get(0)), "id", ""));
            Map<String, Object> snapA = a.snapshotForSync();
            assertNull(Values.asMap(snapA.get("activityList/" + idA)).get("value"));
            assertEquals(SymmetricMerge.canonicalValue(a.snapshotForSync()),
                    SymmetricMerge.canonicalValue(b.snapshotForSync()));
        }
    }

    @Test
    public void 配对令牌错误与对端身份校验() throws Exception {
        Mem mem = new Mem();
        LocalEngine peer = new LocalEngine(new MutableClock(T0), new LocalStore(mem));
        peer.request("GET", "/api/state", null);

        try (PeerServer server = new PeerServer(peer, "secret", false)) {
            Map<String, Object> ping = new PeerSyncClient(server.url(), "secret").ping();
            assertEquals(PeerSyncClient.APP_NAME, Values.str(ping, "app", ""));
            try {
                new PeerSyncClient(server.url(), "wrong").sync(new LinkedHashMap<String, Object>());
                fail("应当因配对令牌错误失败");
            } catch (ApiException expected) {
                assertTrue("实际提示：" + expected.getMessage(), expected.getMessage().contains("配对令牌"));
                assertEquals(401, expected.status());
            }
        }

        try (PeerServer bad = new PeerServer(peer, "", true)) {
            try {
                new PeerSyncClient(bad.url(), "").ping();
                fail("应当因对端身份不符失败");
            } catch (ApiException expected) {
                assertTrue(expected.getMessage().contains("不是番茄承诺电脑端"));
            }
        }
    }

    @Test
    public void 电脑端不在线时给出连接失败提示() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        PeerSyncClient client = new PeerSyncClient("http://127.0.0.1:" + port, "");
        try {
            client.sync(new LinkedHashMap<String, Object>());
            fail("应当连接失败");
        } catch (ApiException expected) {
            assertEquals(0, expected.status());
            assertTrue(expected.getMessage().contains("无法连接"));
        }
    }
}
