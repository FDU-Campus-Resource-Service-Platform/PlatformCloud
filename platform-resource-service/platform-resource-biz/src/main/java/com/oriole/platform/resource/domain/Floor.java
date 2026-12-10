package com.oriole.platform.resource.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.oriole.platform.common.persistence.AuditedEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("resource_floors")
public class Floor extends AuditedEntity {
    private Long buildingId;
    private String code;
    private String name;
    private Integer sortOrder;
}
