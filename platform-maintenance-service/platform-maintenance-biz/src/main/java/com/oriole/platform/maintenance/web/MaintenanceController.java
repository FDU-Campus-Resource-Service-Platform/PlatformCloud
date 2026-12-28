package com.oriole.platform.maintenance.web;

import com.oriole.platform.common.api.R;
import com.oriole.platform.common.security.exception.PermissionError;
import com.oriole.platform.common.security.exception.PermissionException;
import com.oriole.platform.identity.api.IdentityAuthorizationClient;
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
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/maintenance/tickets")
@Tag(name = "物业报修工单", description = "故障上报、派单、维修、验收和评价")
public class MaintenanceController {

    private final MaintenanceService maintenanceService;
    private final IdentityAuthorizationClient identityClient;

    public MaintenanceController(MaintenanceService maintenanceService,
            IdentityAuthorizationClient identityClient) {
        this.maintenanceService = maintenanceService;
        this.identityClient = identityClient;
    }

    @GetMapping("/access")
    @Operation(summary = "查询我的报修权限", description = """
            - 用途：按当前账号的实际权限显示报修、调度、维修和验收入口。
            - 请求：使用登录凭证，无需指定用户 ID。
            - 约束：只查询本人；所有工单操作仍需单独鉴权。
            - 处理：从身份服务获取当前授权，系统管理员具备全部入口权限。
            - 失败：缺少登录凭证 -> PermissionError.NOT_LOGIN。
            - 响应：返回 report、dispatch、operate、accept 四个布尔值。
            """)
    public R<TicketAccess> access(@RequestHeader(name = "Authorization", required = false) String authorization) {
        InternalAuthorizationResponse user = identity(authorization, "maintenance:report", false);
        boolean admin = user.roles().contains("SYSTEM_ADMIN");
        return R.ok(new TicketAccess(user.permitted(), admin || user.permissions().contains("maintenance:dispatch"),
                admin || user.permissions().contains("maintenance:operate"),
                admin || user.permissions().contains("maintenance:accept")));
    }

    @PostMapping
    @Operation(summary = "提交故障报修", description = """
            - 用途：记录校园空间内的物业故障并进入派单队列。
            - 请求：roomId 为资源目录中的房间 ID；seatId 可选；title、description 描述故障；urgency 决定服务时限。
            - 约束：调用者须拥有 maintenance:report 权限；房间及可选座位必须存在且座位属于该房间。
            - 处理：创建 REPORTED 工单和事件记录，按紧急程度计算升级截止时间；不修改 M1 预约状态。
            - 失败：房间或座位不存在 -> MaintenanceError.TICKET_ROOM_NOT_FOUND。
            - 响应：返回新工单及其状态、截止时间。
            """)
    public R<TicketView> report(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody ReportRequest request) {
        long reporterUserId = identity(authorization, "maintenance:report").userId();
        return R.ok(maintenanceService.report(reporterUserId, request));
    }

    @GetMapping("/mine")
    @Operation(summary = "分页查询我的报修", description = """
            - 用途：查看当前用户提交的物业报修进度。
            - 请求：page 从 1 开始；size 范围为 1 至 100。
            - 约束：调用者须拥有 maintenance:report 权限；结果仅包含当前用户提交的工单。
            - 处理：按工单 ID 倒序分页查询，不读取其他用户工单。
            - 失败：分页参数超出范围 -> MaintenanceError.TICKET_INVALID_PAGE。
            - 响应：返回当前用户的工单列表。
            """)
    public R<List<TicketView>> mine(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size) {
        long userId = identity(authorization, "maintenance:report").userId();
        return R.ok(maintenanceService.listReported(userId, page, size));
    }

    @GetMapping("/dispatch")
    @Operation(summary = "分页查询可派工单", description = """
            - 用途：调度员查看待派单或已派单但尚未开始维修的工单。
            - 请求：assigned 默认为 false；page 从 1 开始，size 范围为 1 至 100。
            - 约束：须拥有 maintenance:dispatch 权限；不能查询维修中或已完工的工单。
            - 处理：按截止时间、工单 ID 升序排列，不返回报修人身份或历史意见。
            - 失败：缺少派单权限 -> PermissionError.PERMISSION_DENIED；分页参数超出范围 -> MaintenanceError.TICKET_INVALID_PAGE。
            - 响应：assigned 为 false 时返回待派单列表，为 true 时返回可改派列表。
            """)
    public R<List<DispatchTicket>> dispatch(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(defaultValue = "false") boolean assigned,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size) {
        identity(authorization, "maintenance:dispatch");
        return R.ok(maintenanceService.listForDispatch(assigned, page, size));
    }

