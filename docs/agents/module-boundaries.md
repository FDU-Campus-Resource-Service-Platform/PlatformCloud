# PlatformCloud 模块边界

本文档约束 `PlatformCloud` 的模块职责、服务边界和跨服务调用方式。修改业务代码前，应先确认改动属于哪个模块，不要把其他服务的实现细节搬进当前服务。

## 1. Maven 模块形态

- 根目录 `pom.xml` 是 Maven 聚合工程，统一管理版本、依赖和插件。
- `platform-common` 是跨服务复用的 Maven 公共库，不单独部署，不承载身份、权限、空间、通知或审计等需要独立 API 和数据所有权的业务。
- 当前没有独立的 common-log 服务；身份、资源和平台支撑能力分别由 D 层服务承载。
- 各业务服务通常包含 `*-api` 与 `*-biz`：
  - `*-api` 放对外契约、DTO、Base、枚举、常量、Feign 接口和 MQ 消息类型。
  - `*-biz` 放运行时实现、Controller、Service、Mapper、Repository、Consumer、Task、配置和服务内错误枚举。
- 只有没有对外 API 契约的服务可以只有 `*-biz`，但新增跨服务调用前应先补齐清晰的 API 契约。

## 2. 服务职责

- `platform-seat-service`（M1）：自习座位搜索、预约时段、签到、违约记录和历史复用。
- `platform-classroom-service`（M2）：整教室预约的权限门槛、申请提交、多级审批（通过 / 驳回）和超时自动撤销。
- `platform-maintenance-service`（M3）：物业故障上报、派单、维修中状态、超时升级、完工验收和评价。
- `platform-identity-service`（D）：身份、角色与权限能力。
- `platform-resource-service`（D）：校区、楼宇、楼层、房间和座位等空间主数据；座位预约与可预约状态仍由 M1 管理。
- `platform-support-service`（D）：通知与操作审计首版共用一个部署服务，内部保持各自的契约和数据边界。

根工程保留一个 common、三个 D 服务和三个 M 服务。D 服务拥有其领域契约、数据库迁移和持久化；身份服务对其他服务暴露身份授权 Feign 契约。以上职责是模块边界，不表示 M1/M2/M3 的领域功能已实现。

## 3. 跨服务调用

- 跨服务调用优先使用已有 `*-api` 中的 Feign 接口、DTO、枚举和 MQ 消息类型。
- 不在当前服务复制其他服务的 Entity、Mapper、Repository 或内部 Service 实现。
- 不通过字符串拼装方式绕过现有 Feign/API 契约调用其他服务。
- 如果现有 API 契约不足，先扩展提供方的 `*-api`，再在消费方使用新契约。
- OpenAPI 文案只维护在 Controller；Feign 接口不维护独立 `@Tag` / `@Operation` 文案。
- Feign 按 Nacos 服务名发现实例，不指定 APISIX URL。公共 LoadBalancer 按进程身份隔离：有 developer 标识的本机进程只访问同标识实例，无标识的服务器进程只访问无标识实例；不在两组之间回退。个人服务以 `127.0.0.1` 注册到 `DEVELOPER_<标识>` 服务发现 group，仅支持同机联调；配置 group 仍为 `DEFAULT_GROUP`。APISIX 不转发到个人服务。

## 4. 公共能力归属

- 多个服务都会使用且边界稳定的基础类型、工具和自动配置放 `platform-common`。
- 审计事件由业务服务根据业务副作用产生，审计接口、数据和持久化由 `platform-support-service` 负责；只有确有多服务稳定复用的技术基础类型可放 `platform-common`。
- 只有某个业务域使用的常量、枚举、DTO、领域错误码留在对应服务；通用 `IResult`、`ResultKey`、错误原因类型与框架错误留在 common。
- 不要因为一个服务内部重复两三次就上升为公共能力；公共能力应有稳定跨服务需求。

## 5. Review 检查清单

- 改动是否落在正确的业务服务和 `*-api` / `*-biz` 层级。
- 是否避免了把其他服务的实现类、表结构或内部规则搬进当前服务。
- 新增跨服务能力是否通过 API 契约表达，而不是通过实现细节耦合。
- 公共能力是否确实跨服务稳定复用，而不是过早抽象。
