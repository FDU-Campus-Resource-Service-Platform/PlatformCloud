package com.oriole.platform.maintenance.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.oriole.platform.common.api.R;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.identity.api.IdentityAuthorizationClient;
import com.oriole.platform.identity.api.IdentityModels.PermissionCheckRequest;
import com.oriole.platform.identity.api.IdentityModels.PermissionCheckResponse;
import com.oriole.platform.maintenance.api.MaintenanceModels.AcceptanceRequest;
import com.oriole.platform.maintenance.api.MaintenanceModels.AssignmentRequest;
import com.oriole.platform.maintenance.api.MaintenanceModels.CompletionRequest;
import com.oriole.platform.maintenance.api.MaintenanceModels.DispatchTicket;
import com.oriole.platform.maintenance.api.MaintenanceModels.EvaluationRequest;
import com.oriole.platform.maintenance.api.MaintenanceModels.ReportRequest;
import com.oriole.platform.maintenance.api.MaintenanceModels.TicketEventView;
import com.oriole.platform.maintenance.api.MaintenanceModels.TicketStatus;
import com.oriole.platform.maintenance.api.MaintenanceModels.TicketView;
import com.oriole.platform.maintenance.api.MaintenanceModels.Urgency;
import com.oriole.platform.maintenance.domain.MaintenanceTicket;
import com.oriole.platform.maintenance.domain.MaintenanceTicketEvent;
import com.oriole.platform.maintenance.error.MaintenanceError;
import com.oriole.platform.maintenance.repository.MaintenanceTicketEventMapper;
import com.oriole.platform.maintenance.repository.MaintenanceTicketMapper;
import com.oriole.platform.resource.api.ResourceCatalogClient;
import com.oriole.platform.resource.api.ResourceModels.RoomView;
import com.oriole.platform.resource.api.ResourceModels.SeatView;
import com.oriole.platform.support.api.SupportClient;
import com.oriole.platform.support.api.SupportModels.AuditEventRequest;
import com.oriole.platform.support.api.SupportModels.NotificationRequest;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
public class MaintenanceService {

    private static final int ESCALATION_BATCH_SIZE = 100;
    private static final int MAX_PAGE_SIZE = 100;

    private final MaintenanceTicketMapper ticketMapper;
    private final MaintenanceTicketEventMapper eventMapper;
    private final MaintenanceRoomAvailabilityService roomAvailabilityService;
    private final ResourceCatalogClient resourceClient;
    private final IdentityAuthorizationClient identityClient;
    private final SupportClient supportClient;
    private final String identityInternalToken;
    private final String supportInternalToken;
    private final int normalSlaHours;
    private final int urgentSlaHours;

    public MaintenanceService(MaintenanceTicketMapper ticketMapper,
            MaintenanceTicketEventMapper eventMapper,
            MaintenanceRoomAvailabilityService roomAvailabilityService,
            ResourceCatalogClient resourceClient,
            IdentityAuthorizationClient identityClient,
            SupportClient supportClient,
            @Value("${identity.internal-token:}") String identityInternalToken,
            @Value("${support.internal-token:}") String supportInternalToken,
            @Value("${maintenance.escalation.normal-sla-hours:24}") int normalSlaHours,
            @Value("${maintenance.escalation.urgent-sla-hours:4}") int urgentSlaHours) {
        this.ticketMapper = ticketMapper;
        this.eventMapper = eventMapper;
        this.roomAvailabilityService = roomAvailabilityService;
        this.resourceClient = resourceClient;
        this.identityClient = identityClient;
        this.supportClient = supportClient;
        this.identityInternalToken = identityInternalToken;
        this.supportInternalToken = supportInternalToken;
        this.normalSlaHours = normalSlaHours;
        this.urgentSlaHours = urgentSlaHours;
    }

