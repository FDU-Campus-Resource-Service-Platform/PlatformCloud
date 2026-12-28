package com.oriole.platform.maintenance;

import com.fasterxml.jackson.databind.JsonNode;
import com.oriole.platform.common.api.R;
import com.oriole.platform.identity.api.IdentityAuthorizationClient;
import com.oriole.platform.identity.api.IdentityModels.InternalAuthorizationResponse;
import com.oriole.platform.identity.api.IdentityModels.PermissionCheckRequest;
import com.oriole.platform.identity.api.IdentityModels.PermissionCheckResponse;
import com.oriole.platform.maintenance.api.MaintenanceModels.AcceptanceRequest;
import com.oriole.platform.maintenance.api.MaintenanceModels.AssignmentRequest;
import com.oriole.platform.maintenance.api.MaintenanceModels.CompletionRequest;
import com.oriole.platform.maintenance.api.MaintenanceModels.DispatchTicket;
import com.oriole.platform.maintenance.api.MaintenanceModels.TicketEventView;
import com.oriole.platform.maintenance.api.MaintenanceModels.TicketStatus;
import com.oriole.platform.maintenance.service.MaintenanceService;
import com.oriole.platform.maintenance.web.MaintenanceController;
import com.oriole.platform.seat.api.SeatAvailabilityClient;
import com.oriole.platform.seat.api.SeatAvailabilityModels.RoomAvailabilityBlockRequest;
import com.oriole.platform.support.api.SupportClient;
import java.time.LocalDateTime;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class MaintenanceApplicationTest {

    @Autowired
    private TestRestTemplate restTemplate;
    @Autowired
    private MaintenanceController controller;
    @Autowired
    private MaintenanceService service;
    @Autowired
    private JdbcTemplate jdbc;
    @MockBean
    private IdentityAuthorizationClient identity;
    @MockBean
    private SupportClient support;
    @MockBean
    private SeatAvailabilityClient seat;

    @Test
    void healthEndpointIsAvailableAfterApplicationStarts() {
        ResponseEntity<JsonNode> response =
                restTemplate.getForEntity("/actuator/health", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().path("status").asText()).isEqualTo("UP");
    }

    @Test
    void technicianCanSeeTheirOwnCapabilitiesButCannotDispatch() {
        var technician = new InternalAuthorizationResponse(20, "worker", Set.of(), Set.of("maintenance:operate"), false);
        when(identity.authorize("Bearer worker", "maintenance:report")).thenReturn(technician);
        when(identity.authorize("Bearer worker", "maintenance:dispatch")).thenReturn(technician);
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth("worker");
        HttpEntity<Void> request = new HttpEntity<>(headers);

        var access = restTemplate.exchange("/api/maintenance/tickets/access", HttpMethod.GET, request, JsonNode.class);
        assertThat(access.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode data = access.getBody().path("data");
        assertThat(data.path("operate").asBoolean()).isTrue();
        assertThat(data.path("dispatch").asBoolean(true)).isFalse();
        assertThat(data.path("report").asBoolean(true)).isFalse();
        assertThat(data.path("accept").asBoolean(true)).isFalse();
        var denied = restTemplate.exchange("/api/maintenance/tickets/dispatch", HttpMethod.GET, request, JsonNode.class);
        assertThat(denied.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @Transactional
    void dispatchIsOrderedByDeadlineAndIdAndOnlyShowsActionableTickets() {
        LocalDateTime deadline = LocalDateTime.now().plusHours(2);
        insertTicket(11, "REPORTED", null, deadline.plusHours(1));
        insertTicket(12, "REPORTED", null, deadline);
        insertTicket(13, "REPORTED", null, deadline);
        insertTicket(14, "ASSIGNED", 20L, deadline);
        insertTicket(15, "IN_PROGRESS", 20L, deadline);
        insertTicket(16, "WAITING_ACCEPTANCE", 20L, deadline);
        insertTicket(17, "CLOSED", 20L, deadline);

        assertThat(service.listForDispatch(false, 1, 2)).extracting(DispatchTicket::id).containsExactly(12L, 13L);
        assertThat(service.listForDispatch(false, 2, 2)).extracting(DispatchTicket::id).containsExactly(11L);
        assertThat(service.listForDispatch(true, 1, 10)).extracting(DispatchTicket::id).containsExactly(14L);
    }

    @Test
    @Transactional
    void reworkClearsThePersistedEscalationAndOnlyAcceptanceReleasesTheRoom() {
        when(support.recordAuditEvent(anyString(), any())).thenReturn(R.ok());
        when(support.sendNotification(anyString(), any())).thenReturn(R.ok());
        when(identity.checkPermission("test-identity-token", new PermissionCheckRequest(21, "maintenance:operate")))
                .thenReturn(R.ok(new PermissionCheckResponse(true)));
        when(identity.authorize("Bearer admin", "maintenance:report")).thenReturn(
                new InternalAuthorizationResponse(99, "admin", Set.of("SYSTEM_ADMIN"), Set.of(), true));
        when(seat.setRoomAvailabilityBlock(eq("test-seat-token"), any())).thenReturn(R.ok());
        insertTicket(18, "ASSIGNED", 20L, LocalDateTime.now().minusHours(1));

        service.assign(18, 30, new AssignmentRequest(21L, 20L));
        assertThat(service.listAssigned(20, 1, 10)).isEmpty();
        service.start(18, 21);
        assertThat(service.escalateExpired()).isEqualTo(1);
        service.complete(18, 21, new CompletionRequest("已密封"));
        assertThat(controller.get("Bearer admin", 18).data().escalated()).isTrue();

        LocalDateTime before = LocalDateTime.now();
        service.accept(18, 10, new AcceptanceRequest(false, "仍在漏水"));
        var reopened = service.get(18, 10, false);
        assertThat(reopened.status()).isEqualTo(TicketStatus.IN_PROGRESS);
        assertThat(reopened.escalationLevel()).isEqualTo(1);
        assertThat(reopened.escalated()).isFalse();
        assertThat(reopened.deadlineAt()).isBetween(before.plusHours(4).minusSeconds(1),
                LocalDateTime.now().plusHours(4).plusSeconds(1));
        assertThat(service.escalateExpired()).isZero();
        jdbc.update("UPDATE maintenance_tickets SET deadline_at = ? WHERE id = 18", before.minusMinutes(1));
        assertThat(service.escalateExpired()).isEqualTo(1);
        assertThat(service.escalateExpired()).isZero();
        assertThat(service.get(18, 21, false).escalationLevel()).isEqualTo(2);
        service.complete(18, 21, new CompletionRequest(null));
        assertThat(jdbc.queryForList("SELECT blocked FROM maintenance_room_block_outbox ORDER BY id", Boolean.class))
                .containsExactly(true, true);
        service.accept(18, 10, new AcceptanceRequest(true, null));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM maintenance_tickets
                WHERE id = 18 AND status = 'CLOSED' AND repair_note IS NULL AND acceptance_comment IS NULL
                """, Integer.class)).isEqualTo(1);
        assertThat(controller.events("Bearer admin", 18).data()).extracting(TicketEventView::action)
                .containsExactly("ASSIGNED", "STARTED", "ESCALATED", "COMPLETED", "REJECTED", "ESCALATED",
                        "COMPLETED", "ACCEPTED");

        assertThat(service.dispatchRoomAvailabilityUpdates()).isEqualTo(3);
        assertThat(service.dispatchRoomAvailabilityUpdates()).isZero();
        var deliveries = ArgumentCaptor.forClass(RoomAvailabilityBlockRequest.class);
        verify(seat, times(3)).setRoomAvailabilityBlock(eq("test-seat-token"), deliveries.capture());
        assertThat(deliveries.getAllValues()).extracting(RoomAvailabilityBlockRequest::blocked)
                .containsExactly(true, true, false);
        assertThat(deliveries.getAllValues()).extracting(RoomAvailabilityBlockRequest::version)
                .containsExactlyElementsOf(jdbc.queryForList(
                        "SELECT id FROM maintenance_room_block_outbox WHERE status = 'DELIVERED' ORDER BY id", Long.class));
    }

    private void insertTicket(long id, String status, Long technician, LocalDateTime deadline) {
        jdbc.update("""
                INSERT INTO maintenance_tickets (id, reporter_user_id, assigned_technician_user_id, room_id,
                    title, description, urgency, status, deadline_at)
                VALUES (?, 10, ?, 3, '教室漏水', '窗边漏水', 'URGENT', ?, ?)
                """, id, technician, status, deadline);
    }
}
