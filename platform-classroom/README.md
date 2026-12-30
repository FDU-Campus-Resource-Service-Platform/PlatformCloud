# M2 整教室预约联调约定

本模块负责教室申请、审批与重试。Booking 负责个人预约、整室占用和维修限制的最终冲突判定。各模块通过公开的 Java 接口协作。

## D 身份与资源

M2 用登录者的 Bearer 凭证调用 IdentityAccess.authorize，读取 `userId` 和 `permitted`。D 登记下列权限码。管理员需给三个不同的联调账号分配相应角色。权限码见 [ClassroomPermissions](src/main/java/com/oriole/platform/classroom/api/ClassroomPermissions.java)。

| 权限 | M2 入口，统一前缀为 `/api/classroom/applications` |
| --- | --- |
| `classroom:apply` | `POST` 根路径提交申请、`GET /mine` 查询本人申请、`POST /{id}/cancel` 撤销本人申请 |
| `classroom:review:first` | `GET /first-review` 和 `POST /{id}/first-review` |
| `classroom:review:final` | `GET /final-review` 和 `POST /{id}/final-review` |

即使 D 允许多个操作，申请人也不能自审，同一人不能完成两级审批。岗位名由 D 管理。M2 使用 `listRooms(floorId)` 校验房间归属及 ACTIVE 状态。M1 使用 `listSeats(roomId)` 取得完整座位清单以检查已有预约，包括后来停用的座位。

## M1 整室占用

终审通过先进入 `AWAITING_SEAT_CONFIRMATION`。M2 调用 [RoomOccupancy](../platform-booking/src/main/java/com/oriole/platform/booking/api/RoomOccupancy.java) 的 occupy 方法。整室占用投递不依赖内部令牌。

请求示例（联调时选择未来时段）

```json
{
  "applicationId": "2b748b0e-4d93-4f65-8511-6328ddf23be5",
  "roomId": 42,
  "startsAt": "2030-06-01T09:00:00",
  "endsAt": "2030-06-01T11:00:00"
}
```

时间按上海本地时间精确到秒，区间为左闭右开。上例中 10 点到 11 点的预约冲突，11 点开始的预约可继续检查其他限制。M1 在同一房间锁下检查冲突并持久化回执。本地调用返回的 Receipt 包含原请求的四个字段和 `outcome`。

| M1 outcome | M2 最终状态 | M1 行为 |
| --- | --- | --- |
| CONFIRMED | CONFIRMED | 同室所有座位在重叠时段从搜索结果中排除，直接预约也拒绝 |
| CONFLICT | SEAT_CONFLICT | 保留已有个人预约、整室占用和维修限制，本次不占用 |
| EXPIRED | EXPIRED | 首次处理已到开场时间，本次不占用 |

每个申请 ID 只对应一组房间和时段。释放前相同请求重放原回执，即使已经开场。释放后重放返回 `RELEASED`。变更参数重放返回 7119。数据访问失败、业务错误或回执不匹配时，M2 保持待确认，按 10、20、40、80、160、300 秒退避，之后每 300 秒重试。审批驳回和待审超时均发生在占用前，跳过投递。

## 申请人撤销与 M1 释放

申请人凭 Bearer 登录凭证调用 `POST /api/classroom/applications/{id}/cancel`，无需请求体。归属取自 D 返回的用户 ID。首次撤销须早于预约开始时间。

| 当前状态 | 撤销结果 |
| --- | --- |
| FIRST_REVIEW、FINAL_REVIEW | 直接进入 CANCELLED，退出审批队列 |
| AWAITING_SEAT_CONFIRMATION、CONFIRMED | 先进入 CANCELLING，收到对应的 RELEASED 回执后转为 CANCELLED |
| CANCELLING、CANCELLED | 返回已有状态，不重复生成事件 |
| REJECTED、EXPIRED、SEAT_CONFLICT | 返回 8115。非本人、申请不存在、首次撤销已到开场时间也返回此码 |

M2 对撤销中的申请调用 RoomOccupancy.release，使用原占用请求的四个字段。M1 在房间锁下按申请 ID 核对时段，只释放这一笔占用。先收到释放也会保留记录，旧占用请求无法重新锁座。撤销在开场前受理后，重试可跨越开场时间。审批、占用回执和撤销竞争时，旧阶段的回执无法覆盖新阶段。

## D 站内通知与操作审计

每次成功的状态变更与本地事件在同一事务提交。事件包括提交、两级审批或驳回、审批超时、占用结果、撤销受理和释放完成。申请人收到站内通知。审计记录操作人、动作、申请 ID、时间和结果状态，系统操作的操作人为空。申请用途、审批意见及登录凭证不进入消息。审计的 SUCCESS 表示状态变更成功，具体预约结果见 `detail.status`。

- M2 调用 NotificationPublisher.publish，参数为 Publication，含 notification 和 audit。D 将两条记录一起提交并返回事件 ID。幂等键为模块 M2 和「申请 ID + 冒号 + 目标状态」。同键不同内容返回 6412。

- 每份申请按状态变更顺序投递。超时或回执不匹配时保留待发事件并退避重试。事件发布失败时，已提交的申请变更不丢失。
- 申请人使用 `support:notification:read` 查看 `GET /api/support/users/{userId}/notifications`。审计人员使用 `support:audit:read` 查询 `GET /api/support/audit-events?moduleCode=M2&targetId={id}`。

## M3 维修限制

Booking 在房间锁内按来源、工单 ID 和版本维护 V7 的维修限制。详见[物业报修联调](../platform-maintenance/README.md)。

- 房间存在任一有效维修限制时，新的整室占用返回 CONFLICT。维修期间保留已有整室回执。
- 验收一张工单只解除该工单的限制。最后一张工单关闭后，仍须检查 M2 时段和 M1 个人预约。

## 验证

从后端根目录执行以下命令，Windows 使用 mvnw.cmd。

~~~bash
bash ./mvnw -pl platform-bootstrap -am test
~~~

- ClassroomWorkflowTest 使用三个独立账号，真实验证审批、占用、撤销、再次预约、通知和审计。
- ClassroomApprovalTest 验证权限、撤销和审批隔离，SeatDeliveryTest 验证回执及重试。
- ClassroomEventTest 与 NotificationAndAuditTest 验证事件顺序、回滚和幂等投递。
- ReservationTest 验证并发和维修解除后的可用性。MaintenanceWorkflowTest 和 MaintenanceRestrictionTest 覆盖工单实际写回以及与审批占用叠加的场景。MySQL 并发仍需联调。
