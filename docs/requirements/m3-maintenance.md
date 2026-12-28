# M3 物业报修工单：需求细化与验收

任务书要求故障上报、派单、维修中状态、超时升级、完工验收和评价，并规定维修中的房间应从 M1 可预约列表下架、验收通过后恢复。下表把这些要求映射到当前实现与验证方式。

## 状态与规则

| 任务书要求 | 细化规则 | 实现位置 | 验收方式 |
| --- | --- | --- | --- |
| 故障上报 | 报修人提交房间、可选座位、标题、描述和紧急程度；M3 通过资源目录确认房间及座位归属 | `MaintenanceController.report`、`MaintenanceService.report` | 房间/座位不存在时拒绝；成功时生成 `REPORTED` 工单和事件 |
| 派单与改派 | 调度员按截止时间查看待派单和可改派工单。新维修人须启用且具备维修权限。仅在开始维修前允许改派 | `MaintenanceController.dispatch`、`IdentityController.technicians`、`MaintenanceService.assign` | 核对权限、重复提交和过期改派，失败时不能覆盖原维修人或产生通知 |
| 开始维修 | 当前维修人将 `ASSIGNED` 推进到 `IN_PROGRESS` | `MaintenanceService.start` | 非维修人和非法状态拒绝；创建 M1 房间下架 outbox 记录 |
| 超时升级 | 普通工单 24 小时、紧急工单 4 小时；每 5 分钟扫描。首次越期只升级一次，记录等级与事件并通知报修人和维修人 | `MaintenanceEscalationTask`、`MaintenanceService.escalateExpired` | 条件更新保证多个实例竞争时只有一个实例写升级事件 |
| 提交完工 | 当前维修人只能从 `IN_PROGRESS` 提交完工，状态进入 `WAITING_ACCEPTANCE` | `MaintenanceService.complete` | 记录维修说明并通知报修人；此时不恢复座位 |
| 验收通过 | 原报修人将 `WAITING_ACCEPTANCE` 关闭为 `CLOSED` | `MaintenanceService.accept` | 写入 M1 解除下架 outbox 记录 |
| 验收驳回 | 原报修人将 `WAITING_ACCEPTANCE` 退回 `IN_PROGRESS`，按原紧急程度重置时限，清空本轮升级时间，保留累计等级 | `MaintenanceService.accept`、`MaintenanceTicket.escalatedAt` | 重新读库，下一轮逾期只升级一次。驳回时继续下架，第二轮意见留空时不沿用旧意见，历史保留在事件中 |
| 服务评价 | 原报修人只能对 `CLOSED` 工单评价一次，评分为 1 到 5 | `MaintenanceService.evaluate` | 状态、重复评价及评分校验 |

所有状态迁移都在事务中同时写入工单和事件表。详情及时间线限具备业务权限的原报修人、当前维修人或系统管理员读取。管理员查看权限不代替验收、评价的本人校验。工单、资源和预约状态由各自服务持有，M3 不访问其他服务的数据库。

## Web 与调度接口

PlatformView 的 `#/maintenance` 页面使用现有登录凭证。所有写操作由后端独立鉴权，前端只根据权限选择可用入口。本轮未新增数据库迁移。

| 接口 | 调用条件与返回 |
| --- | --- |
| `GET /api/maintenance/tickets/access` | 查询本人四项能力 `report`、`dispatch`、`operate`、`accept`。日常报修账号需同时配置 `maintenance:report` 和 `maintenance:accept` 才能从本人列表完成验收 |
| `GET /api/maintenance/tickets/dispatch` | 需要 `maintenance:dispatch`。默认仅返回 `REPORTED`，传 `assigned=true` 仅返回 `ASSIGNED`。按 `deadline_at, id` 升序，`page` 从 1 开始，`size` 为 1 至 100 |
| `GET /api/identity/maintenance-technicians` | 身份服务校验派单权限，按 ID 升序列出持有 `maintenance:operate` 的启用账号，只返回 `id` 与 `displayName`。默认 `afterId=0`，每批最多 50 人，继续查询传上一批末尾 ID |
| `POST /api/maintenance/tickets/{id}/assignment` | 首次派单传 `technicianUserId`。改派还须传列表中看到的原维修人 `previousTechnicianUserId`。响应改为与调度列表相同的摘要，不含报修人 ID、历史意见和评价 |

