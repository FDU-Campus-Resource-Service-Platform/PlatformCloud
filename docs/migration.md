# 从分服务目录迁移到单应用

本轮核对基线为 PlatformCloud `92536be`、PlatformView `f498dfc`、Platform-Deploy `50e8f6c`。迁移对象是后端主线已有实现。后端发布和部署仓库没有做线上切换。

## 已迁移的代码

以前各 `*-api/src/main/java` 与 `*-biz/src/main/java` 按包合到新模块的 `src/main/java` 下。Java 根包为 `com.oriole.platform`。本地调用直接传参、接收模型或集合。去掉旧 Feign 代理的内部令牌参数、`R.data()` 解包和 HTTP 层的异常类型。对外 Controller 继续维护原路径和响应。

| 旧目录或类型 | 新位置 | 协作注意事项 |
| --- | --- | --- |
| `platform-identity-service`、`IdentityAuthorizationClient` | `platform-identity` 的 `identity.api.IdentityAccess` | 传完整 Bearer 请求头。目标人员资格用 `hasExplicitPermission` |
| `platform-resource-service`、`ResourceCatalogClient` | `platform-resource` 的 `resource.api.ResourceCatalog` | `getRoom` 返回房间，`listSeats` 返回完整目录，`activeSeats` 按成员范围取候选 |
| `platform-support-service`、`SupportClient` | `platform-notification` 的 `NotificationPublisher` 和 `platform-audit` 的 `AuditTrail` | DTO 分为 `NotificationModels`、`AuditModels`。`/api/support` 及历史表名保留 |
| `platform-seat-service`、`RoomOccupancyClient` | `platform-booking` 的 `booking.api.RoomOccupancy` | Java 包由 `seat` 调整为 `booking`，前端仍走 `/api/seat`。保留房间锁、申请回执和释放记录 |
| `platform-classroom-service` | `platform-classroom` | 保留审批、超时、重试、按顺序投递事件和撤销语义。见 [审批联调说明](../platform-classroom/README.md) |
| `platform-maintenance-service` | `platform-maintenance` | 主线仅有启动骨架，完整工单分支的接入步骤见下文 |
| 各服务独立的 `*Application` 和配置 | `platform-bootstrap` | 在本地导入根 POM，只启动 `com.oriole.platform.PlatformApplication` |
| 原业务回归测试 | [启动模块的集成测试](../platform-bootstrap/src/test/java/com/oriole/platform) | 保留业务场景，合并重复健康检查，移除已退役的 Feign 与服务发现测试 |

## 继续已有分支

1. 核对自己分支相对主线新增的业务文件。按上表移动 Java 包、Mapper、DTO 和自有 SQL。不要用旧分支覆盖已迁移的目录。组员负责解决其分支冲突和评审。
2. 仅向本模块的 `pom.xml` 加入直接使用的模块依赖。新 Mapper 标注 `@Mapper`。不要恢复独立启动类、Feign 客户端、Nacos 配置、服务端口或测试用 `schema.sql`。
3. 在实现模块保留单元测试。完整 Spring 测试可放在 `platform-bootstrap/src/test/java/com/oriole/platform/<业务包>/`，继承 `IsolatedDatabaseTest`。迁移后先跑相关用例，再按 [验证指南](agents/verification.md) 全量验证。

### 维修分支交接

[后端 PR #6](https://github.com/FDU-Campus-Resource-Service-Platform/PlatformCloud/pull/6) 在本轮核对时仍未合并，参考版本为 `890955e`。没有将该分支的工单实现或冲突直接合入本次改动。

| 负责人 | 接入动作 |
| --- | --- |
| M3 | 迁移 `MaintenanceModels`、工单实体、Mapper、Service、定时任务和 Controller 到 `platform-maintenance`，按需补全依赖。旧 `V1__maintenance_tickets.sql` 改用全组尚未占用的版本。 |
| M3 | 派单页使用 `GET /api/identity/maintenance-technicians`。写入前用 `IdentityAccess.hasExplicitPermission(id, "maintenance:operate")` 复核维修人。房间与座位通过 `ResourceCatalog` 核对。 |
| M1、M3 | 使用 `booking.api.MaintenanceRestriction` 写入工单限制。M3 负责调用和重试，Booking 按工单、房间和版本防止乱序覆盖。 |
| M1 | 已有 `seat_room_availability_blocks` 与房间锁。不要重复建表或替换主线的 `ReservationService`。合并时保留整室占用、释放回执、个人预约和院系准入回归用例。 |
| D | 已提供房间详情、维修人查询、实际权限校验及维修权限码。原分支的权限初始化和 D 层补丁无需整套带回。 |

## 数据库迁移顺序

所有业务模块分别持有自己的 `src/main/resources/db/migration`。Flyway 在统一启动时扫描所有模块，使用一份历史表。当前编号如下。

| 版本 | 所属模块 | 内容 |
| --- | --- | --- |
| V1、V13、V14 | identity | 基础 RBAC、教室和维修权限、组织和成员 |
| V2、V15 | resource | 空间与座位目录、房间组织归属 |
| V3、V5 | notification | 通知、联合投递去重 |
| V4 | audit | 操作记录，详情以 JSON 文本保存 |
| V6–V9 | booking | 个人预约、房间限制、整室占用、整室释放 |
| V10–V12 | classroom | 申请、占用投递、事件 |
| V17 | booking | 预约签到与释放、提醒时间、用户锁，详见[座位升级说明](../platform-booking/README.md) |

维修候选分支使用 V16。合并联调时使用独立空库按版本顺序迁移，避免在已经执行 V17 的库上补跑低版本脚本。

新脚本使用全组唯一的 `V<整数>__<说明>.sql`。提交评审前核对所有分支的版本。已执行的迁移保持不变，后续变化追加新版本。

**这是新库基线，没有搬运旧库数据。** 若需保留既有数据，应先备份、核对表结构和历史版本，在独立库验证 ID 映射、关联完整性、去重记录、行数和回退方案。测试只覆盖 H2 的 MySQL 兼容模式，真实 MySQL 锁行为和升级仍要独立验证。

## 发布前的交接清单

- 当前根 Dockerfile 默认只复制启动包。旧 Jenkinsfile 仍显式传入旧 `MODULE_NAME`，构建会因旧路径不存在而停止，避免把同一单体误发成多个服务。
- 需要把后端 Jenkins 构建选择、镜像名、镜像摘要和发布清单改为一个应用。部署仓库相应调整 Compose、数据库与外部配置、网关路由、健康检查、发布和回退流程。
- 原有三套 D 服务的 Nacos 配置、开发者路由和环境示例只对应历史流程。当前入口使用 Spring Boot 外部配置。上线前需确定单应用的环境配置来源和数据库地址。
- 在独立测试环境验证一次升级、一次回退、审批写回和维修写回。确认任务书第 5 页的网络调用演示方式。
