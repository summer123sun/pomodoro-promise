package com.xy.promisepromise.net;

import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.Map;

/**
 * HTTP 客户端：只用系统自带的 HttpURLConnection，零第三方依赖。
 *
 * 所有方法都是阻塞的，**必须在子线程调用**（AppController 统一调度）。
 * 服务端开启 PP_TOKEN 时自动带上 Authorization: Bearer <token>；
 * 令牌为空时不带该头，与 Web 端行为一致。
 */
public class ApiClient {

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 15000;

    private final String baseUrl;
    private final String token;

    public ApiClient(String baseUrl, String token) {
        String b = (baseUrl == null) ? "" : baseUrl.trim();
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        this.baseUrl = b;
        this.token = (token == null) ? "" : token.trim();
    }

    public String baseUrl() {
        return baseUrl;
    }

    public Map<String, Object> get(String path) throws ApiException {
        return request("GET", path, null);
    }

    public Map<String, Object> post(String path, Object body) throws ApiException {
        return request("POST", path, body);
    }

    public Map<String, Object> put(String path, Object body) throws ApiException {
        return request("PUT", path, body);
    }

    public Map<String, Object> patch(String path, Object body) throws ApiException {
        return request("PATCH", path, body);
    }

    public Map<String, Object> delete(String path) throws ApiException {
        return request("DELETE", path, null);
    }

    /** 统一请求入口。public 供 AppController 的通用写操作复用。 */
    public Map<String, Object> request(String method, String path, Object body) throws ApiException {
        HttpURLConnection conn = null;
        int status = 0;
        try {
            URL url = new URL(baseUrl + path);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Accept", "application/json");
            if (!token.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + token);
            }
            if (body != null) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                byte[] payload = JsonWriter.write(body).getBytes(UTF8);
                conn.setFixedLengthStreamingMode(payload.length);
                OutputStream os = conn.getOutputStream();
                try {
                    os.write(payload);
                } finally {
                    os.close();
                }
            }
            status = conn.getResponseCode();
            String text = readAll(status >= 400 ? conn.getErrorStream() : conn.getInputStream());
            Map<String, Object> data = null;
            if (text != null && text.trim().length() > 0) {
                try {
                    data = Json.parseObject(text);
                } catch (Json.JsonException e) {
                    throw new ApiException(status, "服务端响应格式错误：" + e.getMessage());
                }
            }
            if (status < 200 || status >= 300) {
                String msg = null;
                if (data != null && data.get("error") instanceof String) {
                    msg = (String) data.get("error");
                }
                throw new ApiException(status, (msg == null || msg.isEmpty()) ? ("请求失败（" + status + "）") : msg);
            }
            if (data == null) {
                throw new ApiException(status, "服务端返回了空响应");
            }
            return data;
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            String msg = (e.getMessage() == null) ? e.toString() : e.getMessage();
            throw new ApiException(status, "无法连接服务器：" + msg);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String readAll(InputStream in) throws IOException {
        if (in == null) {
            return "";
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        try {
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        } finally {
            in.close();
        }
        return new String(out.toByteArray(), UTF8);
    }
}