    @Transactional
    public TicketView report(long reporterUserId, ReportRequest request) {
        R<RoomView> roomResponse = resourceClient.getRoom(request.roomId());
        if (roomResponse.data() == null || roomResponse.data().id() == null
                || !roomResponse.data().id().equals(request.roomId())) {
            throw new ServiceException(MaintenanceError.TICKET_ROOM_NOT_FOUND);
        }
        if (request.seatId() != null) {
            List<SeatView> seats = resourceClient.listSeats(request.roomId()).data();
            if (seats == null || seats.stream().noneMatch(seat -> seat.id() != null
                    && seat.id().equals(request.seatId()))) {
                throw new ServiceException(MaintenanceError.TICKET_ROOM_NOT_FOUND);
            }
        }

        LocalDateTime now = LocalDateTime.now();
        MaintenanceTicket ticket = new MaintenanceTicket();
        ticket.setReporterUserId(reporterUserId);
        ticket.setRoomId(request.roomId());
        ticket.setSeatId(request.seatId());
        ticket.setTitle(request.title());
        ticket.setDescription(request.description());
        ticket.setUrgency(request.urgency());
        ticket.setStatus(TicketStatus.REPORTED);
        ticket.setDeadlineAt(now.plusHours(request.urgency() == Urgency.URGENT
                ? urgentSlaHours : normalSlaHours));
        ticket.setEscalationLevel(0);
        ticketMapper.insert(ticket);
        recordEvent(ticket.getId(), reporterUserId, "REPORTED", null,
                TicketStatus.REPORTED, null, now);
        recordAudit(ticket, reporterUserId, "REPORT", now);
        log.info("maintenance ticket created. ticketId={} reporterUserId={} roomId={}",
                ticket.getId(), reporterUserId, ticket.getRoomId());
        return toView(ticket);
    }

    public List<TicketView> listReported(long reporterUserId, long page, long size) {
        validatePage(page, size);
        long offset = (page - 1) * size;
        return ticketMapper.listByReporter(reporterUserId, size, offset)
                .stream().map(this::toView).toList();
    }

    public List<TicketView> listAssigned(long technicianUserId, long page, long size) {
        validatePage(page, size);
        long offset = (page - 1) * size;
        return ticketMapper.selectList(new QueryWrapper<MaintenanceTicket>()
                .eq("assigned_technician_user_id", technicianUserId)
                .ne("status", TicketStatus.CLOSED)
                .orderByDesc("id").last("LIMIT " + size + " OFFSET " + offset))
                .stream().map(this::toView).toList();
    }

    public List<DispatchTicket> listForDispatch(boolean assigned, long page, long size) {
        validatePage(page, size);
        TicketStatus status = assigned ? TicketStatus.ASSIGNED : TicketStatus.REPORTED;
        return ticketMapper.listForDispatch(status, size, (page - 1) * size).stream()
                .map(this::toDispatchTicket).toList();
    }

    public TicketView get(long ticketId, long viewerUserId, boolean administrator) {
        MaintenanceTicket ticket = requireTicket(ticketId);
        requireViewer(ticket, viewerUserId, administrator);
        return toView(ticket);
    }

    public List<TicketEventView> events(long ticketId, long viewerUserId, boolean administrator) {
        MaintenanceTicket ticket = requireTicket(ticketId);
        requireViewer(ticket, viewerUserId, administrator);
        return eventMapper.selectList(new QueryWrapper<MaintenanceTicketEvent>()
                .eq("ticket_id", ticketId).orderByAsc("id")).stream()
                .map(event -> new TicketEventView(event.getId(), event.getTicketId(), event.getActorUserId(),
                        event.getAction(), event.getFromStatus() == null ? null
                                : TicketStatus.valueOf(event.getFromStatus()),
                        event.getToStatus() == null ? null : TicketStatus.valueOf(event.getToStatus()),
                        event.getComment(), event.getOccurredAt()))
                .toList();
    }

