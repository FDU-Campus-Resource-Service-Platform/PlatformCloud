# 公共能力接入

同进程模块注入表中的 Java 接口。HTTP 路径供前端和兼容性测试使用。Java 层直接返回模型，业务失败通过 `ServiceException` 或 `PermissionException` 表达。Web 层保持原有 `R<T>` 包装，登录失效码为 `2122`，缺少登录凭证为 HTTP 401，常规角色权限不足为 HTTP 403。收件箱归属错误使用业务码，详见文末。

| 能力 | Java 接口 | 约定 |
| --- | --- | --- |
| 会话和授权 | [IdentityAccess](../platform-identity/src/main/java/com/oriole/platform/identity/api/IdentityAccess.java) | `currentUser`、`authorize` 接收带 `Bearer ` 前缀的完整请求头。`hasExplicitPermission` 校验目标用户的实际授权。 |
| 组织目录 | [OrganizationDirectory](../platform-identity/src/main/java/com/oriole/platform/identity/api/OrganizationDirectory.java) | `getOrganization` 校验组织，`organizationIds` 查询在用用户的直接归属。 |
| 空间主数据 | [ResourceCatalog](../platform-resource/src/main/java/com/oriole/platform/resource/api/ResourceCatalog.java) | `getRoom`、`listRooms` 和 `listSeats` 用于核对目录。预约候选及按 ID 预约前均调用 `activeSeats`。 |
| 站内信 | [NotificationPublisher](../platform-notification/src/main/java/com/oriole/platform/notification/api/NotificationPublisher.java) | `sendNotification` 写入单条通知。可重试的业务事件调用 `publish` 联合写入通知与审计。 |
| 操作记录 | [AuditTrail](../platform-audit/src/main/java/com/oriole/platform/audit/api/AuditTrail.java) | `recordAuditEvent` 追加单条审计。调用者传入已验证的操作人和业务目标。 |

## 登录和授权

以下路径前缀为 `/api/identity`。常规写请求使用 JSON。`bootstrap` 只在空用户库且已配置初始化密码与令牌时接受 `X-Bootstrap-Token`。

| 方法与路径 | 使用方式 |
| --- | --- |
| `POST /login`、`GET /me`、`POST /logout` | 登录参数为 `username`、`password`，返回 `accessToken`、`expiresAt`、`user`。登出使当前令牌失效。 |
| `GET /users`、`POST /users`、`PATCH /users/{id}` | 系统管理员管理账号。新增传 `username`、`password`、`displayName`、可选 `email`。更新传 `displayName`、`status` 和可选 `email`。停用状态为 `DISABLED`，会撤销会话。 |
| `GET /roles`、`POST /roles`、`GET /permissions`、`POST /permissions` | 管理员使用 `code`、`name` 与可选 `description` 维护角色、权限。删除时使用 `DELETE /roles/{id}` 或 `DELETE /permissions/{id}`。 |
| `POST /roles/{roleId}/permissions/{permissionId}` | 绑定权限。原路径用 `DELETE` 解除。 |
| `POST /users/{userId}/roles/{roleId}` | 绑定角色。原路径用 `DELETE` 解除。最后一位在用管理员不可停用或撤权。 |
| `GET /organizations`、`POST /organizations` | 管理员维护组织。传 `code`、`name` 和可选的已有 `parentId`。 |
| `POST /users/{userId}/organizations/{organizationId}` | 管理员绑定成员，可重复请求。`DELETE` 解除，`GET /users/{userId}/organizations` 查询归属。 |
| `GET /me/organizations` | 已登录用户查询本人的直接归属。 |
| `GET /maintenance-technicians?afterId=0` | 须有派单权限。仅返回在用且显式具备维修权限的人员，每批最多 50 人，按 ID 升序，仅含 `id` 和 `displayName`。派单时仍要检查候选人的当前权限。 |

系统管理员角色 `SYSTEM_ADMIN` 可管理用户、组织和 RBAC。普通岗位由管理员建立后分配。业务授权 `authorize` 认可系统管理员。维修人员候选和 `hasExplicitPermission` 仅认可实际角色授权，不靠管理员身份推断维修资格。

| 权限码 | 对接约定 |
| --- | --- |
| `identity:admin` | 保留平台身份管理权限码。用户和角色管理入口仍要求 `SYSTEM_ADMIN`。 |
| `resource:admin` | 管理空间和座位主数据、房间所属组织 |
| `support:notification:read` | 只读、标记本人的通知。建议给需要收件箱的岗位同时授予。 |
| `support:audit:read` | 检索审计记录 |
| `classroom:apply`、`classroom:review:first`、`classroom:review:final` | 分别对应申请人、初审、终审，M2 仍检查自审和两级审核人隔离 |
| `maintenance:report`、`maintenance:dispatch`、`maintenance:operate`、`maintenance:accept` | 分别对应报修、派单、维修、验收，业务使用方为 [物业报修](../platform-maintenance/README.md) |

### 常见身份错误

| 业务码 | 处理方式 |
| --- | --- |
| `2111` | 已有初始管理员，并发初始化也只接受一次 |
| `2121`、`2122` | 凭证不正确或会话失效，用户停用时不会继续发放会话 |
| `2215` | 邮箱已被使用 |
| `2314` | 需先为另一名在用账号授予系统管理员角色 |
| `2511`、`2512` | 组织编码重复或找不到所指组织 |

## 空间与座位

