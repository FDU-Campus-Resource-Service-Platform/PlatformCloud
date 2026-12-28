package com.oriole.platform.seat;

import com.fasterxml.jackson.databind.JsonNode;
import com.oriole.platform.common.api.R;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.resource.api.ResourceCatalogClient;
import com.oriole.platform.resource.api.ResourceModels.RoomView;
import com.oriole.platform.resource.api.ResourceModels.SeatView;
import com.oriole.platform.seat.api.ReservationModels.ReserveSeat;
import com.oriole.platform.seat.api.SeatAvailabilityModels.RoomAvailabilityBlockRequest;
import com.oriole.platform.seat.error.SeatError;
import com.oriole.platform.seat.service.ReservationService;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@org.springframework.test.context.ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "seat.integration-token=test-only")
class SeatApplicationTest {

    @Autowired
    private TestRestTemplate restTemplate;
    @Autowired
    private ReservationService reservations;
    @MockBean
    private ResourceCatalogClient catalog;

    @Test
    void healthEndpointIsAvailableAfterApplicationStarts() {
        ResponseEntity<JsonNode> response =
                restTemplate.getForEntity("/actuator/health", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().path("status").asText()).isEqualTo("UP");
    }

    @Test
    void maintenanceRedeliveryCannotReopenOrReleaseAnotherTicketsBlock() {
        var room = new RoomView(930L, 2L, "930", "自习室", "STUDY", "ACTIVE");
        var first = new SeatView(9301L, 930L, "A1", "A1", "STANDARD", List.of(), "ACTIVE");
        var second = new SeatView(9302L, 930L, "A2", "A2", "STANDARD", List.of(), "ACTIVE");
        when(catalog.getRoom(930L)).thenReturn(R.ok(room));
        when(catalog.activeSeats(1, null, null, null, null, null, 0, 51)).thenReturn(R.ok(List.of(first, second)));
        when(catalog.activeSeats(1, null, null, null, null, 9301L, 0, 1)).thenReturn(R.ok(List.of(first)));
        var start = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusDays(1).withHour(10).withMinute(0)
                .withSecond(0).withNano(0);
        var end = start.plusHours(1);
        var search = "/api/seat/search?campusId=1&startsAt=" + start + "&endsAt=" + end;
        assertThat(restTemplate.getForObject(search, JsonNode.class).at("/data/seats").size()).isEqualTo(2);

        assertThat(deliver("93001", 41, true)).isEqualTo(200);
        assertThat(deliver("93001", 41, true)).isEqualTo(200);
        assertThat(deliver("93001", 41, false)).isEqualTo(SeatError.BLOCK_VERSION_CONFLICT.getCode());
        assertThat(deliver("93002", 42, true)).isEqualTo(200);
        assertThat(deliver("93001", 43, false)).isEqualTo(200);
        JsonNode hidden = restTemplate.getForObject(search, JsonNode.class).at("/data/seats");
        assertThat(hidden.isArray() && hidden.isEmpty()).isTrue();
        assertThatThrownBy(() -> reservations.reserve(930, new ReserveSeat(1, 9301, start, end)))
                .isInstanceOfSatisfying(ServiceException.class, error ->
                        assertThat(error.getErrorResult()).isIn(SeatError.ROOM_BLOCKED, SeatError.OVERLAP));

        assertThat(deliver("93002", 44, false)).isEqualTo(200);
        assertThat(deliver("93001", 41, true)).isEqualTo(200);
        assertThat(restTemplate.getForObject(search, JsonNode.class).at("/data/seats").size()).isEqualTo(2);
    }

    private int deliver(String ticketId, long version, boolean blocked) {
        var headers = new HttpHeaders();
        headers.set("X-Platform-Internal-Token", "test-only");
        var request = new RoomAvailabilityBlockRequest(930L, "M3_MAINTENANCE", ticketId, version, blocked);
        return restTemplate.postForObject("/api/seat/internal/room-availability-blocks",
                new HttpEntity<>(request, headers), JsonNode.class).path("code").asInt();
    }
}
