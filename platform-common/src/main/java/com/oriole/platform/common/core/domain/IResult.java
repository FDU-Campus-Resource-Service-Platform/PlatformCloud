package com.oriole.platform.common.core.domain;

public interface IResult {
    Integer getCode();
    ResultKey getKey();
    String getMsg();
}
