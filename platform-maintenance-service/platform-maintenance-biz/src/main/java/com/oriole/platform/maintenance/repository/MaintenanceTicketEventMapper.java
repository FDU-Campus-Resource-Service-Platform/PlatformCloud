package com.oriole.platform.maintenance.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oriole.platform.maintenance.domain.MaintenanceTicketEvent;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface MaintenanceTicketEventMapper extends BaseMapper<MaintenanceTicketEvent> {
}
