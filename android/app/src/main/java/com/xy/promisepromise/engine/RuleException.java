package com.xy.promisepromise.engine;

/** 领域规则错误（业务校验失败，对应 HTTP 400 语义）。 */
public class RuleException extends RuntimeException {
    public RuleException(String message) {
        super(message);
    }
}
