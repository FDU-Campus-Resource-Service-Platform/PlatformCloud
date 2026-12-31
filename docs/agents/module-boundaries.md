# 模块职责与团队协作

## 架构决定

采用单个 Spring Boot 应用。多人协作依靠 Maven 目录、Java 公开接口、数据所有权和测试进行拆分。M1、M2、M3、D 是任务书里的协作分工，只在文档和需要兼容的历史业务字段中出现。根工程直接聚合九个模块。

预约和整室审批竞争同一间房，维修也会改变该房间能否使用。让 Booking 持有房间锁、占用记录和最终冲突判定，可以在一个地方核对来源与时段。现阶段没有单独扩容、独立发布占用服务的需求。保留模块边界可以分工开发，同时省去开发机服务发现、跨进程鉴权和多套启动配置。代价是统一部署，数据库升级和回归测试须全组协调。

## 分工

| 分工 | 目录 | 本轮落地 | 后续归属 |
| --- | --- | --- | --- |
| D | [platform-bootstrap](../../platform-bootstrap) | 启动、装配、统一配置、Flyway、跨模块集成测试 | 维护运行入口和联调环境要求 |
| D | [platform-common](../../platform-common) | 通用返回体、异常、持久化填充和通用安全错误 | 只收稳定的公共技术能力 |
| D | [platform-identity](../../platform-identity) | 登录会话、用户、角色、权限、组织、成员关系、维修人员候选 | 维护身份和权限字典，岗位授权由管理员配置 |
| D | [platform-resource](../../platform-resource) | 校区、楼宇、楼层、房间、座位、静态启停、院系范围和特征 | 提供资源目录及静态准入，不写时段占用 |
| D | [platform-notification](../../platform-notification) | 站内信、本人收件箱、已读、联合投递去重 | 维护渠道和投递契约，邮件或微信渠道待定 |
| D | [platform-audit](../../platform-audit) | 操作审计、管理变更监听和审计筛选 | 维护审计结构、检索权限和敏感字段边界 |
| M1 | [platform-booking](../../platform-booking) | [座位搜索与预约、签到、取消、违约、提醒、历史复用、运营统计](../../platform-booking/README.md)、整室占用与释放、维修限制读写与来源追溯 | 核定开放时段和签到规则，协同工单分支联调 |
| M2 | [platform-classroom](../../platform-classroom) | 迁移已有申请、两级审批、过期处理、撤销、占用回执和通知事件 | 教室申请业务规则、页面与审批联调 |
| M3 | [platform-maintenance](../../platform-maintenance) | 主线只有模块入口，完整工单流程仍在独立分支 | 故障上报、派单、维修、超时升级、完工验收、评价，和 M1 联调维修限制 |

各负责人维护自己模块的前后端和测试。D 的基础接入不代替各组定义具体规则。分工来自本轮架构和负责范围的讨论，人员姓名、工作量确认、评审记录和全组最终认可由团队补充。

## 调用边界

- 普通业务模块拥有自己的 `api`、`service`、`web`、`repository`、`domain` 和 `error` 包，按需建立。跨模块仅使用提供方 `api` 中的 Java 接口、事件和值对象。HTTP 路径是外部契约，进程内调用直接注入接口。
- 生产代码显式声明所用模块的 Maven 依赖。不得导入其他业务模块的 Service 实现、Mapper、Entity、Controller 或错误枚举。业务模块不能依赖启动模块。
- 每个模块负责自己的表和迁移，跨域关系只保存 ID。不要在业务 SQL 中跨模块读写表。联调测试可直接检查数据库以验证事务结果。
- `platform-common` 不承载账号、房间、通知或审计等业务。`platform-bootstrap` 负责装配和验证。单模块单元测试可放回模块内，需要完整 Spring 上下文的测试集中在启动模块。
- 新契约由提供方维护，消费者提交调用场景和回归测试。API、表结构以及同一迁移版本冲突应由相关成员共同检查。合并请求通过人工评审后再合入。

### 现有主要依赖

```text
bootstrap     -> 所有模块
identity      -> common
resource      -> identity
audit         -> identity, resource
notification  -> identity, audit
booking       -> identity, resource, notification, audit
classroom     -> identity, resource, booking, notification, audit
maintenance   -> common（业务分支接入时按实际使用添加依赖）
```

所有业务模块均可使用 common。身份和资源变更通过同步事件进入审计，审计失败回滚原变更。通知可调用审计公开接口，按 `moduleCode + requestId` 联合去重。

### 三条需要共同验证的业务链路

1. **审批写回**。M2 终审通过后持久化待确认状态，调用 Booking 的 `RoomOccupancy`。M1 在同一房间锁下与个人预约、维修限制一起判定。只有匹配申请 ID、房间和时段的回执才能确认。撤销只释放该申请。审批与占用分阶段处理，已保留失败重试及乱序保护。
2. **维修写回**。M3 进入维修中时由 M1 按工单来源建立限制，验收后只解除对应来源。工单分支通过 `booking.api.MaintenanceRestriction` 传入房间、工单、版本和限制状态。多人并发和多张工单不能靠切换 `resource_rooms.status` 实现。
3. **来源追溯**。M1 负责按个人预约 ID、整室申请 ID、维修工单 ID 解释座位状态。D 保存操作记录。审计检索无法替代对实时占用状态的判断。

## 课程验收待确认项

任务书第 5 页要求演示模块 A 通过网络调用模块 B 并展示状态写回。本架构已有浏览器到后端的 HTTP 调用和进程内模块写回，核心联调用例能验证业务结果。是否符合该条“通过网络”的口径，仍需向老师确认。现有带内部令牌的兼容路径默认关闭，当前流程没有通过它们发送跨模块网络请求。
