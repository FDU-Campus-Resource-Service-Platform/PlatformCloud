package com.oriole.platform.resource.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oriole.platform.resource.domain.Campus;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CampusMapper extends BaseMapper<Campus> {

    @Select("SELECT COUNT(*) FROM resource_campuses")
    long countCampuses();
}
