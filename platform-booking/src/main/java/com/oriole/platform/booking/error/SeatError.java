package com.oriole.platform.booking.error;

import com.oriole.platform.common.core.domain.IResult;
import com.oriole.platform.common.core.domain.ResultKey;
import com.oriole.platform.common.core.domain.enums.BusinessDomain;
import com.oriole.platform.common.core.exception.ErrorReason;
import lombok.Getter;

@Getter
public enum SeatError implements IResult {
    INVALID_INTERVAL(7111, "interval", ErrorReason.INVALID, "请选择未来的起止时间，精确到秒，结束须晚于开始"),
    UNAVAILABLE(7112, "seat", ErrorReason.NOT_ALLOWED, "座位不存在或已停用"),
    OVERLAP(7113, "reservation", ErrorReason.CONFLICT, "该座位在所选时段已有预约"),
    CATALOG_FAILED(7114, "catalog", ErrorReason.EXTERNAL_FAILED, "座位目录查询失败"),
    INTERNAL_TOKEN_INVALID(7117, "integration", ErrorReason.NOT_ALLOWED, "内部服务凭证无效"),
    BLOCK_VERSION_CONFLICT(7118, "maintenance", ErrorReason.CONFLICT, "维修工单的房间或同版本限制不一致"),
    APPLICATION_MISMATCH(7119, "occupancy", ErrorReason.CONFLICT, "同一申请的房间或时段不一致");

    private final Integer code;
    private final ResultKey key;
    private final String msg;

    SeatError(int code, String subject, ErrorReason reason, String msg) {
        this.code = code;
        this.key = new ResultKey(BusinessDomain.SEAT, () -> subject, reason);
        this.msg = msg;
    }
}
