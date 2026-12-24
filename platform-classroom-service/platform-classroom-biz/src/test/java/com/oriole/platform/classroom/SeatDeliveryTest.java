package com.oriole.platform.classroom;

import com.oriole.platform.classroom.api.ClassroomModels.Decision;
import com.oriole.platform.classroom.api.ClassroomModels.Review;
import com.oriole.platform.classroom.api.ClassroomModels.Status;
import com.oriole.platform.classroom.repository.SeatDeliveryMapper;
import com.oriole.platform.classroom.service.ClassroomBookingService;
import com.oriole.platform.classroom.service.SeatDeliveryService;
import com.oriole.platform.common.api.R;
import com.oriole.platform.seat.api.RoomOccupancyClient;
import com.oriole.platform.seat.api.RoomOccupancyClient.Outcome;
import com.oriole.platform.seat.api.RoomOccupancyClient.Receipt;
import com.oriole.platform.seat.api.RoomOccupancyClient.Request;
import feign.FeignException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:delivery;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
        "seat.classroom-token=test-only", "classroom.seat-scan-ms=3600000"
})
class SeatDeliveryTest {
    @Autowired JdbcTemplate db;
    @Autowired ClassroomBookingService bookings;
    @Autowired SeatDeliveryService delivery;
    @Autowired SeatDeliveryMapper mapper;
    @MockBean RoomOccupancyClient seats;
    private final LocalDateTime start = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusDays(1).withNano(0);

    @BeforeEach
    void clearBookings() {
        db.update("DELETE FROM classroom_bookings");
    }

    @Test
    void lostReceiptRetriesAfterRestartAndOnlyMatchingReceiptConfirms() {
        Request request = insert("FINAL_REVIEW", start);
        assertThat(bookings.review(request.applicationId(), 3, new Review(Decision.APPROVE, "同意"), true))
                .isEqualTo(Status.AWAITING_SEAT_CONFIRMATION);
        var wrongRoom = new Receipt(request.applicationId(), 99, start, start.plusHours(1), Outcome.CONFIRMED);
        when(seats.occupy("test-only", request)).thenThrow(mock(FeignException.class))
                .thenReturn(R.ok(wrongRoom)).thenReturn(R.ok(receipt(request, Outcome.CONFIRMED)));
        delivery.dispatch();
        delivery.dispatch();
        verify(seats, times(1)).occupy("test-only", request);
        assertThat(status(request)).isEqualTo("AWAITING_SEAT_CONFIRMATION");
        var restarted = new SeatDeliveryService(mapper, seats, "test-only");
        retryNow(request);
        restarted.dispatch();
        assertThat(status(request)).isEqualTo("AWAITING_SEAT_CONFIRMATION");
        retryNow(request);
        restarted.dispatch();
        restarted.dispatch();
        verify(seats, times(3)).occupy("test-only", request);
        assertThat(bookings.mine(1, 1, 10).getFirst().status()).isEqualTo(Status.CONFIRMED);
    }

    @Test
    void reconcilesOldPendingApplicationsAndStopsOnDefinitiveReceipts() {
        Request conflict = insert("AWAITING_SEAT_CONFIRMATION", start);
        Request late = insert("AWAITING_SEAT_CONFIRMATION", start.minusDays(2));
        Request lost = insert("AWAITING_SEAT_CONFIRMATION", start.minusDays(3));
        insert("REJECTED", start);
        insert("EXPIRED", start);
        insert("FINAL_REVIEW", start);
        when(seats.occupy("test-only", conflict)).thenReturn(R.ok(receipt(conflict, Outcome.CONFLICT)));
        when(seats.occupy("test-only", late)).thenReturn(R.ok(receipt(late, Outcome.EXPIRED)));
        when(seats.occupy("test-only", lost)).thenReturn(R.ok(receipt(lost, Outcome.CONFIRMED)));
        delivery.dispatch();
        delivery.dispatch();
        assertThat(status(conflict)).isEqualTo("SEAT_CONFLICT");
        assertThat(status(late)).isEqualTo("EXPIRED");
        assertThat(status(lost)).isEqualTo("CONFIRMED");
        verify(seats, times(3)).occupy(anyString(), any());
    }

    @Test
    void onlyCurrentAttemptCanWriteBackAfterLeaseExpires() {
        Request request = insert("AWAITING_SEAT_CONFIRMATION", start);
        var now = start.minusHours(12);
        String id = request.applicationId();
        assertThat(mapper.claim(id, 0, now, now.plusSeconds(10))).isOne();
        assertThat(mapper.claim(id, 0, now, now.plusSeconds(10))).isZero();
        assertThat(mapper.claim(id, 1, now, now.plusSeconds(10))).isZero();
        assertThat(mapper.claim(id, 1, now.plusSeconds(11), now.plusSeconds(31))).isOne();
        assertThat(mapper.complete(id, 1, Status.EXPIRED)).isZero();
        assertThat(mapper.complete(id, 2, Status.CONFIRMED)).isOne();
        assertThat(mapper.complete(id, 2, Status.SEAT_CONFLICT)).isZero();
        assertThat(status(request)).isEqualTo("CONFIRMED");
    }

    private Request insert(String status, LocalDateTime from) {
        var request = new Request(UUID.randomUUID().toString(), 4, from, from.plusHours(1));
        db.update("""
                INSERT INTO classroom_bookings(id, applicant_id, room_id, purpose, starts_at, ends_at, status, first_reviewer)
                VALUES (?, 1, 4, '小组讨论', ?, ?, ?, 2)
                """, request.applicationId(), from, request.endsAt(), status);
        return request;
    }

    private Receipt receipt(Request request, Outcome outcome) {
        return new Receipt(request.applicationId(), request.roomId(), request.startsAt(), request.endsAt(), outcome);
    }

    private String status(Request request) {
        return db.queryForObject("SELECT status FROM classroom_bookings WHERE id=?", String.class, request.applicationId());
    }

    private void retryNow(Request request) {
        db.update("UPDATE classroom_bookings SET seat_next_attempt_at=NULL WHERE id=?", request.applicationId());
    }
}
