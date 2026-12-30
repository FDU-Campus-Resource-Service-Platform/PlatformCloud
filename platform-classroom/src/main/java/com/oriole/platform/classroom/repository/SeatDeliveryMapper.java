package com.oriole.platform.classroom.repository;

import com.oriole.platform.classroom.api.ClassroomModels.Status;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface SeatDeliveryMapper {
    record Delivery(String id, long applicantId, long roomId, LocalDateTime startsAt, LocalDateTime endsAt,
            int seatAttempts, Status status) {}

    @Select("""
            SELECT id, applicant_id, room_id, starts_at, ends_at, seat_attempts, status FROM classroom_bookings
            WHERE status IN ('AWAITING_SEAT_CONFIRMATION','CANCELLING')
              AND (seat_next_attempt_at IS NULL OR seat_next_attempt_at <= #{now})
            ORDER BY seat_next_attempt_at, starts_at, id LIMIT 20
            """)
    List<Delivery> due(LocalDateTime now);

    // 调用前持久化重试时间。进程中断时其他实例可在到期后接手。
    @Update("""
            UPDATE classroom_bookings SET seat_attempts = seat_attempts + 1, seat_next_attempt_at = #{retryAt}
            WHERE id = #{id} AND status = #{expected} AND seat_attempts = #{attempts}
              AND (seat_next_attempt_at IS NULL OR seat_next_attempt_at <= #{now})
            """)
    int claim(String id, Status expected, int attempts, LocalDateTime now, LocalDateTime retryAt);

    @Update("""
            UPDATE classroom_bookings SET status = #{status}, seat_next_attempt_at = NULL
            WHERE id = #{id} AND status = #{expected} AND seat_attempts = #{attempt}
            """)
    int complete(String id, Status expected, int attempt, Status status);
}
