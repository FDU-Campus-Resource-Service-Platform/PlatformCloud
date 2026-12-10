package com.oriole.platform.resource.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oriole.platform.resource.domain.Building;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface BuildingMapper extends BaseMapper<Building> {
}