    @GetMapping("/assigned")
    @Operation(summary = "分页查询待维修工单", description = """
            - 用途：查看分派给当前维修人员的工单。
            - 请求：page 从 1 开始；size 范围为 1 至 100。
            - 约束：调用者须拥有 maintenance:operate 权限；结果只包含分派给当前用户的工单。
            - 处理：按工单 ID 倒序分页查询。
            - 失败：分页参数超出范围 -> MaintenanceError.TICKET_INVALID_PAGE。
            - 响应：返回当前维修人员的工单列表。
            """)
    public R<List<TicketView>> assigned(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size) {
        long userId = identity(authorization, "maintenance:operate").userId();
        return R.ok(maintenanceService.listAssigned(userId, page, size));
    }

    @GetMapping("/{ticketId}")
    @Operation(summary = "获取报修工单详情", description = """
            - 用途：读取工单状态、责任人和服务时限。
            - 请求：ticketId 为工单 ID。
            - 约束：当前用户须是报修人、当前维修人或系统管理员。
            - 处理：校验工单参与关系后读取单条工单。
            - 失败：工单不存在 -> MaintenanceError.TICKET_NOT_FOUND；无权查看 -> MaintenanceError.TICKET_OWNER_REQUIRED。
            - 响应：返回工单详情。
            """)
    public R<TicketView> get(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long ticketId) {
        InternalAuthorizationResponse viewer = viewer(authorization);
        return R.ok(maintenanceService.get(ticketId, viewer.userId(), viewer.roles().contains("SYSTEM_ADMIN")));
    }

    @GetMapping("/{ticketId}/events")
    @Operation(summary = "查询工单流转记录", description = """
            - 用途：追溯工单上报、派单、维修、验收和升级事件。
            - 请求：ticketId 为工单 ID。
            - 约束：当前用户须是报修人、当前维修人或系统管理员。
            - 处理：按事件产生顺序返回状态迁移记录。
            - 失败：工单不存在 -> MaintenanceError.TICKET_NOT_FOUND；无权查看 -> MaintenanceError.TICKET_OWNER_REQUIRED。
            - 响应：返回工单事件列表。
            """)
    public R<List<TicketEventView>> events(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long ticketId) {
        InternalAuthorizationResponse viewer = viewer(authorization);
        return R.ok(maintenanceService.events(ticketId, viewer.userId(), viewer.roles().contains("SYSTEM_ADMIN")));
    }

    @PostMapping("/{ticketId}/assignment")
    @Operation(summary = "指派维修人员", description = """
            - 用途：将新报修工单分配给具备维修权限的用户。
            - 请求：technicianUserId 为新维修人 ID，改派时须提供列表中的 previousTechnicianUserId，首次派单省略。
            - 约束：调用者须拥有 maintenance:dispatch 权限；目标用户须拥有 maintenance:operate 权限；工单须处于 REPORTED 或 ASSIGNED。
            - 处理：加锁核对原维修人，拒绝重复指派或过期操作，成功后记录事件并通知新维修人。
            - 失败：工单不存在 -> MaintenanceError.TICKET_NOT_FOUND；工单状态不允许 -> MaintenanceError.TICKET_STATE_INVALID；目标用户无维修权限 -> MaintenanceError.TICKET_TECHNICIAN_PERMISSION_REQUIRED。
            - 响应：返回与派单列表相同的工单摘要，不含报修人身份和历史意见。
            """)
    public R<DispatchTicket> assign(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long ticketId, @Valid @RequestBody AssignmentRequest request) {
        long dispatcherUserId = identity(authorization, "maintenance:dispatch").userId();
        return R.ok(maintenanceService.assign(ticketId, dispatcherUserId, request));
    }

    @PostMapping("/{ticketId}/start")
    @Operation(summary = "开始维修工单", description = """
            - 用途：由已指派的维修人员确认开始处理故障。
            - 请求：ticketId 为工单 ID。
            - 约束：调用者须拥有 maintenance:operate 权限且为当前维修人；工单须处于 ASSIGNED。
            - 处理：将工单状态推进到 IN_PROGRESS 并记录事件。
            - 失败：工单不存在 -> MaintenanceError.TICKET_NOT_FOUND；状态不允许 -> MaintenanceError.TICKET_STATE_INVALID；调用者不是维修人 -> MaintenanceError.TICKET_ASSIGNEE_REQUIRED。
            - 响应：返回维修中工单。
            """)
    public R<TicketView> start(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long ticketId) {
        long technicianUserId = identity(authorization, "maintenance:operate").userId();
        return R.ok(maintenanceService.start(ticketId, technicianUserId));
    }

