# 后端验证指南

在 PlatformCloud 根目录执行。下列命令适用于 Windows，其他平台将 `.\mvnw.cmd` 替换为 `bash ./mvnw`。

## 1. 常用命令

~~~powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -pl platform-bootstrap -am test "-Dtest=ClassroomWorkflowTest,SharedCapabilitiesTest" "-Dsurefire.failIfNoSpecifiedTests=false"
.\mvnw.cmd -pl platform-booking -am compile
python -B -m unittest discover -s scripts/tests -v
node --test ci/m2/integration.test.cjs
git diff --check
~~~

旧 M2 的 Python 测试需要 Linux 的 fcntl 文件锁。在 Linux 或 GitHub Actions 中运行以下命令。Windows 原生 Python 不能直接导入该模块。

~~~bash
python3 -B -m unittest discover -s ci/m2 -v
~~~

## 2. 选择范围

- 只改文档时核对 UTF-8、链接与命令。仅编译单模块无法执行放在启动模块里的集成测试。
- 改动 Java 公开契约、根 POM、配置、迁移或通用库时运行全量 `clean verify`。测试使用随机端口或无端口上下文，定时扫描默认关闭。需要验证投递时由用例显式触发。
- 需要完整 Spring 环境的新测试继承 `IsolatedDatabaseTest`。它把数据源和 Flyway 绑定到同一独立 H2 内存库。使用环境变量时仍要确认没有额外外部服务连接。
- `ClassroomWorkflowTest` 验证真实授权、审批写回、占用和释放、消息、审计及 Flyway 重复执行。`ReservationTest` 覆盖同一房间竞争。`SharedCapabilitiesTest`、`AdministrationTest` 覆盖院系、维修角色、账号保护和事务回滚。
- `MaintenanceWorkflowTest` 覆盖工单 HTTP 鉴权、改派、超时、返修、评价、座位下架与恢复以及审计失败回滚。`MaintenanceRestrictionTest` 验证版本重放、多工单和整室占用。`MaintenanceDeliveryTest` 注入临时锁冲突并检查持久化、重试和确认计数。
- `scripts/tests/test_module_boundaries.py` 检查 Maven 模块、启动入口、生产代码跨模块引用和迁移版本。旧发布清单及 `ci/m2` 离线断言只验证历史工具，不能证明新应用已经可以发布。
- 本轮测试不连接共享 TEST 或 PROD。H2 不能替代真实 MySQL 对并发锁、时区、字符集和版本升级的验证。

### 关键回归场景

- `DatabaseLifecycleTest` 在同一 H2 库上先后创建两个非 Web 上下文，检查迁移历史与测试数据，另外验证拒绝接管无历史的非空库。
- `RoomCatalogRaceTest` 用真实数据库锁重现等锁期间新增座位、停用座位及目录异常。测试中查询 H2 的阻塞会话，确保两个操作的先后顺序。
- `IdentityConcurrencyTest` 在密码计算处控制并发时序，验证重复初始化只写一次审计，账号停用后无法发出新会话。

## 3. 无法 Maven 编译时

如果本机缺少 JDK、Maven、依赖，或网络导致 Maven 无法跑通：

- 记录失败命令和关键原因。
- 不要反复尝试同类 Maven 命令。
- 不要为了跑通构建随意改 POM、仓库地址、profile 或本地配置。
- 改用静态检查。

## 4. 静态检查清单

- 读根 `pom.xml` 和相关模块 `pom.xml`，确认模块路径、依赖和 Java 版本。
- 检查新增实现是否参考了同模块相邻代码，而不是引入孤立风格。
- 检查 imports 是否存在明显缺失或冲突。
- 检查类名、方法名、字段名、枚举常量是否真实存在。
- 检查 `ServiceException` 引用的错误枚举是否真实存在。
- 检查 Controller 是否取得可信登录身份，且只传递 Service 需要的参数。
- 检查 Service 是否没有依赖 `SecurityContextHolder`。
- 检查 Resource 动作鉴权是否尽可能在 Controller 完成；Service 内权限查询或安全上下文传递是否有业务必要。
- 检查跨模块调用是否只依赖提供方的公开接口。
- 检查新增降级、catch 后返回空结果、默认值兜底是否有相邻代码先例或明确业务理由。
- 检查是否存在一次性小函数和无收益抽象，尤其是 `toXxx`、`checkXxx`、`newId`、`fetchXxxInfo`。
- 检查 Service 参数是否均被当前业务流程实际使用。
- 检查集合遍历中是否存在逐条数据库查询、远程调用或高成本序列化。
- 检查中文 Markdown 和 Java 注释是否按 UTF-8 读取后无乱码。

## 5. 文档检查

文档改动至少检查：

- `AGENTS.md` 非空。
- `docs/agents/` 下被引用的文档真实存在。
- 所有 Markdown 标题层级清晰。
- OpenAPI 指南中的 `description` 示例保留 `- 用途：` 等横线格式。
- 中文内容用 UTF-8 读取不乱码。

## 6. 汇报要求

最终说明中写清：

- 执行过的验证命令或静态检查。
- 未运行 Maven 的原因，如果没有运行。
- 发现的环境限制或残余风险。
