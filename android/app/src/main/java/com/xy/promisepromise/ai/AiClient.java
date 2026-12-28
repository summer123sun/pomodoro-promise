package com.xy.promisepromise.ai;

import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 模型调用（OpenAI 兼容接口，零第三方依赖，只用系统自带的 HttpURLConnection）。
 *
 * 请求契约：
 *   POST {baseUrl}/chat/completions
 *   Authorization: Bearer {apiKey}（apiKey 为空时省略该头，兼容局域网自建模型）
 *   Content-Type: application/json; charset=utf-8
 *   {"model": "...", "messages": [{"role":"system","content":"..."},
 *                                 {"role":"user","content":"..."}],
 *    "temperature": 0.4}
 *
 * 响应契约（只取这一条路径）：
 *   choices[0].message.content
 *
 * 所有方法都是阻塞的，必须在子线程调用。任何失败都以 {@link AiException} 抛出，
 * 异常消息里不含 API Key 与请求体。
 */
public final class AiClient {

    /** 请求采样温度（固定值，避免界面暴露无意义的可调项）。 */
    public static final double TEMPERATURE = 0.4d;

    /** 鉴权头名称。 */
    public static final String HEADER_AUTHORIZATION = "Authorization";

    /** 服务端错误信息最大保留长度（避免把整页 HTML 塞进界面）。 */
    private static final int MAX_ERROR_DETAIL = 200;

    private static final Charset UTF8 = Charset.forName("UTF-8");

    /** 一次 HTTP 往返的结果。 */
    public static final class Response {
        public final int status;
        public final String body;

        public Response(int status, String body) {
            this.status = status;
            this.body = (body == null) ? "" : body;
        }
    }

    /** 可注入的传输层（便于 JVM 单元测试替换为假响应）。 */
    public interface Transport {
        Response post(String url, Map<String, String> headers, String jsonBody, int timeoutSeconds)
                throws Exception;
    }

    private final Transport transport;

    public AiClient() {
        this(new HttpTransport());
    }

    public AiClient(Transport transport) {
        this.transport = transport;
    }

    /**
     * 拼装请求体。
     *
     * @param model        模型名
     * @param systemPrompt System 提示词
     * @param userPrompt   User 提示词（统计摘要）
     */
    public static String buildRequestBody(String model, String systemPrompt, String userPrompt) {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("model", model == null ? "" : model);
        List<Object> messages = new ArrayList<Object>();
        messages.add(message("system", systemPrompt));
        messages.add(message("user", userPrompt));
        body.put("messages", messages);
        body.put("temperature", Double.valueOf(TEMPERATURE));
        return JsonWriter.write(body);
    }

