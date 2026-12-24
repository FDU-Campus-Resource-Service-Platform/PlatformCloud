package com.oriole.platform.seat.api;

import com.oriole.platform.common.api.R;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.time.LocalDateTime;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

/** M2 每份终审通过的申请只产生一个不可变请求。按上海时间比较 [startsAt, endsAt)。 */
@FeignClient(name = "platform-seat-service", contextId = "roomOccupancy")
public interface RoomOccupancyClient {
    String PATH = "/api/seat/internal/room-occupancies";
    String TOKEN_HEADER = "X-Platform-Internal-Token";

    record Request(@NotNull @Pattern(regexp = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
            String applicationId, @Positive long roomId, @NotNull LocalDateTime startsAt, @NotNull LocalDateTime endsAt) {}

    enum Outcome { CONFIRMED, CONFLICT, EXPIRED }

    /** 相同请求重放原回执，即使首次响应丢失、重试时已经过了开场时间。 */
    record Receipt(String applicationId, long roomId, LocalDateTime startsAt, LocalDateTime endsAt, Outcome outcome) {
        public boolean matches(Request request) {
            return request.applicationId().equals(applicationId) && roomId == request.roomId()
                    && request.startsAt().equals(startsAt) && request.endsAt().equals(endsAt);
        }
    }

    @PostMapping(PATH)
    R<Receipt> occupy(@RequestHeader(TOKEN_HEADER) String token, @RequestBody Request request);
}
