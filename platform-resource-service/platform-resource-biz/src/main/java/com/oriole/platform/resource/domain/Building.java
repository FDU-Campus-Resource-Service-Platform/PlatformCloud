package com.oriole.platform.resource.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.oriole.platform.common.persistence.AuditedEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("resource_buildings")
public class Building extends AuditedEntity {
    private Long campusId;
    private String code;
    private String name;
    private String status;
}
