# PlatformCloud 后端编码约定

本文档约束 Controller、Service、Mapper、注释、命名和性能规则。安全上下文和入口安全规则是硬约束，优先级高于局部代码习惯。

## 1. 分层职责

- Controller 负责 HTTP 入口、Bearer 凭证、权限校验、参数校验和 `R` / `PageR` 包装。使用 `IdentityAccess` 获取已验证身份。
- Service 负责业务流程、事务边界、业务状态约束、资源归属校验、跨模块编排和错误码抛出。
- Mapper / Repository 负责数据访问，不写业务决策，不读取安全上下文。
- Entity、DTO、Request、Response、Message 只表达数据结构，不写业务流程。

## 2. 项目风格优先级

- 新增或修改业务代码时，最优先参考同模块的相邻实现，其次参考其他模块，最后才使用通用工程习惯。
- 相邻代码存在明显历史问题时不要机械复制；偏离既有写法时，应能说明具体原因和影响范围。
- 信息组装、权限判断、ID 生成、模块调用处理等容易形成风格差异的部分，必须先搜索和阅读现有模式。
- 不为了“更通用”“更干净”或个人偏好的分层方式，引入当前业务域没有先例且收益不明确的抽象。

## 3. 安全上下文与鉴权边界

- 登录态使用 `IdentityAccess.currentUser`，带权限码的操作检查 `IdentityAccess.authorize` 返回的 `permitted` 和用户 ID。确需复核目标人员时用 `hasExplicitPermission`。
- Service 不得调用或依赖 `SecurityContextHolder`。
- Service 真实需要的当前用户 ID、身份类型、小组角色映射等上下文必须在 Controller 读取，再作为明确参数传入。
- Resource 动作权限、owner/admin、小组角色等入口级鉴权应尽可能前移到 Controller，优先参考相邻 Controller 的写法。
- 当鉴权依赖 Service 内部刚读取或刚计算出的业务状态时，可以把必要安全上下文显式传入 Service，并在业务流程中直接体现其用途。
- 不把 `groupRoles`、`operatorIdentityType` 等参数作为“完整上下文模板”到处传；是否传递取决于当前业务流程是否真实使用。
- Service 内需要权限判断时，使用参数中的用户或角色信息做业务归属、资源权限和状态约束，并确认该判断无法在 Controller 可靠完成。
- 不要把安全切面注解放到 Service 上来弥补 Controller 漏标；应修正 Controller 入口。

## 4. Controller 写法

- Controller 保持薄层，但可以承担入口级安全上下文读取、参数整理和明确的业务入口断言。
- 请求参数使用 Jakarta Validation 或 Spring Validation 做基础校验。
- 涉及状态变更时，参考 `IdentityChange`、`ResourceChange` 或 `NotificationPublisher.publish` 的调用方式，在业务事务中保留必要的审计信息。
- 不在 Controller 中吞异常；业务失败抛 `ServiceException` 或现有权限异常体系，统一异常处理器负责响应。
- 不在 Controller 中重复打印 HTTP 异常出口日志。

## 5. Service 写法

- Service 方法参数应表达业务语义，例如 `operatorUserId`、`groupRole`、`resourceId`，不要传含糊的上下文对象。
- 事务边界优先放在 Service 层；不要把事务逻辑散落在 Controller。
- 跨模块调用失败需要降级时，必须说明降级理由、影响范围和错误码或日志策略。
- 写兜底、降级、兼容分支前必须先探索现有调用链和真实失败场景，确认必要性。
- 不要为了“看起来稳”堆叠多层 null 兜底、默认值兜底或吞异常逻辑。
- 本项目偏好线性、直接、可顺序阅读的业务代码；信息组装可以在列表方法中批量查询依赖数据、构建 Map、遍历填充 response，并配少量中文注释。
- 不要把响应组装、权限判断、ID 生成、远程信息补全拆成一串一次性 private helper；短逻辑优先内联在主流程中。
- 只有真实复用、复杂度明显下降，或已有稳定本地模式时，才新增 assembler / policy / resolver 等抽象。
- 远程调用失败不默认吞掉，不默认返回空 map/list；只有相邻代码已有同类契约，或业务明确允许部分展示降级时，才 catch 并降级。

## 6. 错误与异常

- 业务失败使用 `ServiceException` 携带当前服务实现的 `IResult` 错误枚举。
- 通用认证与授权失败使用 `PermissionException` / `PermissionError`；请求格式错误使用 `CommonError`。
- 成功和业务失败使用 Wisepen 的统一 `R` 结构：整数 `code`、`domain.subject.reason` 形式的 `key`、`msg` 和 `data`。
- 不返回临时字符串错误，不编造不存在的错误枚举。
- catch 后继续抛出时默认不重复打日志；降级返回或吞掉异常时必须按日志治理文档记录原因。

## 7. 注释

- 注释语言使用中文。
- 只为复杂业务规则、状态机迁移、跨模块边界、非显然兜底、数据一致性约束添加必要注释。
- 不写“把 A 赋值给 B”这类重复代码表面的注释。
- TODO 必须说明后续要补什么，不写无责任人的空泛 TODO。

## 8. 命名与函数拆分

- 变量名必须言之有物，优先表达领域含义，例如 `operatorUserId`、`targetResourceId`、`groupRole`。
- 避免 `data`、`result1`、`temp`、`obj`、`map` 这类缺少业务语义的命名，除非作用域极小且含义显然。
- 不拆三四行且只有一两个调用者的零碎小函数。
- 拆分函数应服务于清晰命名、真实复用、复杂度下降或隔离副作用。
- 不为了追求“工具函数化”把顺序业务流程拆到难以阅读。
- 三五行、单调用点、只包一层现有 API 的 `toXxx`、`checkXxx`、`newId`、`fetchXxxInfo` 通常不要抽取；除非它表达稳定领域概念或消除真实重复。
- 不用抽函数掩盖简单语句。项目更偏好能顺序读完的业务流程。

## 9. 性能规则

- 避免 N+1 查询，尤其不要在遍历结果时逐条查数据库。
- 避免循环中远程调用、循环中对象存储访问、循环中高成本序列化或高频日志。
- 避免无界分页和不设上限的列表查询。
- 避免重复查询同一实体；在方法内部可使用局部变量或局部 Map 缓存已查结果。
- 批量场景优先批量查询、预聚合、一次性取回依赖数据，再在内存中组装。
- 如果确实需要逐条处理，必须确认数据规模、调用频率和失败影响，并在代码或说明中交代理由。

## 10. Review 检查清单

- Controller 是否按需要获取可信身份并校验操作权限。
- Service 是否完全不依赖 `SecurityContextHolder`。
- Resource 动作鉴权是否尽可能前移到 Controller；如果 Service 中保留权限判断或安全上下文参数，是否能从业务流程看出必要性。
- 实现是否参考了同模块相邻代码；与既有写法的偏离是否有明确理由。
- 变量名、方法名是否表达业务含义。
- 是否避免了无意义小函数和过度兜底。
- 是否新增了无根据的降级、catch 后返回空结果或默认值兜底。
- 是否存在 N+1 查询、循环远程调用、无界分页或重复查询。
