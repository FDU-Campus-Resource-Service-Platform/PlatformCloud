package com.oriole.platform.support.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oriole.platform.support.domain.AuditEvent;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AuditEventMapper extends BaseMapper<AuditEvent> {

    @Select({"<script>", "SELECT * FROM support_audit_events WHERE 1=1",
            "<if test='actorUserId != null'>AND actor_user_id = #{actorUserId}</if>",
            "<if test=\"moduleCode != null and moduleCode != ''\">AND module_code = #{moduleCode}</if>",
            "<if test=\"actionCode != null and actionCode != ''\">AND action_code = #{actionCode}</if>",
            "<if test=\"targetType != null and targetType != ''\">AND target_type = #{targetType}</if>",
            "<if test=\"targetId != null and targetId != ''\">AND target_id = #{targetId}</if>",
            "ORDER BY occurred_at DESC, id DESC LIMIT #{limit} OFFSET #{offset}", "</script>"})
    List<AuditEvent> search(@Param("actorUserId") Long actorUserId, @Param("moduleCode") String moduleCode,
            @Param("actionCode") String actionCode, @Param("targetType") String targetType,
            @Param("targetId") String targetId, @Param("limit") int limit, @Param("offset") long offset);
}
