package com.oriole.platform.maintenance;

import com.oriole.platform.common.api.R;
import com.oriole.platform.maintenance.domain.MaintenanceRoomBlockOutbox;
import com.oriole.platform.maintenance.repository.MaintenanceRoomBlockOutboxMapper;
import com.oriole.platform.maintenance.service.MaintenanceRoomAvailabilityService;
import com.oriole.platform.seat.api.SeatAvailabilityClient;
import com.oriole.platform.seat.api.SeatAvailabilityModels.RoomAvailabilityBlockRequest;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MaintenanceRoomAvailabilityServiceTest {

    @Mock
    private MaintenanceRoomBlockOutboxMapper outboxMapper;
    @Mock
    private SeatAvailabilityClient seatClient;

    private MaintenanceRoomAvailabilityService roomAvailabilityService;

    @BeforeEach
    void setUp() {
        roomAvailabilityService = new MaintenanceRoomAvailabilityService(outboxMapper, seatClient, "seat-token");
    }

    @Test
    void deliveryIncludesSourceAndMonotonicOutboxVersion() {
        MaintenanceRoomBlockOutbox operation = operation();
        when(outboxMapper.findPending(any(LocalDateTime.class), anyInt())).thenReturn(List.of(operation));
        when(seatClient.setRoomAvailabilityBlock(anyString(), any())).thenReturn(R.ok());
        when(outboxMapper.markDelivered(eq(41L), any(LocalDateTime.class))).thenReturn(1);

        assertThat(roomAvailabilityService.dispatchPending()).isEqualTo(1);

        ArgumentCaptor<RoomAvailabilityBlockRequest> request =
                ArgumentCaptor.forClass(RoomAvailabilityBlockRequest.class);
        verify(seatClient).setRoomAvailabilityBlock(eq("seat-token"), request.capture());
        assertThat(request.getValue().roomId()).isEqualTo(3L);
        assertThat(request.getValue().sourceType()).isEqualTo("M3_MAINTENANCE");
        assertThat(request.getValue().sourceId()).isEqualTo("12");
        assertThat(request.getValue().version()).isEqualTo(41L);
        assertThat(request.getValue().blocked()).isTrue();
        verify(outboxMapper).markDelivered(eq(41L), any(LocalDateTime.class));
    }

    @Test
    void failedDeliveryRemainsPendingWithBackoffForRetry() {
        MaintenanceRoomBlockOutbox operation = operation();
        when(outboxMapper.findPending(any(LocalDateTime.class), anyInt())).thenReturn(List.of(operation));
        when(seatClient.setRoomAvailabilityBlock(anyString(), any()))
                .thenThrow(new IllegalStateException("M1 unavailable"));

        assertThat(roomAvailabilityService.dispatchPending()).isZero();

        ArgumentCaptor<LocalDateTime> retryAt = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(outboxMapper).scheduleRetry(eq(41L), eq(1), retryAt.capture(), eq("IllegalStateException"),
                any(LocalDateTime.class));
        assertThat(retryAt.getValue()).isAfter(LocalDateTime.now());
    }

    private MaintenanceRoomBlockOutbox operation() {
        MaintenanceRoomBlockOutbox operation = new MaintenanceRoomBlockOutbox();
        operation.setId(41L);
        operation.setTicketId(12L);
        operation.setRoomId(3L);
        operation.setBlocked(true);
        operation.setStatus("PENDING");
        operation.setAttemptCount(0);
        operation.setNextAttemptAt(LocalDateTime.now());
        return operation;
    }
}
