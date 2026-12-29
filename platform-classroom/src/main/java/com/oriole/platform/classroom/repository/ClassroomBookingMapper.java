package com.oriole.platform.classroom.repository;

import com.oriole.platform.classroom.api.ClassroomModels.Booking;
import com.oriole.platform.classroom.api.ClassroomModels.Status;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.*;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ClassroomBookingMapper {
    @Insert("""
            INSERT INTO classroom_bookings(id, applicant_id, room_id, purpose, starts_at, ends_at, status)
            VALUES (#{id}, #{applicantId}, #{roomId}, #{purpose}, #{startsAt}, #{endsAt}, #{status})
            """)
    void insert(Booking booking);

    @Select("""
            SELECT id, applicant_id, room_id, purpose, starts_at, ends_at, status FROM classroom_bookings
            WHERE applicant_id = #{applicantId} ORDER BY starts_at DESC, id DESC LIMIT #{size} OFFSET #{offset}
            """)
    List<Booking> mine(long applicantId, int size, long offset);

    @Select("""
            SELECT id, applicant_id, room_id, purpose, starts_at, ends_at, status FROM classroom_bookings
            WHERE status = #{stage} AND starts_at > #{now} AND applicant_id <> #{actor}
                AND (first_reviewer IS NULL OR first_reviewer <> #{actor})
            ORDER BY starts_at, id LIMIT #{size} OFFSET #{offset}
            """)
    List<Booking> pending(long actor, Status stage, LocalDateTime now, int size, long offset);

    @Update("""
            UPDATE classroom_bookings SET status=#{next}, first_reviewer=#{actor}, first_comment=#{comment},
                first_reviewed_at=#{now} WHERE id=#{id} AND status='FIRST_REVIEW'
                AND applicant_id <> #{actor} AND starts_at > #{now}
            """)
    int reviewFirst(String id, long actor, String comment, Status next, LocalDateTime now);

    @Update("""
            UPDATE classroom_bookings SET status=#{next}, final_reviewer=#{actor}, final_comment=#{comment},
                final_reviewed_at=#{now} WHERE id=#{id} AND status='FINAL_REVIEW' AND first_reviewer <> #{actor}
                AND applicant_id <> #{actor} AND starts_at > #{now}
            """)
    int reviewFinal(String id, long actor, String comment, Status next, LocalDateTime now);

    record Cancellation(Status status, LocalDateTime startsAt) {}

    @Select("""
            SELECT status, starts_at FROM classroom_bookings
            WHERE id=#{id} AND applicant_id=#{actor} FOR UPDATE
            """)
    Cancellation lockOwned(String id, long actor);

    @Update("""
            UPDATE classroom_bookings SET status=#{next}, seat_attempts=0, seat_next_attempt_at=NULL
            WHERE id=#{id} AND applicant_id=#{actor}
            """)
    void cancel(String id, long actor, Status next);

    @Select("""
            SELECT id FROM classroom_bookings
            WHERE status IN ('FIRST_REVIEW','FINAL_REVIEW') AND starts_at <= #{now}
            ORDER BY starts_at, id LIMIT 100 FOR UPDATE
            """)
    List<String> lockExpired(LocalDateTime now);

    @Update("""
            <script>
            UPDATE classroom_bookings SET status='EXPIRED' WHERE id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    void expire(List<String> ids);
}
