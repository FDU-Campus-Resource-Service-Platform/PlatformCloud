# 自习座位联调

PlatformView 登录后打开「自习座位」或 `#/seat`。准备一个启用的校区、楼宇、房间及座位。限定院系的房间只认直接成员。所有时间使用上海本地时间，精确到秒，预约区间左闭右开。

## 从搜索到签到

1. 用 `GET /api/seat/rules` 查看规则。用 `GET /api/seat/search` 传入 `campusId`、`startsAt`、`endsAt`，可选楼宇、楼层、房间、类型和特征。游标针对候选座位，当前页为空且有 `nextAfterId` 时继续查询。
2. 登录后向 `POST /api/seat/reservations` 提交 `campusId`、`seatId` 和同一对起止时间。服务端复核资源准入、维修和整室占用。重复提交同一有效预约返回原记录。房间锁协调 M2、M3，用户锁防止一个人在不同房间同时约座。
3. `GET /api/seat/reservations/mine?page=1&size=10` 返回本人记录和位置。加 `violationsOnly=true` 只看违约。「再约一次」预填原座位、次日同一时间和原时长，确认时按新预约校验。
4. 在开始前用 `POST /api/seat/reservations/{id}/cancel` 取消未签到预约，或在签到窗口内用 `POST /api/seat/reservations/{id}/check-in` 签到。两项操作只允许本人执行，重复操作返回原结果。签到后占用持续到结束。
5. 未签到的预约在到期扫描时释放。若此时座位、房间或院系资格不可用，记为 `EXCUSED`，否则记为 `NO_SHOW`。提醒、违约和免违约通过站内信与审计联合投递。收件箱需要 `support:notification:read`。

## 规则配置

Spring Boot 使用 `booking.` 前缀，下表为默认值。开放时段适用于个人预约，签到起止时间按创建预约时的规则保存。

| 配置 | 默认值 | 含义 |
| --- | --- | --- |
| `open-hour`、`close-hour` | 0、24 | 全天开放。缩短后须在开始当天的开放时间内完成 |
| `advance-days`、`max-minutes` | 0、0 | 可提前的天数和单次最长分钟数，0 表示不限 |
| `check-in-early-minutes`、`grace-minutes` | 15、15 | 提前 15 分钟可签到，开始后 15 分钟或预约结束时截止，取较早者，截止时刻不含在内 |
| `reminder-minutes` | 15 | 开始前进入提醒窗口，0 表示关闭 |
| `scan-ms` | 30000 | 两轮扫描间隔，每轮最多处理 100 条，实际通知和释放时间取决于扫描进度 |

## 统计与追溯

两项接口均要求 `support:audit:read`。普通账号只能查本人记录和公开空座。

- `GET /api/seat/statistics?date=2030-05-01` 按预约开始日统计总数、已签到、违约、取消及免违约数。总数含待签到和旧记录。
- `GET /api/seat/sources` 传 `seatId`、`startsAt`、`endsAt` 和从 1 开始的 `page`。每页最多 100 条，返回区间内未释放的个人预约 ID、整室申请 ID 和当前有效的维修工单 ID。维修限制没有预定结束时间。已解除的限制和已取消的预约不参与实时判定。

## 迁移与验证

V17 扩展 `seat_reservations` 并新增 `seat_user_locks`。迁移前记录为 `LEGACY`，保留原占用，可在开始前取消，免签到和违约。维修分支占用 V16，两个分支联合部署时使用独立空库，或先完成 V16 再执行 V17。仅部署本分支不包含维修工单页面或工单服务。

在后端根目录用 JDK 21 运行 `bash ./mvnw -B -ntp verify`。重点用例在 `SeatWorkflowTest` 和 `ReservationTest`。手动验收可预约 5 分钟后开始的时段，等收到提醒后签到，再用另一账号检查同座位同一时段不可约。
