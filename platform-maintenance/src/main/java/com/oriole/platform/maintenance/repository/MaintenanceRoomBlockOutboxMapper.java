package com.oriole.platform.maintenance.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oriole.platform.maintenance.domain.MaintenanceRoomBlockOutbox;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface MaintenanceRoomBlockOutboxMapper extends BaseMapper<MaintenanceRoomBlockOutbox> {

    @Select("SELECT * FROM maintenance_room_block_outbox "
            + "WHERE status = 'PENDING' AND next_attempt_at <= #{now} ORDER BY next_attempt_at, id LIMIT #{limit}")
    List<MaintenanceRoomBlockOutbox> findPending(@Param("now") LocalDateTime now, @Param("limit") int limit);

    @Update("UPDATE maintenance_room_block_outbox SET status = 'DELIVERED', last_error = NULL, "
            + "updated_at = #{now} WHERE id = #{outboxId} AND status = 'PENDING'")
    int markDelivered(@Param("outboxId") long outboxId, @Param("now") LocalDateTime now);

    @Update("UPDATE maintenance_room_block_outbox SET attempt_count = #{attemptCount}, "
            + "next_attempt_at = #{nextAttemptAt}, last_error = #{lastError}, updated_at = #{now} "
            + "WHERE id = #{outboxId} AND status = 'PENDING' AND attempt_count = #{attemptCount} - 1")
    int scheduleRetry(@Param("outboxId") long outboxId, @Param("attemptCount") int attemptCount,
            @Param("nextAttemptAt") LocalDateTime nextAttemptAt,
            @Param("lastError") String lastError, @Param("now") LocalDateTime now);
}