派单前重新检查目标用户的维修权限，撤权后返回 `7642`。锁定工单后核对原维修人，状态或原维修人已变、改派给同一人时返回 `7621`。客户端重新读取列表，由调度员重新确认。此校验针对当前状态与原维修人，不提供完整历史版本比较。

## M3→M1 状态写回契约

M3 在工单进入 `IN_PROGRESS` 时，在同一数据库事务内写入待投递记录；验收通过时写入解除记录。后台投递任务调用 `platform-seat-api` 的 `SeatAvailabilityClient`，请求包含房间 ID、来源类型 `M3_MAINTENANCE`、工单 ID、outbox 版本号和是否下架。

当前功能分支的 M1 接收端按 `(sourceType, sourceId)` 幂等维护状态，旧版本请求不覆盖新状态；相同版本但内容不同会返回冲突。解除某张工单的来源状态时，不会清除该房间来自其他工单或模块的限制。M1 搜索和预约提交都检查房间的所有有效来源；写入预约与封锁更新通过房间锁串行化。

M3 投递失败后保留 outbox 行并按递增间隔重试，单次最长间隔 5 分钟。成功标记和重试时间更新都只作用于仍为 `PENDING` 的行，避免并发扫描把已投递操作重新置回待重试。M1 接收端和 M3 写回端现已在功能分支具备代码；合并、配置内部凭证并联调之前，不能声称跨模块下架/恢复已端到端通过。

## 依赖与一致性

- 房间、座位校验通过资源目录公开 API；身份和派单权限通过身份服务公开 API。
- 通知和公共审计事件通过支撑服务公开 API。支撑服务失败时，M3 保留本地工单事件并写告警日志；通知/公共审计接口当前采用尽力投递。
- 工单事件表用于 M3 自身时间线；M1 占用来源由 M1 保存。两者的数据所有权不互相替代。
- 超时升级规则、拒收返修后的时限重置和通知对象属于 M3 的业务细化选择，需由组内确认后形成验收基线。

## 质量检查

以下是本轮补充的验收用例和预期结果，尚未执行构建、自动化测试或真实环境联调。

| 编号 | 对应测试 | 预期结果 |
| --- | --- | --- |
| M3-01 | `MaintenanceServiceTest`、`MaintenanceApplicationTest` | 非调度员无派单权限。队列按时限和编号分页。目标撤权、旧页面改派、重复指派不写工单事件。管理员能查看，非参与人不能查看 |
| M3-02 | `IdentityApplicationTest`、PlatformView 的 `tests/maintenance.spec.ts` | 候选人去重并排除停用和无权限用户。三类角色通过各自入口处理工单。冲突后显示警告，已评价工单无法重复评价 |
| M3-03 | `MaintenanceApplicationTest.reworkClearsThePersistedEscalationAndOnlyAcceptanceReleasesTheRoom` | H2 重新读取返修状态和时限，第二轮只升级一次。模拟 M1 接收，检查三次投递分别为下架、继续下架、恢复，版本等于对应 outbox 行 ID |
| INT-01 | `SeatApplicationTest.maintenanceRedeliveryCannotReopenOrReleaseAnotherTicketsBlock` | 从 M1 接收接口写入同室两张维修工单。解除第一张后仍不可搜索或直接预约，全部解除后旧消息重投不能重新下架 |

跨仓联调仍需在合并后使用真实 M3 和 M1 核对搜索、直接预约、既有个人预约与 M2 整室占用。当前 M3 分支的维修拒绝码为 `ROOM_BLOCKED`，现有 M1 主分支统一返回 `OVERLAP`。合并评审需确认公开错误码，并保留两类房间限制。