    @Transactional
    public DispatchTicket assign(long ticketId, long dispatcherUserId, AssignmentRequest request) {
        R<PermissionCheckResponse> permission = identityClient.checkPermission(identityInternalToken,
                new PermissionCheckRequest(request.technicianUserId(), "maintenance:operate"));
        if (permission == null || !Integer.valueOf(200).equals(permission.code())
                || permission.data() == null || !permission.data().allowed()) {
            throw new ServiceException(MaintenanceError.TICKET_TECHNICIAN_PERMISSION_REQUIRED);
        }
        MaintenanceTicket ticket = requireTicketForUpdate(ticketId);
        // 在行锁内对照调度员看到的维修人，避免把另一人的派单静默覆盖为改派。
        Long previous = request.previousTechnicianUserId();
        boolean firstAssignment = ticket.getStatus() == TicketStatus.REPORTED
                && previous == null && ticket.getAssignedTechnicianUserId() == null;
        boolean reassignment = ticket.getStatus() == TicketStatus.ASSIGNED && previous != null
                && previous.equals(ticket.getAssignedTechnicianUserId())
                && !previous.equals(request.technicianUserId());
        if (!firstAssignment && !reassignment) {
            throw new ServiceException(MaintenanceError.TICKET_STATE_INVALID);
        }
        TicketStatus from = ticket.getStatus();
        ticket.setAssignedTechnicianUserId(request.technicianUserId());
        ticket.setStatus(TicketStatus.ASSIGNED);
        ticketMapper.updateById(ticket);
        recordEvent(ticketId, dispatcherUserId, "ASSIGNED", from, TicketStatus.ASSIGNED, null, LocalDateTime.now());
        recordAudit(ticket, dispatcherUserId, "ASSIGN", LocalDateTime.now());
        notifyUser(request.technicianUserId(), "您收到一条物业报修工单", ticket.getTitle(), ticket.getId());
        log.info("maintenance ticket status changed. ticketId={} from={} to={} technicianUserId={}",
                ticketId, from, ticket.getStatus(), request.technicianUserId());
        return toDispatchTicket(ticket);
    }

    @Transactional
    public TicketView start(long ticketId, long technicianUserId) {
        MaintenanceTicket ticket = requireTicketForUpdate(ticketId);
        requireAssignee(ticket, technicianUserId);
        if (ticket.getStatus() != TicketStatus.ASSIGNED) {
            throw new ServiceException(MaintenanceError.TICKET_STATE_INVALID);
        }
        ticket.setStatus(TicketStatus.IN_PROGRESS);
        ticketMapper.updateById(ticket);
        recordEvent(ticketId, technicianUserId, "STARTED", TicketStatus.ASSIGNED,
                TicketStatus.IN_PROGRESS, null, LocalDateTime.now());
        roomAvailabilityService.enqueue(ticketId, ticket.getRoomId(), true);
        recordAudit(ticket, technicianUserId, "START", LocalDateTime.now());
        log.info("maintenance ticket status changed. ticketId={} from={} to={}",
                ticketId, TicketStatus.ASSIGNED, TicketStatus.IN_PROGRESS);
        return toView(ticket);
    }

    @Transactional
    public TicketView complete(long ticketId, long technicianUserId, CompletionRequest request) {
        MaintenanceTicket ticket = requireTicketForUpdate(ticketId);
        requireAssignee(ticket, technicianUserId);
        if (ticket.getStatus() != TicketStatus.IN_PROGRESS) {
            throw new ServiceException(MaintenanceError.TICKET_STATE_INVALID);
        }
        ticket.setRepairNote(request.repairNote());
        ticket.setStatus(TicketStatus.WAITING_ACCEPTANCE);
        ticketMapper.updateById(ticket);
        recordEvent(ticketId, technicianUserId, "COMPLETED", TicketStatus.IN_PROGRESS,
                TicketStatus.WAITING_ACCEPTANCE, request.repairNote(), LocalDateTime.now());
        recordAudit(ticket, technicianUserId, "COMPLETE", LocalDateTime.now());
        notifyUser(ticket.getReporterUserId(), "报修工单待验收", ticket.getTitle(), ticketId);
        log.info("maintenance ticket status changed. ticketId={} from={} to={}",
                ticketId, TicketStatus.IN_PROGRESS, TicketStatus.WAITING_ACCEPTANCE);
        return toView(ticket);
    }

