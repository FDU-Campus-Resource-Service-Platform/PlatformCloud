package com.oriole.platform.common.api;

import com.oriole.platform.common.core.domain.IResult;
import java.io.Serializable;

/** 兼容 Wisepen 的统一业务响应。业务错误通过 code/key 表达，HTTP 状态保留用于传输层错误。 */
public record R<T>(Integer code, String key, String msg, T data) implements Serializable {

    public static <T> R<T> ok() {
        return new R<>(200, null, null, null);
    }

    public static <T> R<T> ok(T data) {
        return new R<>(200, null, null, data);
    }

    public static <T> R<T> ok(IResult result) {
        return new R<>(200, result.getKey().toString(), result.getMsg(), null);
    }

    public static <T> R<T> ok(IResult result, T data) {
        return new R<>(200, result.getKey().toString(), result.getMsg(), data);
    }

    public static <T> R<T> fail(IResult result) {
        return new R<>(result.getCode(), result.getKey().toString(), result.getMsg(), null);
    }

    public static <T> R<T> fail(IResult result, String message) {
        return new R<>(result.getCode(), result.getKey().toString(),
                message == null ? result.getMsg() : message, null);
    }

    public static <T> R<T> fail(IResult result, String message, T data) {
        return new R<>(result.getCode(), result.getKey().toString(),
                message == null ? result.getMsg() : message, data);
    }
}
