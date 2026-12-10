package com.oriole.platform.seat;

import com.fasterxml.jackson.databind.JsonNode;
import com.oriole.platform.common.api.R;
import com.oriole.platform.identity.api.IdentityAuthorizationClient;
import com.oriole.platform.identity.api.IdentityModels.UserView;
import com.oriole.platform.resource.api.ResourceCatalogClient;
import com.oriole.platform.resource.api.ResourceModels.SeatView;
import com.oriole.platform.seat.api.ReservationModels.ReserveSeat;
import com.oriole.platform.seat.error.SeatError;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReservationTest {
    @Autowired TestRestTemplate http;
    @MockBean IdentityAuthorizationClient identity;
    @MockBean ResourceCatalogClient catalog;

    private final LocalDateTime start = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusDays(1).withNano(0);
    private final LocalDateTime end = start.plusHours(1);

    @BeforeEach
    void configureClient() {
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
    }

    @Test
    void concurrentFirstBookingsCannotOverlapAndOwnerCanRetry() throws Exception {
        var seat = new SeatView(1L, 2L, "A1", "A1", "STANDARD", List.of(), "ACTIVE");
        when(catalog.activeSeats(1, null, null, null, null, 1L, 0, 1)).thenReturn(R.ok(List.of(seat)));
        when(catalog.activeSeats(1, null, null, null, null, null, 0, 51)).thenReturn(R.ok(List.of(seat)));
        for (long id : List.of(1L, 2L)) {
            when(identity.currentUser("Bearer student" + id))
                    .thenReturn(R.ok(new UserView(id, "student" + id, "", "", "ACTIVE", Set.of(), null)));
        }

        String search = "/api/seat/search?campusId=1&startsAt=" + start + "&endsAt=" + end;
        assertThat(http.getForObject(search, JsonNode.class).at("/data/seats/0/id").asLong()).isEqualTo(1);
        var ready = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(competingRequest(1, ready, release, start, end));
            var second = pool.submit(competingRequest(2, ready, release, start.plusMinutes(10), end.plusMinutes(10)));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            release.countDown();
            var responses = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
            assertThat(responses.stream().map(r -> r.path("code").asInt()).toList())
                    .containsExactlyInAnyOrder(200, SeatError.OVERLAP.getCode());
            JsonNode winner = responses.stream().filter(r -> r.path("code").asInt() == 200).findFirst().orElseThrow().get("data");
            long owner = winner.path("userId").asLong();
            LocalDateTime winningStart = LocalDateTime.parse(winner.path("startsAt").asText());
            LocalDateTime winningEnd = LocalDateTime.parse(winner.path("endsAt").asText());
            assertThat(book(owner, 1, winningStart, winningEnd).at("/data/id")).isEqualTo(winner.get("id"));
            assertThat(mine(owner).path("data").size()).isEqualTo(1);
            assertThat(mine(3 - owner).path("data").size()).isZero();
            assertThat(http.getForObject(search, JsonNode.class).at("/data/seats").size()).isZero();
            assertThat(book(owner, 1, winningEnd, winningEnd.plusHours(1)).path("code").asInt()).isEqualTo(200);
        }
    }

    @Test
    void rejectsMissingIdentityInvalidIntervalsAndInactiveSeats() {
        var request = new ReserveSeat(1, 8, start, end);
        assertThat(http.postForEntity("/api/seat/reservations", request, JsonNode.class).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        when(identity.currentUser("Bearer student3")).thenReturn(
                R.ok(new UserView(3L, "student3", "", "", "ACTIVE", Set.of(), null)));
        assertThat(book(3, 8, start, start).path("code").asInt()).isEqualTo(SeatError.INVALID_INTERVAL.getCode());
        assertThat(book(3, 8, start.minusDays(2), end).path("code").asInt()).isEqualTo(SeatError.INVALID_INTERVAL.getCode());
        when(catalog.activeSeats(1, null, null, null, null, 8L, 0, 1)).thenReturn(R.ok(List.of()));
        assertThat(book(3, 8, start, end).path("code").asInt()).isEqualTo(SeatError.UNAVAILABLE.getCode());
        assertThat(mine(3).path("data").size()).isZero();
    }

    private Callable<JsonNode> competingRequest(long id, CountDownLatch ready, CountDownLatch release,
            LocalDateTime from, LocalDateTime to) {
        return () -> {
            ready.countDown();
            release.await(5, TimeUnit.SECONDS);
            return book(id, 1, from, to);
        };
    }

    private JsonNode book(long id, long seatId, LocalDateTime from, LocalDateTime to) {
        var headers = new HttpHeaders();
        headers.setBearerAuth("student" + id);
        return http.postForObject("/api/seat/reservations",
                new HttpEntity<>(new ReserveSeat(1, seatId, from, to), headers), JsonNode.class);
    }

    private JsonNode mine(long id) {
        var headers = new HttpHeaders();
        headers.setBearerAuth("student" + id);
        return http.exchange("/api/seat/reservations/mine", HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class).getBody();
    }
}
