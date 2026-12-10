# M3 物业报修工单：需求细化与验收

任务书要求故障上报、派单、维修中状态、超时升级、完工验收和评价，并规定维修中的房间应从 M1 可预约列表下架、验收通过后恢复。下表把这些要求映射到当前实现与验证方式。

## 状态与规则

| 任务书要求 | 细化规则 | 实现位置 | 验收方式 |
| --- | --- | --- | --- |
| 故障上报 | 报修人提交房间、可选座位、标题、描述和紧急程度；M3 通过资源目录确认房间及座位归属 | `MaintenanceController.report`、`MaintenanceService.report` | 房间/座位不存在时拒绝；成功时生成 `REPORTED` 工单和事件 |
| 派单 | 仅 `maintenance:dispatch` 可派单；目标用户必须有 `maintenance:operate`；状态为 `REPORTED` 或可重新指派的 `ASSIGNED` | `MaintenanceController.assign`、`MaintenanceService.assign` | 身份服务权限检查；校验事件及通知 |
| 开始维修 | 当前维修人将 `ASSIGNED` 推进到 `IN_PROGRESS` | `MaintenanceService.start` | 非维修人和非法状态拒绝；创建 M1 房间下架 outbox 记录 |
| 超时升级 | 普通工单 24 小时、紧急工单 4 小时；每 5 分钟扫描。首次越期只升级一次，记录等级与事件并通知报修人和维修人 | `MaintenanceEscalationTask`、`MaintenanceService.escalateExpired` | 条件更新保证多个实例竞争时只有一个实例写升级事件 |
| 提交完工 | 当前维修人只能从 `IN_PROGRESS` 提交完工，状态进入 `WAITING_ACCEPTANCE` | `MaintenanceService.complete` | 记录维修说明并通知报修人；此时不恢复座位 |
| 验收通过 | 原报修人将 `WAITING_ACCEPTANCE` 关闭为 `CLOSED` | `MaintenanceService.accept` | 写入 M1 解除下架 outbox 记录 |
| 验收驳回 | 原报修人将 `WAITING_ACCEPTANCE` 退回 `IN_PROGRESS`；按原紧急程度重置时限 | `MaintenanceService.accept` | 记录驳回意见并重新提交 M1 下架操作 |
| 服务评价 | 原报修人只能对 `CLOSED` 工单评价一次，评分为 1 到 5 | `MaintenanceService.evaluate` | 状态、重复评价及评分校验 |

所有状态迁移都在事务中同时写入工单和事件表；详情只允许报修人、当前维修人或有权管理员读取。工单状态和主数据/预约状态由各自服务持有，M3 不访问其他服务的数据库。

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

仓库已有单元测试代码覆盖派单权限、维修人鉴权、验收通过/驳回、M1 outbox 幂等版本和失败重试、超时并发竞争及分页溢出；本次按任务安排未运行构建或测试。发布仓库也有四服务发布清单、Nacos 模板渲染和回滚测试代码。
