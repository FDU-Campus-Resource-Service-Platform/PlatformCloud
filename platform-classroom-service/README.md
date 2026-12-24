# M2 整教室预约联调约定

本分支给 M1、M3 和 D 提供可直接对接的接口和验收用例。M2 负责审批与重试，M1 对个人预约、整室占用和维修限制做最终冲突判定。所有跨服务操作通过各自的 API 完成。

## D 身份与资源

M2 用登录者的 Bearer 凭证调用 `GET /api/identity/internal/authorize?permission=...`，读取 `userId` 和 `permitted`。D 负责登记下列权限码、映射岗位并提供三个不同身份的联调账号。权限码见 [ClassroomPermissions](platform-classroom-api/src/main/java/com/oriole/platform/classroom/api/ClassroomPermissions.java)。

| 权限 | M2 入口，统一前缀为 `/api/classroom/applications` |
| --- | --- |
| `classroom:apply` | `POST` 根路径提交申请、`GET /mine` 查询本人申请、`POST /{id}/cancel` 撤销本人申请 |
| `classroom:review:first` | `GET /first-review` 和 `POST /{id}/first-review` |
| `classroom:review:final` | `GET /final-review` 和 `POST /{id}/final-review` |

即使 D 允许多个操作，申请人也不能自审，同一人不能完成两级审批。岗位名由 D 管理。M2 使用 `listRooms(floorId)` 校验房间归属及 ACTIVE 状态。M1 使用 `listSeats(roomId)` 取得完整座位清单以检查已有预约，包括后来停用的座位。

## M1 整室占用

终审通过先进入 `AWAITING_SEAT_CONFIRMATION`。M2 调用 [RoomOccupancyClient](../platform-seat-service/platform-seat-api/src/main/java/com/oriole/platform/seat/api/RoomOccupancyClient.java) 的 `POST /api/seat/internal/room-occupancies`。两端通过环境或 Nacos 提供同一个 `seat.classroom-token`，请求头为 `X-Platform-Internal-Token`。M2 缺少配置时暂停投递，M1 缺少配置时拒绝写入。

请求示例（联调时选择未来时段）

```json
{
  "applicationId": "2b748b0e-4d93-4f65-8511-6328ddf23be5",
  "roomId": 42,
  "startsAt": "2030-06-01T09:00:00",
  "endsAt": "2030-06-01T11:00:00"
}
```

时间按上海本地时间精确到秒，区间为左闭右开。上例中 10 点到 11 点的预约冲突，11 点开始的预约可继续检查其他限制。M1 在同一房间锁下检查冲突并持久化回执。响应为 `R<Receipt>`，成功处理时 `code=200`，`data` 包含原请求的四个字段和 `outcome`。

| M1 outcome | M2 最终状态 | M1 行为 |
| --- | --- | --- |
| CONFIRMED | CONFIRMED | 同室所有座位在重叠时段从搜索结果中排除，直接预约也拒绝 |
| CONFLICT | SEAT_CONFLICT | 保留已有个人预约、整室占用和维修限制，本次不占用 |
| EXPIRED | EXPIRED | 首次处理已到开场时间，本次不占用 |

每个申请 ID 只对应一组房间和时段。释放前相同请求重放原回执，即使已经开场。释放后重放返回 `RELEASED`。变更参数重放返回 7119。传输失败、业务错误或回执不匹配时，M2 保持待确认，按 10、20、40、80、160、300 秒退避，之后每 300 秒重试。审批驳回和待审超时均发生在占用前，跳过投递。

## 申请人撤销与 M1 释放

申请人凭 Bearer 登录凭证调用 `POST /api/classroom/applications/{id}/cancel`，无需请求体。归属取自 D 返回的用户 ID。首次撤销须早于预约开始时间。

