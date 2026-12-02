package com.xy.promisepromise.net;

/** API 调用失败（HTTP 错误码 + 服务端返回的 error 文案）。 */
public class ApiException extends Exception {

    private final int status;

    public ApiException(int status, String message) {
        super(message);
        this.status = status;
    }

    /** HTTP 状态码；0 表示网络层异常（连不上、超时等） */
    public int status() {
        return status;
    }
}
