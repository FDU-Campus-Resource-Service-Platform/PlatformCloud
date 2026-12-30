package com.oriole.platform.maintenance.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public final class MaintenanceModels {

    private MaintenanceModels() {
    }

    public enum TicketStatus {
        REPORTED,
        ASSIGNED,
        IN_PROGRESS,
        WAITING_ACCEPTANCE,
        CLOSED
    }

    public enum Urgency {
        NORMAL,
        URGENT
    }

    public record TicketAccess(boolean report, boolean dispatch, boolean operate, boolean accept) {
    }

    public record DispatchTicket(Long id, Long assignedTechnicianUserId, Long roomId, Long seatId,
            String title, String description, Urgency urgency, TicketStatus status, boolean escalated,
            LocalDateTime deadlineAt, LocalDateTime createdAt) {
    }

    public record ReportRequest(@NotNull @Positive Long roomId, @Positive Long seatId,
            @NotBlank @Size(max = 128) String title,
            @NotBlank @Size(max = 4000) String description,
            @NotNull Urgency urgency) {
    }

    public record AssignmentRequest(@NotNull @Positive Long technicianUserId,
            @Positive Long previousTechnicianUserId) {
    }

    public record CompletionRequest(@Size(max = 2000) String repairNote) {
    }

    public record AcceptanceRequest(@NotNull Boolean accepted,
            @Size(max = 2000) String comment) {
    }

    public record EvaluationRequest(@Min(1) @Max(5) int rating,
            @Size(max = 2000) String comment) {
    }

    public record TicketView(Long id, Long reporterUserId, Long assignedTechnicianUserId,
            Long roomId, Long seatId, String title, String description, Urgency urgency,
            TicketStatus status, boolean escalated, int escalationLevel,
            LocalDateTime deadlineAt, LocalDateTime createdAt, LocalDateTime updatedAt,
            LocalDateTime closedAt, Integer rating, String evaluationComment) {
    }

    public record TicketEventView(Long id, Long ticketId, Long actorUserId, String action,
            TicketStatus fromStatus, TicketStatus toStatus, String comment, LocalDateTime occurredAt) {
    }
}
