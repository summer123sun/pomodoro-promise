package com.xy.promisepromise.ai;

/**
 * AI 复盘分析配置（设备级，区别于按档案分区的业务状态）。
 *
 * 配置由用户在「设置 → AI 分析设置」填写：接口地址、模型名、API Key、明文 HTTP 开关、
 * 请求超时秒数、System 提示词。本类是纯 Java 值对象，JVM 单元测试可直接构造。
 *
 * 安全约定（依据需求 §1.4）：
 *   - API Key 只进入鉴权请求头，不参与日志、不进入错误提示、不进入提示词正文；
 *   - 默认只允许 https，http:// 需显式打开 allowPlaintextHttp 才能通过校验。
 */
public final class AiConfig {

    /** 默认请求超时（秒）。 */
    public static final int DEFAULT_TIMEOUT_SECONDS = 30;

    /** 超时下限（秒）：低于该值的设置按下限处理，避免瞬时失败。 */
    public static final int MIN_TIMEOUT_SECONDS = 5;

    /** 超时上限（秒）：避免界面长时间停在加载态。 */
    public static final int MAX_TIMEOUT_SECONDS = 300;

    /** 接口地址示例占位（仅用于界面提示，不会写入配置）。 */
    public static final String BASE_URL_PLACEHOLDER = "https://api.openai.com/v1";

    /** OpenAI 兼容的对话补全路径。 */
    public static final String CHAT_COMPLETIONS_PATH = "/chat/completions";

    /** 接口地址（已去掉结尾斜杠）。 */
    public final String baseUrl;

    /** 模型名。 */
    public final String model;

    /** API Key（可能为空：局域网自建模型允许不带鉴权）。 */
    public final String apiKey;

    /** 是否允许明文 http://（默认关闭，仅供局域网自建模型使用）。 */
    public final boolean allowPlaintextHttp;

    /** 请求超时秒数（已收敛到 [MIN_TIMEOUT_SECONDS, MAX_TIMEOUT_SECONDS]）。 */
    public final int timeoutSeconds;

    /** System 提示词（空串表示使用内置默认提示词）。 */
    public final String systemPrompt;

    public AiConfig(String baseUrl, String model, String apiKey, boolean allowPlaintextHttp,
                    int timeoutSeconds, String systemPrompt) {
        this.baseUrl = normalizeBaseUrl(baseUrl);
        this.model = (model == null) ? "" : model.trim();
        this.apiKey = (apiKey == null) ? "" : apiKey.trim();
        this.allowPlaintextHttp = allowPlaintextHttp;
        this.timeoutSeconds = clampTimeout(timeoutSeconds);
        this.systemPrompt = (systemPrompt == null) ? "" : systemPrompt.trim();
    }

    /** 空配置（未填写任何一项）。 */
    public static AiConfig empty() {
        return new AiConfig("", "", "", false, DEFAULT_TIMEOUT_SECONDS, "");
    }

    /** 是否已具备发起请求的最小条件（接口地址 + 模型名）。 */
    public boolean isConfigured() {
        return !baseUrl.isEmpty() && !model.isEmpty();
    }

    /** 接口地址是否为明文 http://。 */
    public boolean isPlaintext() {
        return baseUrl.regionMatches(true, 0, "http://", 0, "http://".length());
    }

    /** 明文地址在未显式放行时不可用。 */
    public boolean isPlaintextBlocked() {
        return isPlaintext() && !allowPlaintextHttp;
    }

    /** 对话补全完整地址。 */
    public String chatCompletionsUrl() {
        return baseUrl + CHAT_COMPLETIONS_PATH;
    }

    /** 去掉首尾空白与结尾斜杠。 */
    public static String normalizeBaseUrl(String url) {
        String u = (url == null) ? "" : url.trim();
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        return u;
    }

    /** 超时秒数收敛到合法区间。 */
    public static int clampTimeout(int seconds) {
        if (seconds < MIN_TIMEOUT_SECONDS) return MIN_TIMEOUT_SECONDS;
        if (seconds > MAX_TIMEOUT_SECONDS) return MAX_TIMEOUT_SECONDS;
        return seconds;
    }
}