    @PostMapping("/{ticketId}/completion")
    @Operation(summary = "提交维修完工", description = """
            - 用途：提交维修结果并请求报修人验收。
            - 请求：ticketId 为工单 ID；repairNote 可记录维修处理说明。
            - 约束：调用者须拥有 maintenance:operate 权限且为当前维修人；工单须处于 IN_PROGRESS。
            - 处理：将状态推进到 WAITING_ACCEPTANCE，记录事件并通知报修人；不直接关闭工单。
            - 失败：工单不存在 -> MaintenanceError.TICKET_NOT_FOUND；状态不允许 -> MaintenanceError.TICKET_STATE_INVALID；调用者不是维修人 -> MaintenanceError.TICKET_ASSIGNEE_REQUIRED。
            - 响应：返回待验收工单。
            """)
    public R<TicketView> complete(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long ticketId, @Valid @RequestBody CompletionRequest request) {
        long technicianUserId = identity(authorization, "maintenance:operate").userId();
        return R.ok(maintenanceService.complete(ticketId, technicianUserId, request));
    }

    @PostMapping("/{ticketId}/acceptance")
    @Operation(summary = "验收维修结果", description = """
            - 用途：由报修人确认维修完成或退回返修。
            - 请求：ticketId 为工单 ID；accepted=true 表示通过；comment 可说明验收意见。
            - 约束：调用者须拥有 maintenance:accept 权限且为原报修人；工单须处于 WAITING_ACCEPTANCE。
            - 处理：通过时关闭工单；驳回时恢复 IN_PROGRESS、重置服务时限并记录事件。
            - 失败：工单不存在 -> MaintenanceError.TICKET_NOT_FOUND；状态不允许 -> MaintenanceError.TICKET_STATE_INVALID；调用者不是报修人 -> MaintenanceError.TICKET_OWNER_REQUIRED。
            - 响应：返回验收后的工单状态。
            """)
    public R<TicketView> accept(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long ticketId, @Valid @RequestBody AcceptanceRequest request) {
        long reporterUserId = identity(authorization, "maintenance:accept").userId();
        return R.ok(maintenanceService.accept(ticketId, reporterUserId, request));
    }

    @PostMapping("/{ticketId}/evaluation")
    @Operation(summary = "评价维修服务", description = """
            - 用途：由报修人对已验收关闭的工单进行一次评分。
            - 请求：ticketId 为工单 ID；rating 范围为 1 至 5；comment 可选。
            - 约束：调用者须拥有 maintenance:report 权限且为原报修人；工单状态须为 CLOSED，且尚未评价。
            - 处理：保存评分、意见和评价时间，并记录事件。
            - 失败：工单不存在 -> MaintenanceError.TICKET_NOT_FOUND；工单状态不允许 -> MaintenanceError.TICKET_STATE_INVALID；重复评价 -> MaintenanceError.TICKET_ALREADY_EVALUATED。
            - 响应：返回含评价信息的工单。
            """)
    public R<TicketView> evaluate(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long ticketId, @Valid @RequestBody EvaluationRequest request) {
        long reporterUserId = identity(authorization, "maintenance:report").userId();
        return R.ok(maintenanceService.evaluate(ticketId, reporterUserId, request));
    }

    private InternalAuthorizationResponse viewer(String authorization) {
        InternalAuthorizationResponse user = identity(authorization, "maintenance:report", false);
        if (!user.permitted() && !user.permissions().contains("maintenance:operate")) {
            throw new PermissionException(PermissionError.PERMISSION_DENIED, HttpStatus.FORBIDDEN);
        }
        return user;
    }

    private InternalAuthorizationResponse identity(String authorization, String permission) {
        return identity(authorization, permission, true);
    }

    private InternalAuthorizationResponse identity(String authorization, String permission, boolean requireAllowed) {
        if (authorization == null || !authorization.startsWith("Bearer ") || authorization.substring(7).isBlank()) {
            throw new PermissionException(PermissionError.NOT_LOGIN);
        }
        InternalAuthorizationResponse user = identityClient.authorize(authorization, permission);
        if (user == null || user.userId() <= 0 || (requireAllowed && !user.permitted())) {
            throw new PermissionException(PermissionError.PERMISSION_DENIED, HttpStatus.FORBIDDEN);
        }
        return user;
    }
}
