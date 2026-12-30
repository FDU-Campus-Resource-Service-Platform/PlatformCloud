package com.oriole.platform.maintenance.web;

import com.oriole.platform.common.api.R;
import com.oriole.platform.common.security.exception.PermissionError;
import com.oriole.platform.common.security.exception.PermissionException;
import com.oriole.platform.identity.api.IdentityAccess;
import com.oriole.platform.identity.api.IdentityModels.InternalAuthorizationResponse;
import com.oriole.platform.maintenance.api.MaintenanceModels.AcceptanceRequest;
import com.oriole.platform.maintenance.api.MaintenanceModels.AssignmentRequest;
import com.oriole.platform.maintenance.api.MaintenanceModels.CompletionRequest;
import com.oriole.platform.maintenance.api.MaintenanceModels.DispatchTicket;
import com.oriole.platform.maintenance.api.MaintenanceModels.EvaluationRequest;
import com.oriole.platform.maintenance.api.MaintenanceModels.ReportRequest;
import com.oriole.platform.maintenance.api.MaintenanceModels.TicketAccess;
import com.oriole.platform.maintenance.api.MaintenanceModels.TicketEventView;
import com.oriole.platform.maintenance.api.MaintenanceModels.TicketView;
import com.oriole.platform.maintenance.service.MaintenanceService;
import com.oriole.platform.maintenance.service.MaintenanceService.Viewer;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/maintenance/tickets")
public class MaintenanceController {

    private final MaintenanceService maintenanceService;
    private final IdentityAccess identityAccess;

    @GetMapping("/access")
    public R<TicketAccess> access(@RequestHeader(name = "Authorization", required = false) String authorization) {
        InternalAuthorizationResponse user = identity(authorization, "maintenance:report", false);
        boolean admin = user.roles().contains("SYSTEM_ADMIN");
        return R.ok(new TicketAccess(user.permitted(), admin || user.permissions().contains("maintenance:dispatch"),
                admin || user.permissions().contains("maintenance:operate"),
                admin || user.permissions().contains("maintenance:accept")));
    }

    @PostMapping
    public R<TicketView> report(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody ReportRequest request) {
        long reporterUserId = identity(authorization, "maintenance:report").userId();
        return R.ok(maintenanceService.report(reporterUserId, request));
    }

    @GetMapping("/mine")
    public R<List<TicketView>> mine(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size) {
        long userId = identity(authorization, "maintenance:report").userId();
        return R.ok(maintenanceService.listReported(userId, page, size));
    }

    @GetMapping("/dispatch")
    public R<List<DispatchTicket>> dispatch(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(defaultValue = "false") boolean assigned,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size) {
        identity(authorization, "maintenance:dispatch");
        return R.ok(maintenanceService.listForDispatch(assigned, page, size));
    }

    @GetMapping("/assigned")
    public R<List<TicketView>> assigned(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size) {
        long userId = identity(authorization, "maintenance:operate").userId();
        return R.ok(maintenanceService.listAssigned(userId, page, size));
    }

    @GetMapping("/{ticketId}")
    public R<TicketView> get(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long ticketId) {
        return R.ok(maintenanceService.get(ticketId, viewer(authorization)));
    }

    @GetMapping("/{ticketId}/events")
    public R<List<TicketEventView>> events(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long ticketId) {
        return R.ok(maintenanceService.events(ticketId, viewer(authorization)));
    }

    @PostMapping("/{ticketId}/assignment")
    public R<DispatchTicket> assign(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long ticketId, @Valid @RequestBody AssignmentRequest request) {
        long dispatcherUserId = identity(authorization, "maintenance:dispatch").userId();
        return R.ok(maintenanceService.assign(ticketId, dispatcherUserId, request));
    }

    @PostMapping("/{ticketId}/start")
    public R<TicketView> start(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long ticketId) {
        long technicianUserId = identity(authorization, "maintenance:operate").userId();
        return R.ok(maintenanceService.start(ticketId, technicianUserId));
    }

    @PostMapping("/{ticketId}/completion")
    public R<TicketView> complete(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long ticketId, @Valid @RequestBody CompletionRequest request) {
        long technicianUserId = identity(authorization, "maintenance:operate").userId();
        return R.ok(maintenanceService.complete(ticketId, technicianUserId, request));
    }

    @PostMapping("/{ticketId}/acceptance")
    public R<TicketView> accept(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long ticketId, @Valid @RequestBody AcceptanceRequest request) {
        long reporterUserId = identity(authorization, "maintenance:accept").userId();
        return R.ok(maintenanceService.accept(ticketId, reporterUserId, request));
    }

    @PostMapping("/{ticketId}/evaluation")
    public R<TicketView> evaluate(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long ticketId, @Valid @RequestBody EvaluationRequest request) {
        long reporterUserId = identity(authorization, "maintenance:report").userId();
        return R.ok(maintenanceService.evaluate(ticketId, reporterUserId, request));
    }

    private Viewer viewer(String authorization) {
        InternalAuthorizationResponse user = identity(authorization, "maintenance:report", false);
        if (!user.permitted() && !user.permissions().contains("maintenance:operate")) {
            throw new PermissionException(PermissionError.PERMISSION_DENIED, HttpStatus.FORBIDDEN);
        }
        return new Viewer(user.userId(), user.roles().contains("SYSTEM_ADMIN"), user.permitted(),
                user.permissions().contains("maintenance:operate"));
    }

    private InternalAuthorizationResponse identity(String authorization, String permission) {
        return identity(authorization, permission, true);
    }

    private InternalAuthorizationResponse identity(String authorization, String permission, boolean requireAllowed) {
        if (authorization == null || !authorization.startsWith("Bearer ") || authorization.substring(7).isBlank()) {
            throw new PermissionException(PermissionError.NOT_LOGIN);
        }
        InternalAuthorizationResponse user = identityAccess.authorize(authorization, permission);
        if (user == null || user.userId() <= 0 || (requireAllowed && !user.permitted())) {
            throw new PermissionException(PermissionError.PERMISSION_DENIED, HttpStatus.FORBIDDEN);
        }
        return user;
    }
}
