package com.oriole.platform.resource.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.oriole.platform.common.persistence.AuditedEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("resource_rooms")
public class Room extends AuditedEntity {
    private Long floorId;
    private Long organizationId;
    private String code;
    private String name;
    private String roomType;
    private String status;
}
