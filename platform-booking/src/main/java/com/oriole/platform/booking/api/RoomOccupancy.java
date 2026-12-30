package com.oriole.platform.booking.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.time.LocalDateTime;

/** M2 每份终审通过的申请只产生一个不可变请求。按上海时间比较 [startsAt, endsAt)。 */
public interface RoomOccupancy {
    String PATH = "/api/seat/internal/room-occupancies";
    String TOKEN_HEADER = "X-Platform-Internal-Token";

    record Request(@NotNull @Pattern(regexp = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
            String applicationId, @Positive long roomId, @NotNull LocalDateTime startsAt, @NotNull LocalDateTime endsAt) {}

    enum Outcome { CONFIRMED, CONFLICT, EXPIRED, RELEASED }

    /** 重放返回当前回执。释放后即使旧占用请求再次到达，也只会返回 RELEASED。 */
    record Receipt(String applicationId, long roomId, LocalDateTime startsAt, LocalDateTime endsAt, Outcome outcome) {
        public boolean matches(Request request) {
            return request.applicationId().equals(applicationId) && roomId == request.roomId()
                    && request.startsAt().equals(startsAt) && request.endsAt().equals(endsAt);
        }
    }

    /** 兼容无申请人身份的旧入口，只允许新占用全校开放的教室。 */
    Receipt occupy(Request request);

    /** 仅由进程内调用方传入原申请人的可信 ID，不接收 HTTP 请求中自报的申请人。 */
    Receipt occupy(Request request, Long applicantId);

    Receipt release(Request request);
}