    @Transactional
    public TicketView accept(long ticketId, long reporterUserId, AcceptanceRequest request) {
        MaintenanceTicket ticket = requireTicketForUpdate(ticketId);
        requireReporter(ticket, reporterUserId);
        if (ticket.getStatus() != TicketStatus.WAITING_ACCEPTANCE) {
            throw new ServiceException(MaintenanceError.TICKET_STATE_INVALID);
        }
        LocalDateTime now = LocalDateTime.now();
        ticket.setAcceptanceComment(request.comment());
        TicketStatus target = request.accepted() ? TicketStatus.CLOSED : TicketStatus.IN_PROGRESS;
        if (request.accepted()) {
            ticket.setClosedAt(now);
            roomAvailabilityService.enqueue(ticketId, ticket.getRoomId(), false);
        } else {
            ticket.setDeadlineAt(now.plusHours(ticket.getUrgency() == Urgency.URGENT
                    ? urgentSlaHours : normalSlaHours));
            ticket.setEscalatedAt(null);
            roomAvailabilityService.enqueue(ticketId, ticket.getRoomId(), true);
        }
        ticket.setStatus(target);
        ticketMapper.updateById(ticket);
        recordEvent(ticketId, reporterUserId, request.accepted() ? "ACCEPTED" : "REJECTED",
                TicketStatus.WAITING_ACCEPTANCE, target, request.comment(), now);
        recordAudit(ticket, reporterUserId, request.accepted() ? "ACCEPT" : "REJECT", now);
        if (request.accepted()) {
            notifyUser(ticket.getAssignedTechnicianUserId(), "报修工单已验收", ticket.getTitle(), ticketId);
        } else {
            notifyUser(ticket.getAssignedTechnicianUserId(), "报修工单验收未通过", ticket.getTitle(), ticketId);
        }
        log.info("maintenance ticket status changed. ticketId={} from={} to={}",
                ticketId, TicketStatus.WAITING_ACCEPTANCE, target);
        return toView(ticket);
    }

    @Transactional
    public TicketView evaluate(long ticketId, long reporterUserId, EvaluationRequest request) {
        MaintenanceTicket ticket = requireTicketForUpdate(ticketId);
        requireReporter(ticket, reporterUserId);
        if (ticket.getStatus() != TicketStatus.CLOSED) {
            throw new ServiceException(MaintenanceError.TICKET_STATE_INVALID);
        }
        if (ticket.getEvaluatedAt() != null) {
            throw new ServiceException(MaintenanceError.TICKET_ALREADY_EVALUATED);
        }
        LocalDateTime now = LocalDateTime.now();
        ticket.setRating(request.rating());
        ticket.setEvaluationComment(request.comment());
        ticket.setEvaluatedAt(now);
        ticketMapper.updateById(ticket);
        recordEvent(ticketId, reporterUserId, "EVALUATED", TicketStatus.CLOSED,
                TicketStatus.CLOSED, request.comment(), now);
        recordAudit(ticket, reporterUserId, "EVALUATE", now);
        log.info("maintenance ticket evaluated. ticketId={} rating={}", ticketId, request.rating());
        return toView(ticket);
    }

    @Transactional
    public int escalateExpired() {
        long startedAt = System.currentTimeMillis();
        LocalDateTime now = LocalDateTime.now();
        List<MaintenanceTicket> expired = ticketMapper.findExpired(now, ESCALATION_BATCH_SIZE);
        int escalated = 0;
        for (MaintenanceTicket candidate : expired) {
            if (ticketMapper.markEscalated(candidate.getId(), now) == 0) {
                continue;
            }
            MaintenanceTicket ticket = ticketMapper.selectById(candidate.getId());
            recordEvent(ticket.getId(), null, "ESCALATED", ticket.getStatus(),
                    ticket.getStatus(), "超过服务时限", now);
            recordAudit(ticket, null, "ESCALATE", now);
            notifyUser(ticket.getReporterUserId(), "报修工单已超时升级", ticket.getTitle(), ticket.getId());
            notifyUser(ticket.getAssignedTechnicianUserId(), "您负责的报修工单已超时升级",
                    ticket.getTitle(), ticket.getId());
            log.info("maintenance ticket escalated. ticketId={} escalationLevel={}",
                    ticket.getId(), ticket.getEscalationLevel());
            escalated++;
        }
        log.info("maintenance escalation scan finished. task=maintenanceEscalation processed={} costMs={}",
                escalated, System.currentTimeMillis() - startedAt);
        return escalated;
    }

    public int dispatchRoomAvailabilityUpdates() {
        return roomAvailabilityService.dispatchPending();
    }

    private MaintenanceTicket requireTicket(long ticketId) {
        MaintenanceTicket ticket = ticketMapper.selectById(ticketId);
        if (ticket == null) {
            throw new ServiceException(MaintenanceError.TICKET_NOT_FOUND);
        }
        return ticket;
    }

    private MaintenanceTicket requireTicketForUpdate(long ticketId) {
        MaintenanceTicket ticket = ticketMapper.selectForUpdate(ticketId);
        if (ticket == null) {
            throw new ServiceException(MaintenanceError.TICKET_NOT_FOUND);
        }
        return ticket;
    }

