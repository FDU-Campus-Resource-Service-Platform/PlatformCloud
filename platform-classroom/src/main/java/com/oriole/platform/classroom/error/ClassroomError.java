package com.oriole.platform.classroom.error;

import com.oriole.platform.common.core.domain.IResult;
import com.oriole.platform.common.core.domain.ResultKey;
import com.oriole.platform.common.core.domain.enums.BusinessDomain;
import com.oriole.platform.common.core.exception.ErrorReason;
import lombok.Getter;

@Getter
public enum ClassroomError implements IResult {
    INVALID_INTERVAL(8111, "interval", ErrorReason.INVALID, "预约时段须在将来且精确到秒"),
    UNAVAILABLE(8112, "room", ErrorReason.NOT_ALLOWED, "教室不可用或不在可申请范围内，请重新选择教室"),
    REVIEW_CONFLICT(8113, "review", ErrorReason.CONFLICT, "审批阶段、审批人或截止时间不符合条件"),
    CATALOG_FAILED(8114, "catalog", ErrorReason.EXTERNAL_FAILED, "房间目录查询失败"),
    CANCEL_NOT_ALLOWED(8115, "cancellation", ErrorReason.NOT_ALLOWED, "申请不存在、无权撤销或已超过可撤销阶段");

    private final Integer code;
    private final ResultKey key;
    private final String msg;

    ClassroomError(int code, String subject, ErrorReason reason, String msg) {
        this.code = code;
        this.key = new ResultKey(BusinessDomain.CLASSROOM, () -> subject, reason);
        this.msg = msg;
    }
}
