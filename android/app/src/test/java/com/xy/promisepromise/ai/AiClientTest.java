package com.xy.promisepromise.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Map;

/**
 * AI 调用链路的单测：请求体与鉴权头构造、响应解析、失败分类映射。
 *
 * 传输层用假实现替换，因此本测试不触网。
 */
public class AiClientTest {

    /** 记录收到的请求，便于断言请求体与鉴权头。 */
    private static final class FakeTransport implements AiClient.Transport {
        String url;
        Map<String, String> headers;
        String body;
        int timeoutSeconds;
        int status = 200;
        String response = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"完成情况：很好\"}}]}";
        Exception failure;

        @Override
        public AiClient.Response post(String url, Map<String, String> headers, String jsonBody,
                                      int timeoutSeconds) throws Exception {
            this.url = url;
            this.headers = headers;
            this.body = jsonBody;
            this.timeoutSeconds = timeoutSeconds;
            if (failure != null) throw failure;
            return new AiClient.Response(status, response);
        }
    }

    private static AiConfig config() {
        return new AiConfig("https://api.example.com/v1", "demo-model", "sk-test-key",
                false, 42, "");
    }

    @Test
    public void 请求体包含模型名与两条消息与温度() {
        String body = AiClient.buildRequestBody("demo-model", "系统提示", "统计摘要");
        assertTrue(body.contains("\"model\":\"demo-model\""));
        assertTrue(body.contains("\"role\":\"system\""));
        assertTrue(body.contains("\"content\":\"系统提示\""));
        assertTrue(body.contains("\"role\":\"user\""));
        assertTrue(body.contains("\"content\":\"统计摘要\""));
        assertTrue(body.contains("\"temperature\":0.4"));
    }

    @Test
    public void 鉴权头为Bearer并且密钥不进入请求体() {
        FakeTransport transport = new FakeTransport();
        AiClient client = new AiClient(transport);
        String reply = null;
        try {
            reply = client.requestCompletion(config(), "系统提示", "统计摘要");
        } catch (AiException e) {
            fail("不应该失败：" + e.getMessage());
        }
        assertEquals("完成情况：很好", reply);
        assertEquals("https://api.example.com/v1/chat/completions", transport.url);
        assertEquals("Bearer sk-test-key", transport.headers.get("Authorization"));
        assertEquals("application/json; charset=utf-8", transport.headers.get("Content-Type"));
        assertFalse("密钥不得出现在请求体里", transport.body.contains("sk-test-key"));
        assertEquals(42, transport.timeoutSeconds);
    }

    @Test
    public void 没有密钥时省略鉴权头() {
        Map<String, String> headers = AiClient.buildHeaders("");
        assertFalse(headers.containsKey("Authorization"));
        assertTrue(headers.containsKey("Accept"));
    }

    @Test
    public void 解析响应里的choices首条消息内容() {
        FakeTransport transport = new FakeTransport();
        transport.response = "{\"choices\":[{\"message\":{\"content\":\"完成情况：甲\"}},"
                + "{\"message\":{\"content\":\"忽略\"}}]}";
        try {
            String reply = new AiClient(transport).requestCompletion(config(), "s", "u");
            assertEquals("完成情况：甲", reply);
        } catch (AiException e) {
            fail("不应该失败：" + e.getMessage());
        }
    }

    @Test
    public void 未配置时归类为未配置() {
        try {
            new AiClient(new FakeTransport()).requestCompletion(AiConfig.empty(), "s", "u");
            fail("应该抛出异常");
        } catch (AiException e) {
            assertEquals(AiException.Reason.NOT_CONFIGURED, e.reason);
        }
    }

    @Test
    public void 明文地址未放行时归类为不安全地址() {
        AiConfig plain = new AiConfig("http://127.0.0.1:9/v1", "m", "k", false, 30, "");
        try {
            new AiClient(new FakeTransport()).requestCompletion(plain, "s", "u");
            fail("应该抛出异常");
        } catch (AiException e) {
            assertEquals(AiException.Reason.INSECURE_URL, e.reason);
        }
    }

    @Test
    public void 明文地址放行后可以发起请求() {
        AiConfig plain = new AiConfig("http://127.0.0.1:9/v1", "m", "k", true, 30, "");
        FakeTransport transport = new FakeTransport();
        try {
            new AiClient(transport).requestCompletion(plain, "s", "u");
            assertEquals("http://127.0.0.1:9/v1/chat/completions", transport.url);
        } catch (AiException e) {
            fail("不应该失败：" + e.getMessage());
        }
    }

    @Test
    public void 鉴权失败与限流按状态码分类() {
        assertReason(401, AiException.Reason.AUTH_FAILED);
        assertReason(403, AiException.Reason.AUTH_FAILED);
        assertReason(429, AiException.Reason.RATE_LIMITED);
        assertReason(400, AiException.Reason.BAD_REQUEST);
        assertReason(404, AiException.Reason.BAD_REQUEST);
        assertReason(500, AiException.Reason.SERVER_ERROR);
        assertReason(503, AiException.Reason.SERVER_ERROR);
    }

    @Test
    public void 响应格式异常归类为响应异常() {
        FakeTransport transport = new FakeTransport();
        transport.response = "not a json";
        try {
            new AiClient(transport).requestCompletion(config(), "s", "u");
            fail("应该抛出异常");
        } catch (AiException e) {
            assertEquals(AiException.Reason.BAD_RESPONSE, e.reason);
        }

        transport.response = "{\"foo\":1}";
        try {
            new AiClient(transport).requestCompletion(config(), "s", "u");
            fail("应该抛出异常");
        } catch (AiException e) {
            assertEquals(AiException.Reason.BAD_RESPONSE, e.reason);
        }

        transport.response = "{\"choices\":[{\"message\":{\"content\":\"  \"}}]}";
        try {
            new AiClient(transport).requestCompletion(config(), "s", "u");
            fail("应该抛出异常");
        } catch (AiException e) {
            assertEquals(AiException.Reason.BAD_RESPONSE, e.reason);
        }
    }

    @Test
    public void 超时与网络不可达各自归类() {
        FakeTransport transport = new FakeTransport();
        transport.failure = new SocketTimeoutException("timeout");
        try {
            new AiClient(transport).requestCompletion(config(), "s", "u");
            fail("应该抛出异常");
        } catch (AiException e) {
            assertEquals(AiException.Reason.TIMEOUT, e.reason);
        }

        transport.failure = new UnknownHostException("api.example.com");
        try {
            new AiClient(transport).requestCompletion(config(), "s", "u");
            fail("应该抛出异常");
        } catch (AiException e) {
            assertEquals(AiException.Reason.NETWORK_UNREACHABLE, e.reason);
        }
    }

    @Test
    public void 失败消息里不含密钥() {
        FakeTransport transport = new FakeTransport();
        transport.status = 401;
        transport.response = "{\"error\":\"bad key\"}";
        try {
            new AiClient(transport).requestCompletion(config(), "s", "u");
            fail("应该抛出异常");
        } catch (AiException e) {
            assertFalse(e.getMessage().contains("sk-test-key"));
        }
    }

    private static void assertReason(int status, AiException.Reason expected) {
        FakeTransport transport = new FakeTransport();
        transport.status = status;
        transport.response = "{\"error\":\"x\"}";
        try {
            new AiClient(transport).requestCompletion(config(), "s", "u");
            fail("应该抛出异常");
        } catch (AiException e) {
            assertEquals(expected, e.reason);
        }
    }
}
