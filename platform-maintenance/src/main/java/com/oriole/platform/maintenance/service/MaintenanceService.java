package com.oriole.platform.maintenance.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.oriole.platform.audit.api.AuditModels.AuditEventRequest;
import com.oriole.platform.audit.api.AuditTrail;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.identity.api.IdentityAccess;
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
import com.oriole.platform.notification.api.NotificationModels.NotificationRequest;
import com.oriole.platform.notification.api.NotificationPublisher;
import com.oriole.platform.resource.api.ResourceCatalog;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class MaintenanceService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final int ESCALATION_BATCH_SIZE = 100;
    private static final int MAX_PAGE_SIZE = 100;

    private final MaintenanceTicketMapper ticketMapper;
    private final MaintenanceTicketEventMapper eventMapper;
    private final MaintenanceRoomAvailabilityService roomAvailabilityService;
    private final ResourceCatalog catalog;
    private final IdentityAccess identity;
    private final NotificationPublisher notifications;
    private final AuditTrail audit;

    @Value("${maintenance.escalation.normal-sla-hours:24}")
    private int normalSlaHours;
    @Value("${maintenance.escalation.urgent-sla-hours:4}")
    private int urgentSlaHours;

    public record Viewer(long userId, boolean administrator, boolean canReport, boolean canOperate) {}

    @Transactional
    public TicketView report(long reporterUserId, ReportRequest request) {
        catalog.getRoom(request.roomId());
        if (request.seatId() != null && catalog.listSeats(request.roomId()).stream()
                .noneMatch(seat -> request.seatId().equals(seat.id()))) {
            throw new ServiceException(MaintenanceError.TICKET_SEAT_MISMATCH);
        }

        LocalDateTime now = LocalDateTime.now(ZONE);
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
        ticket.setCreatedAt(now);
        ticket.setUpdatedAt(now);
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
        return ticketMapper.listAssigned(technicianUserId, size, offset)
                .stream().map(this::toView).toList();
    }

    public List<DispatchTicket> listForDispatch(boolean assigned, long page, long size) {
        validatePage(page, size);
        TicketStatus status = assigned ? TicketStatus.ASSIGNED : TicketStatus.REPORTED;
        return ticketMapper.listForDispatch(status, size, (page - 1) * size).stream()
                .map(this::toDispatchTicket).toList();
    }

    public TicketView get(long ticketId, Viewer viewer) {
        return toView(visibleTicket(ticketId, viewer));
    }

    @Transactional(readOnly = true)
    public List<TicketEventView> events(long ticketId, Viewer viewer) {
        visibleTicket(ticketId, viewer);
        return eventMapper.selectList(new QueryWrapper<MaintenanceTicketEvent>()
                .eq("ticket_id", ticketId).orderByAsc("id")).stream()
                .map(event -> new TicketEventView(event.getId(), event.getTicketId(), event.getActorUserId(),
                        event.getAction(), event.getFromStatus() == null ? null
                                : TicketStatus.valueOf(event.getFromStatus()),
                        event.getToStatus() == null ? null : TicketStatus.valueOf(event.getToStatus()),
                        event.getComment(), event.getOccurredAt()))
                .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DispatchTicket assign(long ticketId, long dispatcherUserId, AssignmentRequest request) {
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
        if (!identity.hasExplicitPermission(request.technicianUserId(), "maintenance:operate")) {
            throw new ServiceException(MaintenanceError.TICKET_TECHNICIAN_PERMISSION_REQUIRED);
        }
        LocalDateTime now = LocalDateTime.now(ZONE);
        TicketStatus from = ticket.getStatus();
        ticket.setAssignedTechnicianUserId(request.technicianUserId());
        ticket.setStatus(TicketStatus.ASSIGNED);
        update(ticket, now);
        recordEvent(ticketId, dispatcherUserId, "ASSIGNED", from, TicketStatus.ASSIGNED, null, now);
        recordAudit(ticket, dispatcherUserId, "ASSIGN", now);
        notifyUser(request.technicianUserId(), "您收到一条物业报修工单", ticketId);
        if (previous != null) {
            notifyUser(previous, "报修工单已改派", ticketId);
        }
        log.info("maintenance ticket status changed. ticketId={} from={} to={} technicianUserId={}",
                ticketId, from, ticket.getStatus(), request.technicianUserId());
        return toDispatchTicket(ticket);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TicketView start(long ticketId, long technicianUserId) {
        MaintenanceTicket ticket = requireTicketForUpdate(ticketId);
        requireAssignee(ticket, technicianUserId);
        if (ticket.getStatus() != TicketStatus.ASSIGNED) {
            throw new ServiceException(MaintenanceError.TICKET_STATE_INVALID);
        }
        LocalDateTime now = LocalDateTime.now(ZONE);
        roomAvailabilityService.change(ticketId, ticket.getRoomId(), true, now);
        ticket.setStatus(TicketStatus.IN_PROGRESS);
        update(ticket, now);
        recordEvent(ticketId, technicianUserId, "STARTED", TicketStatus.ASSIGNED, TicketStatus.IN_PROGRESS, null, now);
        recordAudit(ticket, technicianUserId, "START", now);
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
        LocalDateTime now = LocalDateTime.now(ZONE);
        ticket.setRepairNote(request.repairNote());
        ticket.setStatus(TicketStatus.WAITING_ACCEPTANCE);
        update(ticket, now);
        recordEvent(ticketId, technicianUserId, "COMPLETED", TicketStatus.IN_PROGRESS,
                TicketStatus.WAITING_ACCEPTANCE, request.repairNote(), now);
        recordAudit(ticket, technicianUserId, "COMPLETE", now);
        notifyUser(ticket.getReporterUserId(), "报修工单待验收", ticketId);
        log.info("maintenance ticket status changed. ticketId={} from={} to={}",
                ticketId, TicketStatus.IN_PROGRESS, TicketStatus.WAITING_ACCEPTANCE);
        return toView(ticket);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TicketView accept(long ticketId, long reporterUserId, AcceptanceRequest request) {
        MaintenanceTicket ticket = requireTicketForUpdate(ticketId);
        requireReporter(ticket, reporterUserId);
        if (ticket.getStatus() != TicketStatus.WAITING_ACCEPTANCE) {
            throw new ServiceException(MaintenanceError.TICKET_STATE_INVALID);
        }
        LocalDateTime now = LocalDateTime.now(ZONE);
        ticket.setAcceptanceComment(request.comment());
        TicketStatus target = request.accepted() ? TicketStatus.CLOSED : TicketStatus.IN_PROGRESS;
        if (request.accepted()) {
            ticket.setClosedAt(now);
            roomAvailabilityService.change(ticketId, ticket.getRoomId(), false, now);
        } else {
            // 返修沿用原限制，上一轮意见由事件表保留。
            ticket.setRepairNote(null);
            ticket.setDeadlineAt(now.plusHours(ticket.getUrgency() == Urgency.URGENT
                    ? urgentSlaHours : normalSlaHours));
            ticket.setEscalatedAt(null);
        }
        ticket.setStatus(target);
        update(ticket, now);
        recordEvent(ticketId, reporterUserId, request.accepted() ? "ACCEPTED" : "REJECTED",
                TicketStatus.WAITING_ACCEPTANCE, target, request.comment(), now);
        recordAudit(ticket, reporterUserId, request.accepted() ? "ACCEPT" : "REJECT", now);
        notifyUser(ticket.getAssignedTechnicianUserId(),
                request.accepted() ? "报修工单已验收" : "报修工单验收未通过", ticketId);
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
        LocalDateTime now = LocalDateTime.now(ZONE);
        ticket.setRating(request.rating());
        ticket.setEvaluationComment(request.comment());
        ticket.setEvaluatedAt(now);
        update(ticket, now);
        recordEvent(ticketId, reporterUserId, "EVALUATED", TicketStatus.CLOSED,
                TicketStatus.CLOSED, request.comment(), now);
        recordAudit(ticket, reporterUserId, "EVALUATE", now);
        log.info("maintenance ticket evaluated. ticketId={} rating={}", ticketId, request.rating());
        return toView(ticket);
    }

    @Scheduled(cron = "${maintenance.escalation.scan-cron:0 */5 * * * *}", zone = "Asia/Shanghai")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int escalateExpired() {
        long startedAt = System.nanoTime();
        LocalDateTime now = LocalDateTime.now(ZONE);
        List<Long> expired = ticketMapper.findExpired(now, ESCALATION_BATCH_SIZE);
        int escalated = 0;
        for (long id : expired) {
            // 与验收、并发扫描竞争时，只有满足本轮截止条件的更新才产生事件。
            if (ticketMapper.markEscalated(id, now) == 0) {
                continue;
            }
            MaintenanceTicket ticket = ticketMapper.selectById(id);
            recordEvent(ticket.getId(), null, "ESCALATED", ticket.getStatus(),
                    ticket.getStatus(), "超过服务时限", now);
            recordAudit(ticket, null, "ESCALATE", now);
            notifyUser(ticket.getReporterUserId(), "报修工单已超时升级", id);
            if (ticket.getAssignedTechnicianUserId() != null
                    && !ticket.getAssignedTechnicianUserId().equals(ticket.getReporterUserId())) {
                notifyUser(ticket.getAssignedTechnicianUserId(), "您负责的报修工单已超时升级", id);
            }
            log.info("maintenance ticket escalated. ticketId={} escalationLevel={}",
                    ticket.getId(), ticket.getEscalationLevel());
            escalated++;
        }
        if (!expired.isEmpty()) {
            log.info("maintenance escalation scan finished. selected={} processed={} elapsedMs={}",
                    expired.size(), escalated, (System.nanoTime() - startedAt) / 1_000_000);
        }
        return escalated;
    }

    private void update(MaintenanceTicket ticket, LocalDateTime now) {
        ticket.setUpdatedAt(now);
        ticketMapper.updateById(ticket);
    }

    private MaintenanceTicket visibleTicket(long ticketId, Viewer viewer) {
        MaintenanceTicket ticket = ticketMapper.selectById(ticketId);
        if (ticket == null) {
            throw new ServiceException(MaintenanceError.TICKET_NOT_FOUND);
        }
        if (viewer.administrator()
                || (viewer.canReport() && ticket.getReporterUserId().equals(viewer.userId()))
                || (viewer.canOperate() && Long.valueOf(viewer.userId()).equals(ticket.getAssignedTechnicianUserId()))) {
            return ticket;
        }
        throw new ServiceException(MaintenanceError.TICKET_OWNER_REQUIRED);
    }

    private MaintenanceTicket requireTicketForUpdate(long ticketId) {
        MaintenanceTicket ticket = ticketMapper.selectForUpdate(ticketId);
        if (ticket == null) {
            throw new ServiceException(MaintenanceError.TICKET_NOT_FOUND);
        }
        return ticket;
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
        detail.put("escalationLevel", ticket.getEscalationLevel());
        if (ticket.getAssignedTechnicianUserId() != null) {
            detail.put("technicianUserId", ticket.getAssignedTechnicianUserId());
        }
        audit.recordAuditEvent(new AuditEventRequest(null, actorUserId, null,
                "M3", action, "maintenance-ticket", String.valueOf(ticket.getId()),
                "SUCCESS", detail, occurredAt));
    }

    private void notifyUser(long userId, String title, long ticketId) {
        notifications.sendNotification(new NotificationRequest(userId, title, "工单 #" + ticketId, "IN_APP"));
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
