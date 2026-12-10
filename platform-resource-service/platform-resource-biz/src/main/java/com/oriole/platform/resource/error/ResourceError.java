package com.oriole.platform.resource.error;

import com.oriole.platform.common.core.domain.IResult;
import com.oriole.platform.common.core.domain.IBusinessSubject;
import com.oriole.platform.common.core.domain.ResultKey;
import com.oriole.platform.common.core.domain.enums.BusinessDomain;
import com.oriole.platform.common.core.exception.ErrorReason;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import java.util.Locale;

@Getter
@RequiredArgsConstructor
public enum ResourceError implements IResult {
    BOOTSTRAP_TOKEN_INVALID(4111, ResourceSubject.BOOTSTRAP, ErrorReason.UNAUTHENTICATED, "资源初始化令牌无效"),
    RESOURCE_BOOTSTRAP_ALREADY_COMPLETED(4112, ResourceSubject.BOOTSTRAP, ErrorReason.ALREADY_EXISTS, "校区初始化只能执行一次"),
    CAMPUS_CODE_EXISTS(4211, ResourceSubject.CAMPUS, ErrorReason.ALREADY_EXISTS, "校区编码已存在"),
    CAMPUS_NOT_FOUND(4212, ResourceSubject.CAMPUS, ErrorReason.NOT_FOUND, "校区不存在"),
    BUILDING_CODE_EXISTS(4311, ResourceSubject.BUILDING, ErrorReason.ALREADY_EXISTS, "该校区内楼宇编码已存在"),
    BUILDING_NOT_FOUND(4312, ResourceSubject.BUILDING, ErrorReason.NOT_FOUND, "楼宇不存在"),
    FLOOR_CODE_EXISTS(4411, ResourceSubject.FLOOR, ErrorReason.ALREADY_EXISTS, "该楼宇内楼层编码已存在"),
    FLOOR_NOT_FOUND(4412, ResourceSubject.FLOOR, ErrorReason.NOT_FOUND, "楼层不存在"),
    ROOM_CODE_EXISTS(4511, ResourceSubject.ROOM, ErrorReason.ALREADY_EXISTS, "该楼层内房间编码已存在"),
    ROOM_NOT_FOUND(4512, ResourceSubject.ROOM, ErrorReason.NOT_FOUND, "房间不存在"),
    INVALID_ROOM_STATUS(4513, ResourceSubject.ROOM, ErrorReason.INVALID, "房间状态只能是 ACTIVE 或 INACTIVE"),
    SEAT_CODE_EXISTS(4611, ResourceSubject.SEAT, ErrorReason.ALREADY_EXISTS, "该房间内座位编码已存在"),
    SEAT_NOT_FOUND(4612, ResourceSubject.SEAT, ErrorReason.NOT_FOUND, "座位不存在"),
    INVALID_SEAT_MASTER_STATUS(4613, ResourceSubject.SEAT, ErrorReason.INVALID, "主数据状态只能是 ACTIVE 或 INACTIVE");

    private final Integer code;
    private final ResultKey key;
    private final String message;

    ResourceError(int code, ResourceSubject subject, ErrorReason reason, String message) {
        this.code = code;
        this.key = new ResultKey(BusinessDomain.RESOURCE, subject, reason);
        this.message = message;
    }

    @Override
    public String getMsg() { return message; }

    @RequiredArgsConstructor
    public enum ResourceSubject implements IBusinessSubject {
        BOOTSTRAP, CAMPUS, BUILDING, FLOOR, ROOM, SEAT;
        @Override public String key() { return name().toLowerCase(Locale.ROOT); }
    }
}
