package com.oriole.platform.maintenance;

import com.oriole.platform.common.api.R;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.identity.api.IdentityAuthorizationClient;
import com.oriole.platform.identity.api.IdentityModels.PermissionCheckRequest;
import com.oriole.platform.identity.api.IdentityModels.PermissionCheckResponse;
import com.oriole.platform.maintenance.api.MaintenanceModels.AcceptanceRequest;
import com.oriole.platform.maintenance.api.MaintenanceModels.AssignmentRequest;
import com.oriole.platform.maintenance.api.MaintenanceModels.EvaluationRequest;
import com.oriole.platform.maintenance.api.MaintenanceModels.TicketStatus;
import com.oriole.platform.maintenance.api.MaintenanceModels.Urgency;
import com.oriole.platform.maintenance.domain.MaintenanceTicket;
import com.oriole.platform.maintenance.error.MaintenanceError;
import com.oriole.platform.maintenance.repository.MaintenanceTicketEventMapper;
import com.oriole.platform.maintenance.repository.MaintenanceTicketMapper;
import com.oriole.platform.maintenance.service.MaintenanceService;
import com.oriole.platform.maintenance.service.MaintenanceRoomAvailabilityService;
import com.oriole.platform.resource.api.ResourceCatalogClient;
import com.oriole.platform.support.api.SupportClient;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MaintenanceServiceTest {

    @Mock
    private MaintenanceTicketMapper ticketMapper;
    @Mock
    private MaintenanceTicketEventMapper eventMapper;
    @Mock
    private MaintenanceRoomAvailabilityService roomAvailabilityService;
    @Mock
    private ResourceCatalogClient resourceClient;
    @Mock
    private IdentityAuthorizationClient identityClient;
    @Mock
    private SupportClient supportClient;

    private MaintenanceService maintenanceService;

    @BeforeEach
    void setUp() {
        maintenanceService = new MaintenanceService(ticketMapper, eventMapper, roomAvailabilityService,
                resourceClient, identityClient, supportClient,
                "identity-test", "support-test", 24, 4);
    }

    @Test
    void assignedTechnicianCanStartAndEventRecordsTheTransition() {
        MaintenanceTicket ticket = ticket(TicketStatus.ASSIGNED);
        when(ticketMapper.selectForUpdate(12L)).thenReturn(ticket);

        var result = maintenanceService.start(12, 20);

        assertThat(result.status()).isEqualTo(TicketStatus.IN_PROGRESS);
        verify(ticketMapper).updateById(ticket);
        verify(eventMapper).insert(any());
        verify(roomAvailabilityService).enqueue(12, 1, true);
    }

    @Test
    void anotherUserCannotStartTheAssignedTicket() {
        when(ticketMapper.selectForUpdate(12L)).thenReturn(ticket(TicketStatus.ASSIGNED));

        assertThatThrownBy(() -> maintenanceService.start(12, 21))
                .isInstanceOf(ServiceException.class);

        verify(ticketMapper, never()).updateById(any(MaintenanceTicket.class));
        verify(eventMapper, never()).insert(any());
    }

    @Test
    void dispatchRequiresTargetTechnicianPermissionBeforeChangingTicket() {
        MaintenanceTicket ticket = ticket(TicketStatus.REPORTED);
        ticket.setAssignedTechnicianUserId(null);
        when(identityClient.checkPermission("identity-test", new PermissionCheckRequest(20L, "maintenance:operate")))
                .thenReturn(R.ok(new PermissionCheckResponse(true)));
        when(ticketMapper.selectForUpdate(12L)).thenReturn(ticket);

        var result = maintenanceService.assign(12, 30, new AssignmentRequest(20L, null));

        assertThat(result.status()).isEqualTo(TicketStatus.ASSIGNED);
        assertThat(result.assignedTechnicianUserId()).isEqualTo(20L);
        verify(ticketMapper).updateById(ticket);
    }

    @Test
    void staleOrDuplicateDispatchCannotOverwriteTheCurrentTechnician() {
        MaintenanceTicket ticket = ticket(TicketStatus.ASSIGNED);
        when(ticketMapper.selectForUpdate(12L)).thenReturn(ticket);
        when(identityClient.checkPermission(eq("identity-test"), any()))
                .thenReturn(R.ok(new PermissionCheckResponse(true)));

        for (var request : List.of(new AssignmentRequest(21L, null), new AssignmentRequest(21L, 19L),
                new AssignmentRequest(20L, 20L))) {
            assertThatThrownBy(() -> maintenanceService.assign(12, 30, request))
                    .isInstanceOf(ServiceException.class)
                    .hasMessage(MaintenanceError.TICKET_STATE_INVALID.getMsg());
        }

        assertThat(ticket.getAssignedTechnicianUserId()).isEqualTo(20L);
        verify(ticketMapper, never()).updateById(any(MaintenanceTicket.class));
        verifyNoInteractions(eventMapper, supportClient);
    }

    @Test
    void dispatchRechecksPermissionEvenIfTheTechnicianAppearedInTheDirectory() {
        when(identityClient.checkPermission("identity-test", new PermissionCheckRequest(21L, "maintenance:operate")))
                .thenReturn(R.ok(new PermissionCheckResponse(false)));

        assertThatThrownBy(() -> maintenanceService.assign(12, 30, new AssignmentRequest(21L, 20L)))
                .isInstanceOf(ServiceException.class)
                .hasMessage(MaintenanceError.TICKET_TECHNICIAN_PERMISSION_REQUIRED.getMsg());

        verifyNoInteractions(ticketMapper, eventMapper, supportClient);
    }

    @Test
    void unrelatedUsersCannotReadTicketOrEventsAndOnlyTheReporterCanEvaluateOnce() {
        MaintenanceTicket ticket = ticket(TicketStatus.CLOSED);
        when(ticketMapper.selectById(12L)).thenReturn(ticket);
        when(ticketMapper.selectForUpdate(12L)).thenReturn(ticket);
        var evaluation = new EvaluationRequest(4, "已修复");

        assertThatThrownBy(() -> maintenanceService.get(12, 30, false))
                .isInstanceOf(ServiceException.class).hasMessage(MaintenanceError.TICKET_OWNER_REQUIRED.getMsg());
        assertThatThrownBy(() -> maintenanceService.events(12, 30, false))
                .isInstanceOf(ServiceException.class).hasMessage(MaintenanceError.TICKET_OWNER_REQUIRED.getMsg());
        assertThatThrownBy(() -> maintenanceService.evaluate(12, 20, evaluation))
                .isInstanceOf(ServiceException.class).hasMessage(MaintenanceError.TICKET_OWNER_REQUIRED.getMsg());
        verifyNoInteractions(eventMapper, supportClient);

        assertThat(maintenanceService.evaluate(12, 10, evaluation).rating()).isEqualTo(4);
        assertThatThrownBy(() -> maintenanceService.evaluate(12, 10, evaluation))
                .isInstanceOf(ServiceException.class).hasMessage(MaintenanceError.TICKET_ALREADY_EVALUATED.getMsg());
        verify(ticketMapper).updateById(ticket);
        verify(eventMapper).insert(any());
    }

    @Test
    void acceptanceRejectionReopensWorkAndResetsItsSla() {
        MaintenanceTicket ticket = ticket(TicketStatus.WAITING_ACCEPTANCE);
        ticket.setEscalatedAt(LocalDateTime.now().minusHours(1));
        ticket.setDeadlineAt(LocalDateTime.now().minusHours(1));
        when(ticketMapper.selectForUpdate(12L)).thenReturn(ticket);

        var result = maintenanceService.accept(12, 10, new AcceptanceRequest(false, "仍有漏水"));

        assertThat(result.status()).isEqualTo(TicketStatus.IN_PROGRESS);
        assertThat(result.escalated()).isFalse();
        assertThat(result.deadlineAt()).isAfter(LocalDateTime.now());
        verify(eventMapper).insert(any());
        verify(roomAvailabilityService).enqueue(12, 1, true);
    }

    @Test
    void acceptanceClosesTicketAndQueuesRoomRecovery() {
        when(ticketMapper.selectForUpdate(12L)).thenReturn(ticket(TicketStatus.WAITING_ACCEPTANCE));

        var result = maintenanceService.accept(12, 10, new AcceptanceRequest(true, "维修完成"));

        assertThat(result.status()).isEqualTo(TicketStatus.CLOSED);
        assertThat(result.closedAt()).isNotNull();
        verify(roomAvailabilityService).enqueue(12, 1, false);
    }

    @Test
    void oversizedPageOffsetIsRejectedBeforeQuery() {
        assertThatThrownBy(() -> maintenanceService.listReported(10, Long.MAX_VALUE, 100))
                .isInstanceOf(ServiceException.class);

        verify(ticketMapper, never()).listByReporter(anyLong(), anyLong(), anyLong());
        assertThatThrownBy(() -> maintenanceService.listForDispatch(true, Long.MAX_VALUE, 100))
                .isInstanceOf(ServiceException.class).hasMessage(MaintenanceError.TICKET_INVALID_PAGE.getMsg());
        verify(ticketMapper, never()).listForDispatch(any(), anyLong(), anyLong());
    }

    @Test
    void expiredTicketIsEscalatedOnceAndRecordsOneEvent() {
        MaintenanceTicket ticket = ticket(TicketStatus.IN_PROGRESS);
        ticket.setDeadlineAt(LocalDateTime.now().minusMinutes(1));
        when(ticketMapper.findExpired(any(LocalDateTime.class), anyInt())).thenReturn(List.of(ticket));
        when(ticketMapper.markEscalated(anyLong(), any(LocalDateTime.class))).thenReturn(1);
        when(ticketMapper.selectById(ticket.getId())).thenAnswer(invocation -> {
            ticket.setEscalatedAt(LocalDateTime.now());
            ticket.setEscalationLevel(1);
            return ticket;
        });

        assertThat(maintenanceService.escalateExpired()).isEqualTo(1);

        verify(ticketMapper).markEscalated(eq(ticket.getId()), any(LocalDateTime.class));
        verify(eventMapper).insert(any());
    }

    @Test
    void concurrentEscalationWinnerIsRequiredBeforeRecordingSideEffects() {
        MaintenanceTicket ticket = ticket(TicketStatus.IN_PROGRESS);
        when(ticketMapper.findExpired(any(LocalDateTime.class), anyInt())).thenReturn(List.of(ticket));
        when(ticketMapper.markEscalated(anyLong(), any(LocalDateTime.class))).thenReturn(0);

        assertThat(maintenanceService.escalateExpired()).isZero();

        verify(ticketMapper, never()).selectById(anyLong());
        verify(eventMapper, never()).insert(any());
        verify(supportClient, never()).sendNotification(anyString(), any());
    }

    private MaintenanceTicket ticket(TicketStatus status) {
        MaintenanceTicket ticket = new MaintenanceTicket();
        ticket.setId(12L);
        ticket.setReporterUserId(10L);
        ticket.setAssignedTechnicianUserId(20L);
        ticket.setRoomId(1L);
        ticket.setTitle("测试工单");
        ticket.setDescription("测试故障");
        ticket.setUrgency(Urgency.NORMAL);
        ticket.setStatus(status);
        ticket.setDeadlineAt(LocalDateTime.now().plusHours(24));
        ticket.setEscalationLevel(0);
        return ticket;
    }
}
