package com.xy.promisepromise.engine;

/** 领域规则错误（对应服务端 RuleError，statusCode=400）。 */
public class RuleException extends RuntimeException {
    public RuleException(String message) {
        super(message);
    }
}
