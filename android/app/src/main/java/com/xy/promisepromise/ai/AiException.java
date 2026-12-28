package com.xy.promisepromise.ai;

/**
 * AI 调用失败分类（需求 §1.2「失败分类清晰」）。
 *
 * 分类枚举与界面文案一一对应，便于按类别给出可读的中文提示：
 *   NOT_CONFIGURED      未填写接口地址或模型名
 *   INSECURE_URL       地址是明文 http:// 且未显式放行
 *   NETWORK_UNREACHABLE 网络不可达（域名解析失败 / 连接被拒 / 其它 IO 异常）
 *   TIMEOUT            请求超时
 *   AUTH_FAILED        服务端返回 401 / 403（鉴权失败）
 *   RATE_LIMITED       服务端返回 429（限流）
 *   BAD_REQUEST        服务端返回其它 4xx（请求本身有误）
 *   SERVER_ERROR       服务端返回 5xx
 *   BAD_RESPONSE       响应不是预期的 OpenAI 兼容结构
 *
 * 异常消息里只保留服务端返回的简短说明，不含 API Key 与请求体。
 */
public final class AiException extends Exception {

    /** 失败分类。 */
    public enum Reason {
        NOT_CONFIGURED,
        INSECURE_URL,
        NETWORK_UNREACHABLE,
        TIMEOUT,
        AUTH_FAILED,
        RATE_LIMITED,
        BAD_REQUEST,
        SERVER_ERROR,
        BAD_RESPONSE
    }

    public final Reason reason;

    public AiException(Reason reason, String message) {
        super(message);
        this.reason = (reason == null) ? Reason.BAD_RESPONSE : reason;
    }
}