| 当前状态 | 撤销结果 |
| --- | --- |
| FIRST_REVIEW、FINAL_REVIEW | 直接进入 CANCELLED，退出审批队列 |
| AWAITING_SEAT_CONFIRMATION、CONFIRMED | 先进入 CANCELLING，收到对应的 RELEASED 回执后转为 CANCELLED |
| CANCELLING、CANCELLED | 返回已有状态，不重复生成事件 |
| REJECTED、EXPIRED、SEAT_CONFLICT | 返回 8115。非本人、申请不存在、首次撤销已到开场时间也返回此码 |

M2 对撤销中的申请调用 `POST /api/seat/internal/room-occupancies/release`，使用原占用请求的四个字段和相同认证方式。M1 在房间锁下按申请 ID 核对时段，只释放这一笔占用。先收到释放也会保留记录，旧占用请求无法重新锁座。撤销在开场前受理后，重试可跨越开场时间。审批、占用回执和撤销竞争时，旧阶段的回执无法覆盖新阶段。

## D 站内通知与操作审计

每次成功的状态变更与本地事件在同一事务提交。事件包括提交、两级审批或驳回、审批超时、占用结果、撤销受理和释放完成。申请人收到站内通知。审计记录操作人、动作、申请 ID、时间和结果状态，系统操作的操作人为空。申请用途、审批意见及登录凭证不进入消息。审计的 SUCCESS 表示状态变更成功，具体预约结果见 `detail.status`。

- M2 和支撑服务通过环境或 Nacos 配置同一 `support.internal-token`。M2 缺少配置时保留待发事件，配置生效并重启后恢复投递。
- M2 使用 `X-Platform-Internal-Token` 调用 `POST /api/support/internal/publications`。请求包含 `notification` 和 `audit`。D 将两条记录一起提交并返回 `R<String>`，data 为事件 ID。幂等键为模块 M2 和 `申请ID:目标状态`，同键不同内容返回 6412。
- 每份申请按状态变更顺序投递。超时或回执不匹配时保留待发事件并退避重试。D 故障期间审批和撤销仍可进行。
- 申请人使用 `support:notification:read` 查看 `GET /api/support/users/{userId}/notifications`。审计人员使用 `support:audit:read` 查询 `GET /api/support/audit-events?moduleCode=M2&targetId={id}`。
- 先部署含 V4 释放迁移的 M1 和含 V2 联合投递迁移的 D 支撑服务，再部署含 V3 事件迁移的 M2。旧申请从升级后的下一次状态变更开始记录事件。

## M3 维修限制

与 M3 分支 `fd13123` 约定兼容的部分为 M1 的 V2 表结构和房间锁。M3 使用独立的 `/api/seat/internal/room-availability-blocks` 与 `seat.integration-token`，按 `M3_MAINTENANCE`、工单 ID 和版本更新本工单的限制。M3 接收端实现仍在维修分支。

- 房间存在任一有效维修限制时，新的整室占用返回 CONFLICT。维修期间保留已有整室回执。
- 验收一张工单只解除该工单的限制。最后一张工单关闭后，仍须检查 M2 时段和 M1 个人预约。
- M1 的 V2 迁移与维修分支同名同内容，保留一份。V3 用于 M2 时段及回执。集成时共同核对 `ReservationService` 的搜索与写入检查，以及 `SeatError` 中共用的 7117 和 M2 使用的 7119。

## 验证

在仓库根目录执行以下命令。

```bash
bash mvnw -pl platform-seat-service/platform-seat-biz,platform-classroom-service/platform-classroom-biz,platform-support-service/platform-support-biz -am clean verify
```

`ClassroomEventTest` 与 `SupportApplicationTest` 验证事件顺序、回滚和幂等投递，`ClassroomApprovalTest` 验证权限、撤销和审批隔离，`SeatDeliveryTest` 验证回执及重试，`ReservationTest` 验证并发和维修解除后的可用性。测试使用 H2、模拟的 D 客户端和预置的维修记录。真实 D 授权、M3 工单写回以及 MySQL 并发行为留待组内联调。