前缀为 `/api/resources`。先按层级创建目录。下列路径均支持 `GET` 列表和 `POST` 新增，写操作需要 `resource:admin`。

| 路径 | 请求字段 |
| --- | --- |
| `/campuses` | `code`、`name`、可选 `address` |
| `/campuses/{campusId}/buildings` | `code`、`name` |
| `/buildings/{buildingId}/floors` | `code`、`name`、`sortOrder` |
| `/floors/{floorId}/rooms` | `code`、`name`、`roomType`，可选 `organizationId` |
| `/rooms/{roomId}/seats` | `code`、`name`、`seatType`，可选 `features`，如 `["POWER","WINDOW"]` |

- `GET /rooms/{roomId}` 查询房间。`PUT /rooms/{roomId}/organization` 提交 `{"organizationId": 3}` 限制院系，`DELETE` 原路径恢复全校开放。组织父子关系用于展示，成员权限按直接归属生效。
- `PATCH /campuses/{id}` 更新校区。`PATCH /rooms/{id}/status`、`PATCH /seats/{id}/master-status` 接受 `{"status":"ACTIVE"}` 或 `{"status":"INACTIVE"}`。维修、个人预约、整室占用不修改静态启停状态。
- `GET /seats/search` 使用 `campusId`，可选 `buildingId`、`floorId`、`roomId`、`seatType`、`feature`、`status`。`feature` 匹配完整标记，避免把 `POW` 当作 `POWER`。目录接口不计算时段冲突。
- `GET /seats/active` 使用同一空间筛选条件，另传 `afterId` 和 `limit`，可选 `seatId`。游标从 0 开始，每批 1 到 101 条。仅返回上级空间及座位均启用、符合组织范围的候选。匿名只见全校开放的候选，传入任意 `userId` 参数无效。
- `GET /api/seat/search` 在上述候选基础上由 M1 检查 `startsAt`、`endsAt`、维修和预约占用。只有 M1 的 `POST /api/seat/reservations` 能确认个人预约。目录和房间详情仍可用于审批及报修，不能用目录列表代替准入判断。

### Booking 与教室申请接入

| 方法与路径 | 参数与响应 |
| --- | --- |
| `GET /api/seat/search` | 必填 `campusId`、`startsAt`、`endsAt`。允许空间、座位类型和特征筛选。每次扫描 `size` 个候选，默认 50，最多 100。返回 `seats` 和 `nextAfterId`，整页都被占用时仍应继续按游标翻页，直到响应没有游标。 |
| `POST /api/seat/reservations` | 登录后传 `campusId`、`seatId`、`startsAt`、`endsAt`。同一用户重试相同预约返回原记录。不可用或不符合组织范围返回 `7112`，时段冲突返回 `7113`。 |
| `GET /api/seat/reservations/mine` | 登录后查询自己的预约，按开始时间倒序。`page` 从 1 开始，`size` 默认 20，最多 100。 |

时段使用上海本地时间，精确到秒，前一笔的结束时间可以等于下一笔的开始时间。Booking 用 `roomIdOfSeat` 定位房间锁，在获锁后调用 `activeSeats` 复查座位及组织范围。整室申请在同一把锁内读取完整座位目录，防止遗漏刚登记并已被预约的座位。目录查询失败沿用个人预约模块的 `7114` 和教室申请模块的 `8114`。状态回执见[教室联调记录](../platform-classroom/README.md)。

## 维修限制和工单

M3 通过 `booking.api.MaintenanceRestriction.apply(Change)` 写入房间 ID、工单 ID、递增版本和是否下架。Booking 固定来源为 `M3_MAINTENANCE`，按同一房间锁串行处理个人预约、整室占用和维修限制。同版本不同内容或同工单跨房间返回 `7118`。限制解除后仍保留版本，防止过期下架重放。对外接口、岗位权限及重试行为见[报修联调](../platform-maintenance/README.md)。

## 通知与审计

前缀为 `/api/support`，保留原前端路径。`GET /users/{userId}/notifications` 查询本人收件箱，`POST /users/{userId}/notifications/{notificationId}/read` 标记已读。已登录且具有通知权限的用户尝试查看或更新他人收件箱时，沿用 HTTP 200 和业务码 6112。`GET /audit-events` 支持 `actorUserId`、`moduleCode`、`actionCode`、`targetType`、`targetId` 组合过滤。列表均支持从 1 开始的 `page` 和最多 100 条的 `size`。

- 身份和资源模块在变更事务中同步发布 `IdentityChange`、`ResourceChange`。审计保存操作人、目标类型、编号和必要的关联编号，不保存密码、会话令牌和原始请求体。
- 工单事件、站内信和操作记录在工单事务中一同提交。维修限制重试不重复写工单通知和审计。
- 需要独立重试通知与审计的业务事件传入 `Publication(notification, audit)`。`audit.requestId` 在模块内标识一次不可变事件。通知、审计、去重记录在同一事务中提交。重试使用相同内容和时间，同键内容改变返回 `6412`。单独发送通知或追加审计不提供联合去重。
- 当前渠道为 `IN_APP`。预约前提醒、逾时提醒的触发条件由 M1 维护，外部邮件或微信发送尚未接入。
- 历史兼容入口包括身份权限校验、资源初始化、整室占用和支撑写入。各自的内部令牌默认留空，未配置时拒绝写入。模块间的正常调用无需配置内部令牌，前端不应持有这些凭据。