    private void requireViewer(MaintenanceTicket ticket, long userId, boolean administrator) {
        if (!administrator && !ticket.getReporterUserId().equals(userId)
                && !Long.valueOf(userId).equals(ticket.getAssignedTechnicianUserId())) {
            throw new ServiceException(MaintenanceError.TICKET_OWNER_REQUIRED);
        }
    }

    private void requireReporter(MaintenanceTicket ticket, long userId) {
        if (!ticket.getReporterUserId().equals(userId)) {
            throw new ServiceException(MaintenanceError.TICKET_OWNER_REQUIRED);
        }
    }

    private void requireAssignee(MaintenanceTicket ticket, long userId) {
        if (ticket.getAssignedTechnicianUserId() == null
                || !ticket.getAssignedTechnicianUserId().equals(userId)) {
            throw new ServiceException(MaintenanceError.TICKET_ASSIGNEE_REQUIRED);
        }
    }

    private void validatePage(long page, long size) {
        if (page < 1 || size < 1 || size > MAX_PAGE_SIZE
                || page - 1 > Long.MAX_VALUE / size) {
            throw new ServiceException(MaintenanceError.TICKET_INVALID_PAGE);
        }
    }

    private void recordEvent(long ticketId, Long actorUserId, String action,
            TicketStatus from, TicketStatus to, String comment, LocalDateTime occurredAt) {
        MaintenanceTicketEvent event = new MaintenanceTicketEvent();
        event.setTicketId(ticketId);
        event.setActorUserId(actorUserId);
        event.setAction(action);
        event.setFromStatus(from == null ? null : from.name());
        event.setToStatus(to == null ? null : to.name());
        event.setComment(comment);
        event.setOccurredAt(occurredAt);
        eventMapper.insert(event);
    }

    private void recordAudit(MaintenanceTicket ticket, Long actorUserId, String action, LocalDateTime occurredAt) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("status", ticket.getStatus().name());
        detail.put("roomId", ticket.getRoomId());
        detail.put("urgency", ticket.getUrgency().name());
        AuditEventRequest request = new AuditEventRequest(null, actorUserId, null,
                "M3", action, "maintenance-ticket", String.valueOf(ticket.getId()),
                "SUCCESS", detail, occurredAt);
        try {
            var response = supportClient.recordAuditEvent(supportInternalToken, request);
            if (response == null || response.code() == null || response.code() != 200) {
                throw new IllegalStateException("Support service rejected the audit event");
            }
        } catch (RuntimeException exception) {
            log.warn("maintenance audit request failed. ticketId={} action={}",
                    ticket.getId(), action, exception);
        }
    }

    private void notifyUser(Long userId, String title, String content, Long ticketId) {
        if (userId == null) {
            return;
        }
        try {
            var response = supportClient.sendNotification(supportInternalToken,
                    new NotificationRequest(userId, title, "工单 #" + ticketId + "：" + content, "IN_APP"));
            if (response == null || response.code() == null || response.code() != 200) {
                throw new IllegalStateException("Support service rejected the notification");
            }
        } catch (RuntimeException exception) {
            log.warn("maintenance notification request failed. ticketId={} recipientUserId={}",
                    ticketId, userId, exception);
        }
    }

    private DispatchTicket toDispatchTicket(MaintenanceTicket ticket) {
        return new DispatchTicket(ticket.getId(), ticket.getAssignedTechnicianUserId(),
                ticket.getRoomId(), ticket.getSeatId(), ticket.getTitle(), ticket.getDescription(),
                ticket.getUrgency(), ticket.getStatus(), ticket.getEscalatedAt() != null,
                ticket.getDeadlineAt(), ticket.getCreatedAt());
    }

    private TicketView toView(MaintenanceTicket ticket) {
        return new TicketView(ticket.getId(), ticket.getReporterUserId(), ticket.getAssignedTechnicianUserId(),
                ticket.getRoomId(), ticket.getSeatId(), ticket.getTitle(), ticket.getDescription(),
                ticket.getUrgency(), ticket.getStatus(), ticket.getEscalatedAt() != null,
                ticket.getEscalationLevel(), ticket.getDeadlineAt(), ticket.getCreatedAt(), ticket.getUpdatedAt(),
                ticket.getClosedAt(), ticket.getRating(), ticket.getEvaluationComment());
    }
}