    private static Map<String, Object> message(String role, String content) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("role", role);
        m.put("content", content == null ? "" : content);
        return m;
    }

    /** 用统计摘要发起一次对话补全，返回模型原文。 */
    public String requestCompletion(AiConfig config, AiSummary summary) throws AiException {
        return requestCompletion(config,
                AiPrompt.systemPrompt(config),
                AiPrompt.userPrompt(summary));
    }

    /** 发起一次对话补全，返回模型原文。 */
    public String requestCompletion(AiConfig config, String systemPrompt, String userPrompt)
            throws AiException {
        if (config == null || !config.isConfigured()) {
            throw new AiException(AiException.Reason.NOT_CONFIGURED, "尚未填写模型接口地址或模型名");
        }
        if (config.isPlaintextBlocked()) {
            throw new AiException(AiException.Reason.INSECURE_URL,
                    "接口地址是明文 http://，需要先在 AI 分析设置里显式允许明文 HTTP");
        }
        String body = buildRequestBody(config.model, systemPrompt, userPrompt);
        Response response;
        try {
            response = transport.post(config.chatCompletionsUrl(), buildHeaders(config.apiKey), body,
                    config.timeoutSeconds);
        } catch (SocketTimeoutException e) {
            throw new AiException(AiException.Reason.TIMEOUT, "请求超时（"
                    + config.timeoutSeconds + " 秒），模型服务没有在时限内响应");
        } catch (UnknownHostException e) {
            throw new AiException(AiException.Reason.NETWORK_UNREACHABLE, "无法解析接口地址，检查地址是否写对");
        } catch (ConnectException e) {
            throw new AiException(AiException.Reason.NETWORK_UNREACHABLE, "连接不上模型服务，检查地址与端口");
        } catch (NoRouteToHostException e) {
            throw new AiException(AiException.Reason.NETWORK_UNREACHABLE, "连不上模型服务，检查网络是否可达");
        } catch (IOException e) {
            throw new AiException(AiException.Reason.NETWORK_UNREACHABLE, "网络不可达：" + safeMessage(e));
        } catch (Exception e) {
            throw new AiException(AiException.Reason.NETWORK_UNREACHABLE, "调用模型失败：" + safeMessage(e));
        }
        if (response == null) {
            throw new AiException(AiException.Reason.BAD_RESPONSE, "模型服务没有返回内容");
        }
        return extractContent(response);
    }

    /**
     * 构造请求头。
     *
     * API Key 只出现在这里（鉴权头），不进入请求体、错误消息与日志。
     *
     * @param apiKey 密钥（为空时省略鉴权头，兼容局域网自建模型）
     */
    public static Map<String, String> buildHeaders(String apiKey) {
        Map<String, String> headers = new LinkedHashMap<String, String>();
        headers.put("Accept", "application/json");
        headers.put("Content-Type", "application/json; charset=utf-8");
        String key = (apiKey == null) ? "" : apiKey.trim();
        if (!key.isEmpty()) {
            headers.put(HEADER_AUTHORIZATION, "Bearer " + key);
        }
        return headers;
    }

    /** 按状态码与响应结构做失败分类。 */
    private String extractContent(Response response) throws AiException {
        int status = response.status;
        if (status == 401 || status == 403) {
            throw new AiException(AiException.Reason.AUTH_FAILED,
                    "鉴权失败（HTTP " + status + "），检查 API Key 是否正确");
        }
        if (status == 429) {
            throw new AiException(AiException.Reason.RATE_LIMITED,
                    "请求被限流（HTTP 429），稍后再试");
        }
        if (status >= 400 && status < 500) {
            throw new AiException(AiException.Reason.BAD_REQUEST,
                    "请求被拒绝（HTTP " + status + "）" + detailOf(response.body));
        }
        if (status >= 500) {
            throw new AiException(AiException.Reason.SERVER_ERROR,
                    "模型服务出错（HTTP " + status + "）" + detailOf(response.body));
        }
        if (status < 200 || status >= 300) {
            throw new AiException(AiException.Reason.BAD_RESPONSE,
                    "接口地址可能有误（HTTP " + status + "），检查是否填到 /v1 这类根地址");
        }
        Map<String, Object> root;
        try {
            root = Json.parseObject(response.body);
        } catch (RuntimeException e) {
            throw new AiException(AiException.Reason.BAD_RESPONSE,
                    "模型返回的内容不是合法 JSON，接口地址可能不是 OpenAI 兼容接口");
        }
        Object choices = root.get("choices");
        if (!(choices instanceof List) || ((List<?>) choices).isEmpty()) {
            throw new AiException(AiException.Reason.BAD_RESPONSE,
                    "模型返回的内容缺少 choices 字段，接口地址可能不是 OpenAI 兼容接口");
        }
        Map<String, Object> first = Values.asMap(((List<?>) choices).get(0));
        Map<String, Object> message = (first == null) ? null : Values.asMap(first.get("message"));
        String content = (message == null) ? "" : Values.str(message, "content", "");
        if (content.trim().isEmpty()) {
            throw new AiException(AiException.Reason.BAD_RESPONSE,
                    "模型返回了空内容，重试一次或换一个模型");
        }
        return content;
    }

    /** 服务端错误细节（截断，去掉换行）。 */
    private static String detailOf(String body) {
        if (body == null) return "";
        String text = body.trim();
        if (text.isEmpty()) return "";
        if (text.length() > MAX_ERROR_DETAIL) text = text.substring(0, MAX_ERROR_DETAIL) + "…";
        return "：" + text.replace('\n', ' ').replace('\r', ' ');
    }

    /** 异常消息（不含任何凭据信息）。 */
    private static String safeMessage(Exception e) {
        String m = e.getMessage();
        return (m == null || m.trim().isEmpty()) ? e.getClass().getSimpleName() : m.trim();
    }

    /** 默认传输层：系统自带的 HttpURLConnection。 */
    public static final class HttpTransport implements Transport {

        @Override
        public Response post(String url, Map<String, String> headers, String jsonBody, int timeoutSeconds)
                throws Exception {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(timeoutSeconds * 1000);
                conn.setReadTimeout(timeoutSeconds * 1000);
                conn.setUseCaches(false);
                if (headers != null) {
                    for (Map.Entry<String, String> e : headers.entrySet()) {
                        conn.setRequestProperty(e.getKey(), e.getValue());
                    }
                }
                byte[] payload = jsonBody.getBytes(UTF8);
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(payload.length);
                OutputStream os = conn.getOutputStream();
                try {
                    os.write(payload);
                } finally {
                    os.close();
                }
                int status = conn.getResponseCode();
                InputStream in = (status >= 400) ? conn.getErrorStream() : conn.getInputStream();
                return new Response(status, readAll(in));
            } finally {
                if (conn != null) conn.disconnect();
            }
        }

        private static String readAll(InputStream in) throws IOException {
            if (in == null) return "";
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            try {
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            } finally {
                in.close();
            }
            return new String(out.toByteArray(), UTF8);
        }
    }
}
