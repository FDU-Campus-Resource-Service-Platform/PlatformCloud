package com.oriole.platform.resource.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.oriole.platform.common.persistence.AuditedEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("resource_seats")
public class Seat extends AuditedEntity {
    private Long roomId;
    private String code;
    private String name;
    private String seatType;
    private String features;
    private String status;
}
