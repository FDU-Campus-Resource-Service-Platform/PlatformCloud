# 物业报修联调与验收

任务书第 1–2 页要求报修、派单、维修、超时升级、验收和评价。报修位置可以精确到座位，维修限制覆盖所在房间。使用 [PlatformView 报修页面](https://github.com/FDU-Campus-Resource-Service-Platform/PlatformView/pull/2) 的 `#/maintenance` 联调。

## 角色和接口

工单路径前缀为 `/api/maintenance/tickets`。所有请求使用登录会话，服务端从会话确定当前操作人。分页从 `page=1` 开始，默认 `size=20`，最大 100。账号和角色由管理员维护，V13 仅登记权限码。

| 方法与相对路径 | 操作与约束 |
| --- | --- |
| `GET /access` | 查询本人的 `report`、`dispatch`、`operate`、`accept` 四项能力。每次写入仍单独鉴权。 |
| `POST` 根路径 | `maintenance:report` 提交 `roomId`、可选 `seatId`、`title`、`description`、`urgency`。房间缺失返回 4512，座位缺失或不属于该房间返回 7661。 |
| `GET /mine` | `maintenance:report` 分页查看本人提交的工单。 |
| `GET /dispatch` | `maintenance:dispatch` 查看待派单队列，`assigned=true` 查看可改派队列。按截止时间、工单 ID 升序排列，隐藏报修人 ID、历史意见和评价。 |
| `GET /assigned` | `maintenance:operate` 查看分配给自己的未关闭工单。 |
| `GET /{id}`、`GET /{id}/events` | 当前报修人或维修人持有相应岗位权限方可查看详情和时间线，系统管理员可查。 |
| `POST /{id}/assignment` | 调度员从 `GET /api/identity/maintenance-technicians` 选人。首次传 `technicianUserId`，开工前改派还须传 `previousTechnicianUserId`。锁定工单后重新核对原维修人和目标授权。 |
| `POST /{id}/start` | 当前维修人开始维修。开工成功时，Booking 已建立整室限制。 |
| `POST /{id}/completion` | 当前维修人完工，可附 `repairNote`。通知报修人验收，继续限制预约。 |
| `POST /{id}/acceptance` | 具备 `maintenance:accept` 的原报修人传 `accepted` 以及可选 `comment`。通过后关闭，退回则继续维修。 |
| `POST /{id}/evaluation` | 原报修人凭 `maintenance:report` 对已关闭的工单评价一次。必填 `rating` 为 1 到 5 分，可附 `comment`。 |

使用报修与验收双权限账号、调度账号、显式获授维修权限的启用账号分别操作。同一人兼任系统管理员仍要满足当前工单的验收人和维修人约束。非法流转、过期改派或重复改派返回 7621，目标人员缺少维修授权返回 7642，重复评价返回 7651。改派只比较当前状态和原维修人，无法识别中途改派后又换回原人的情况。

## 状态和通知

`REPORTED → ASSIGNED → IN_PROGRESS → WAITING_ACCEPTANCE → CLOSED`。验收退回从 `WAITING_ACCEPTANCE` 回到 `IN_PROGRESS`。每次流转写入本地事件和公共审计，派单、改派、超时、完工和验收按参与角色发送站内信。通知只带工单编号和动作，详细内容由有权查看的参与人从工单读取。查看收件箱需要 `support:notification:read`。

- 时限按上海时间计算。普通工单 `NORMAL` 自上报起 24 小时，紧急工单 `URGENT` 为 4 小时。每 5 分钟扫描最多 100 条未关闭且本轮尚未升级的逾期工单，条件更新成功才增加等级、记录事件并通知报修人和已指派的维修人。
- 验收退回按原紧急程度重新计时，保留累计升级等级，清空本轮升级时间。先前的维修说明与验收意见保存在时间线中。每轮只升级一次。
- 工单、事件、审计、站内信共用事务，任一写入失败均回滚。审计可按 `moduleCode=M3` 和 `targetId` 检索，不保存故障描述、维修说明、验收意见或评价正文。

## 房间下架、恢复与追溯

M3 的 [V16 迁移](src/main/resources/db/migration/V16__maintenance_tickets.sql) 创建工单、事件与限制投递表。Booking 在 [V7](../platform-booking/src/main/resources/db/migration/V7__seat_room_availability_blocks.sql) 中保存 `source_type=M3_MAINTENANCE`，`source_id` 为工单编号，`version` 取同一数据库中的投递行自增 ID。ID 允许因回滚而跳号。M3 只调用 [MaintenanceRestriction](../platform-booking/src/main/java/com/oriole/platform/booking/api/MaintenanceRestriction.java)，不直接访问预约表。

1. 开工与下架同事务提交。Booking 先取得个人预约与整室审批共用的房间锁。若限制写入失败，工单仍为待维修，可重新开工。
2. 待验收与返修保留限制。验收通过通常在同一事务中解除本工单限制。若出现可恢复的数据库锁冲突，Booking 通过 JDBC 保存点回滚本次解除，工单可关闭并保留待重试记录。整个事务失效时验收也会回滚。
3. 默认每 30 秒扫描最多 100 条到期投递，失败后按递增间隔重试，最长 5 分钟。重放保留原版本。重复确认仅计一次，旧版本失效，跨房间或同版本不同内容返回 7118。解除记录保留版本，迟到的旧下架不会重新生效。
4. 多张工单各自限制，已有个人预约和教室占用保留。只有所有限制解除且时段、目录、院系准入均满足时才可再次预约。资源目录的静态启停状态保持不变。

## 交叉验收

在同一房间建两个座位，用同一未来时段查询 `GET /api/seat/search`。派单前后应可见两座，开工后均不可见，直接提交 `POST /api/seat/reservations` 返回 7113。先完工再退回，确认两座仍不可见。再次完工并验收，确认可用座位恢复。叠加另一工单或 M2 占用时先关闭一张工单，确认其余限制仍有效。

| 测试 | 验证重点 |
| --- | --- |
| [MaintenanceWorkflowTest](../platform-bootstrap/src/test/java/com/oriole/platform/MaintenanceWorkflowTest.java) | HTTP 鉴权、派单与改派、按轮超时、返修、验收评价、预约、通知审计、事务回滚和重复迁移 |
| [MaintenanceRestrictionTest](../platform-bootstrap/src/test/java/com/oriole/platform/MaintenanceRestrictionTest.java) | 来源版本、先解除后下架、同版本冲突、多张工单与教室占用 |
| [MaintenanceDeliveryTest](../platform-bootstrap/src/test/java/com/oriole/platform/MaintenanceDeliveryTest.java) | 注入短暂锁故障，检查真实投递记录、重试版本和确认计数 |

自动化用例使用隔离 H2 库。真实 MySQL 保存点、并发锁等待、升级回退和浏览器对接仍需在组内独立环境验证。模块写回使用进程内 Java 调用，任务书第 5 页网络调用的验收口径见[团队分工](../docs/agents/module-boundaries.md)。
