package com.oriole.platform.maintenance.error;

import com.oriole.platform.common.core.domain.IResult;
import com.oriole.platform.common.core.domain.ResultKey;
import com.oriole.platform.common.core.domain.enums.BusinessDomain;
import com.oriole.platform.common.core.exception.ErrorReason;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum MaintenanceError implements IResult {
    TICKET_NOT_FOUND(7611, new ResultKey(BusinessDomain.MAINTENANCE, MaintenanceSubject.TICKET,
            ErrorReason.NOT_FOUND), "报修工单不存在"),
    TICKET_STATE_INVALID(7621, new ResultKey(BusinessDomain.MAINTENANCE, MaintenanceSubject.TICKET,
            ErrorReason.STATE_INVALID), "当前工单状态不允许此操作"),
    TICKET_OWNER_REQUIRED(7631, new ResultKey(BusinessDomain.MAINTENANCE, MaintenanceSubject.TICKET,
            ErrorReason.PERMISSION_DENIED), "无权查看或操作该工单"),
    TICKET_ASSIGNEE_REQUIRED(7641, new ResultKey(BusinessDomain.MAINTENANCE, MaintenanceSubject.TICKET,
            ErrorReason.PERMISSION_DENIED), "仅当前维修人员可执行此操作"),
    TICKET_TECHNICIAN_PERMISSION_REQUIRED(7642, new ResultKey(BusinessDomain.MAINTENANCE,
            MaintenanceSubject.TICKET, ErrorReason.PERMISSION_DENIED), "目标用户未获得维修权限"),
    TICKET_ALREADY_EVALUATED(7651, new ResultKey(BusinessDomain.MAINTENANCE, MaintenanceSubject.TICKET,
            ErrorReason.ALREADY_EXISTS), "该工单已评价"),
    TICKET_SEAT_MISMATCH(7661, new ResultKey(BusinessDomain.MAINTENANCE, MaintenanceSubject.TICKET,
            ErrorReason.NOT_FOUND), "报修座位不存在或不属于该房间"),
    TICKET_INVALID_PAGE(7671, new ResultKey(BusinessDomain.MAINTENANCE, MaintenanceSubject.TICKET,
            ErrorReason.INVALID), "分页参数不正确");

    private final Integer code;
    private final ResultKey key;
    private final String msg;
}
