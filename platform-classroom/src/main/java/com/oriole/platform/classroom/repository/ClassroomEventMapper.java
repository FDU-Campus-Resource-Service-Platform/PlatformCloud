package com.oriole.platform.classroom.repository;

import com.oriole.platform.classroom.api.ClassroomModels.Status;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ClassroomEventMapper {
    record Event(long id, String applicationId, long applicantId, Long actorId, String actionCode,
            Status status, String notice, LocalDateTime occurredAt, int attempts) {}

    @Insert("""
            <script>
            INSERT INTO classroom_events(application_id, applicant_id, actor_id, action_code, status, notice, occurred_at)
            SELECT id, applicant_id, #{actor}, #{action}, status, #{notice}, #{now} FROM classroom_bookings
            WHERE id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    int append(List<String> ids, Long actor, String action, String notice, LocalDateTime now);

    // 同一申请只投递最早未确认事件，避免重试让旧状态通知晚于撤销结果。
    @Select("""
            SELECT id, application_id, applicant_id, actor_id, action_code, status, notice, occurred_at, attempts
            FROM classroom_events e WHERE delivered_at IS NULL
              AND (next_attempt_at IS NULL OR next_attempt_at <= #{now})
              AND NOT EXISTS (SELECT 1 FROM classroom_events older WHERE older.application_id=e.application_id
                              AND older.delivered_at IS NULL AND older.id < e.id)
            ORDER BY id LIMIT 20
            """)
    List<Event> due(LocalDateTime now);

    @Update("""
            UPDATE classroom_events SET attempts=attempts+1, next_attempt_at=#{retryAt}
            WHERE id=#{id} AND delivered_at IS NULL AND attempts=#{attempts}
              AND (next_attempt_at IS NULL OR next_attempt_at <= #{now})
            """)
    int claim(long id, int attempts, LocalDateTime now, LocalDateTime retryAt);

    @Update("""
            UPDATE classroom_events SET delivered_at=#{now}, next_attempt_at=NULL
            WHERE id=#{id} AND delivered_at IS NULL AND attempts=#{attempt}
            """)
    int complete(long id, int attempt, LocalDateTime now);
}
