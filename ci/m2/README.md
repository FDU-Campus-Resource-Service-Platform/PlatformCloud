# M2 单体验收与历史 DEV 交付

## 当前单体的验收入口

使用 [monolith.py](monolith.py) 验证选定的单体 JAR 和页面构建产物。它在本机临时目录启动独立 MySQL、Spring Boot 和 Vite 预览，浏览器访问同源 `/api`。不需要 Docker、旧网关、Jenkins、共享测试库、管理员密码文件或未合并的维修模块。

在 Linux 或 macOS 的普通用户下准备 JDK 21、Python 3.9+、MySQL 8 的 `mysqld` 和 `mysql`、Node.js 22.12+ 或 24、pnpm 11 及 Playwright Chromium。MySQL 只需本地可执行文件。可用 `--mysql-bin /path/to/mysql/bin` 指定完整发行包的 bin 目录。使用现有 Chrome 时，可将 `PLAYWRIGHT_CHROMIUM_EXECUTABLE` 指向可执行文件。

从后端仓库根目录执行，示例中前端位于同级目录。

~~~bash
set -e
python3 -B -m unittest discover -s scripts/tests -v
python3 -B -m unittest discover -s ci/m2 -v
node --test ci/m2/integration.test.cjs
bash ./mvnw -B -ntp clean verify
(
  cd ../PlatformView
  pnpm install --frozen-lockfile
  pnpm build
  pnpm exec playwright install chromium
  pnpm test --workers=1
)
python3 -B ci/m2/monolith.py --view ../PlatformView
~~~

默认使用 `platform-bootstrap/target/platform-bootstrap-1.0.0.jar`，可通过 `--jar` 指定其他构建结果。请在构建完成后运行，使用新单体准入规则和对应前端。指定 `--report` 可更换默认的 `.local-tests/m2-monolith.json`。退出码 0 和报告中的 `passed: true` 同时满足才通过。报告含构建产物 SHA-256、迁移版本、申请编号、座位和事件核对结果。失败时先看 `stage` 和 `error`，浏览器场景还可看 `browser.failure` 和 `browser.cleanup`。不要归档临时数据库或账号文件。

| 阶段 | 验收依据 |
| --- | --- |
| 启动与数据 | 全新数据目录、回环端口、随机凭据，空库迁移到当前版本。只通过身份、组织和资源 API 建立测试对象。浏览器只接收三名业务用户的账号，审计另用只读角色。 |
| 浏览器和接口 | 复用下方 IT-01 至 IT-10，含真实超时、个人在先、占用后直接预约返回 7113、相邻时段及按申请逐条核对通知和审计。选项须匹配开放教室和本人直接归属。 |
| 准入变化 | 非成员个人与整室分别返回 7112、8112。初审后停用或移除成员，首次占用必须失败。恢复后没有残留。两申请同室同段并发终审，恰有一笔确认。 |
| 重启与释放 | 同库重启后迁移历史、申请状态和已确认占用仍在。失去院系资格后撤销，再恢复资格并核对原座位集合。 |
| 读库核对 | 核对每笔 M1 回执的申请、房间、时段和释放记录。待发事件、未释放占用及未结束个人预约均为 0。常规组共 13 笔申请、49 条通知及 49 条审计。 |
| 可选工单 | 仅在含工单实现的候选 JAR 上追加 `--with-maintenance`。创建 3 张工单，双单叠加和两种释放顺序都要验证，检查 M3 来源编号。合计 16 笔申请及各 65 条通知、审计。缺少工单表时直接失败。 |

MySQL、JAR 和前端进程均由此命令启动，结束后自动停止并清理本次临时目录。脚本不接受外部数据库或服务器 URL。测试时使用默认的定时器，通常需数分钟。JAR 启动阶段失败应先检查构建和 JDK，数据库阶段失败应检查 MySQL 可执行权限和可写临时目录。浏览器加载失败应核对前端产物、浏览器路径和 Playwright 安装。

现有后端 CI 运行模块边界检查、离线断言及 Maven 验证。全栈步骤需要两个仓库和 MySQL、浏览器，适合在统一流水线获取两个固定版本后显式执行，将 JSON 连同两个提交号归档。共享环境的部署、网关、升级和回退另行验收。本地回归不能作为已发布凭证。

## 以下为历史分服务流程

下文保留原 DEV 版本的操作和验收编号。旧 Jenkinsfile、Compose 和 release.py 指向分服务目录及镜像，单体禁止沿用该发布路径。

Jenkins 任务 `Platform-M2-DEV` 使用本目录的 Jenkinsfile。它每五分钟检查 PlatformCloud 和 PlatformView 的 `main`，任一仓库有新提交就构建这两个版本。前端仓库的默认分支不影响此选择。使用 `python3 ci/m2/job.py` 生成任务 XML，通过 Jenkins 的 createItem 导入，首次构建后生效。流水线配置更新时重新生成 XML 并更新任务。任务从 GitHub 官方 API 读取两端提交号，按提交下载并核对源码包，定时检查没有变更时跳过构建与发布。已有任务使用 Build Now 可重跑当前版本。

### 环境依赖

- 复用 DEV Jenkins 的 JDK 21、Maven Wrapper 缓存、Docker CLI、Python 3、`platform-registry` 和 `platform-dev-ssh` 凭据。仓库与基础镜像地址取自 Jenkins 的 `PLATFORM_REGISTRY` 和 `JAVA_IMAGE`。
- DEV 已通过 Platform-Deploy 初始化网络、中间件、Nacos、业务库和 APISIX 页面路由。M1、D、教室和前端已有可追溯版本。部署任务只管理 `platform-classroom-service` 和 `platform-view`，与原任务共用 DEV 发布锁。
- 本地验证命令为 `python3 -m unittest discover -s ci/m2 -v` 和 `bash mvnw -pl platform-classroom-service/platform-classroom-biz -am clean verify`。前端在 PlatformView 根目录执行 `docker build --target verified .`，包含锁文件安装、类型检查、打包和 Chromium 用例。

### 发布与回退

两端测试通过后，推送镜像并归档 `release.json`。发布机先读取容器实际镜像和源码提交，再拉取两个新摘要。先更新教室服务，健康后再更新前端，避免同时重建时交换地址。验收失败时自动恢复发布前的两个镜像并再次检查。Flyway 变更需兼容前一版。

发布和回退均核对实际镜像与提交，并从 DEV 网络读取当前前端容器地址。直接验证首页、JS、CSS 和教室图片后，使用 DEV 现有的 APISIX 管理凭据，仅在地址变化时更新 `dev-platform-view` 的单节点上游并回读。网关返回的资源类型和内容必须与容器一致，教室接口未登录应返回 HTTP 401 和业务码 1211。连续通过十轮才算成功。若在流水线外重建前端导致地址变化，请在 Jenkins 手动重跑当前版本以重新同步上游。

Jenkins 成功后归档 `deployed.json`。DEV 同时将状态保存到部署根目录的 `.runtime/dev/m2-current.json` 和 `m2-previous.json`。需要手动回退时，先核对上一个版本，在 DEV 本次构建的 `/opt/platformcloud/m2-dev/ci/releases/<构建号>-<后端提交>-<前端提交>/` 目录运行 `python3 release.py rollback`。回退共用相同的校验、互斥锁和状态记录。

### DEV 真实环境验收

GitHub 的 push / PR 运行离线断言测试。Jenkins 仅在本次完成 DEV 发布后，执行 `M2 DEV integration`，通过当前网关的真实页面和公开 API 检查业务。定时无变更不会制造测试数据。运行时持有 DEV 发布锁，核对本次 `deployed.json`、当前清单和容器实际版本。

| 编号 | 通过条件 |
|---|---|
| IT-01、IT-10 | 三个独立 Chromium 上下文登录申请、初审、终审账号，界面提交、逐级审批、确认成功，再撤销至已撤销 |
| IT-02、IT-03 | D 启用座位与 M1 原始集合一致，整室确认后原区间为空，直接预约返回 7113，右侧相邻区间不变，释放后恢复原集合 |
| IT-04、IT-06 | 各阶段分别驳回和撤销，申请退出相应队列。重复撤销不产生重复事件，驳回后撤销返回 8115 |
| IT-05 | 分别停留在初审和终审，等待真实定时任务。两笔均转为 EXPIRED、退出待办且审批返回 8113 |
| IT-07 | 三个不同身份交叉查询队列和审计。越权读写要求 HTTP 403、业务码 1231，越级审批为 8113 |
| IT-08 | 按本轮 8 个申请 ID 核对 25 条通知的接收者、顺序和内容，25 条审计的幂等键、动作、状态和顺序，拒绝漏发、重复及额外的审计详情字段 |
| IT-09 | 先在 M1 预约一个座位，再审批同区间整室申请。M2 进入 SEAT_CONFLICT，M1 原预约仍在，其他座位可用 |

#### 运行条件

1. 仅用于已初始化的 DEV，校区、楼宇、楼层均为 1，房间 2 至少有两个可用座位。使用服务器本机网关，时区为上海。请保留该联调房间。环境或原始座位集合异常会导致验收失败。
2. 在 DEV 的 PlatformView 源码目录执行 `docker build --target verified -t platformcloud/m2-dev-integration:verified .` 准备 Node 与 Chromium 运行环境，浏览器访问线上页面。前端工具链升级时同步重建此镜像。
3. 宿主机 `/opt/platformcloud/m2-dev/test-accounts.json` 为权限 600 的账号到密码映射，使用 `m2_dev_apply`、`m2_dev_first`、`m2_dev_final`。优先提供只有审计读取权限的 `m2_dev_audit`。缺少该账号时，DEV 宿主机使用现有 D 初始化身份按本轮申请号读取审计并注销。审计凭据不传给浏览器或 Jenkins。容器只通过标准输入接收三个业务测试账号。
4. 手工重跑可在当前 DEV 发布目录执行 `python3 -B integration.py`。离线校验使用 `python3 -B -m unittest discover -s ci/m2 -v` 和 `node --test ci/m2/integration.test.cjs`，不会访问 DEV。

#### 运行结果与清理

每次运行生成随机标识，测试只处理本轮有相同标识的本人申请。每轮正常新增 8 笔申请和 1 笔 10 秒的个人预约。M1 未提供个人撤销接口，流程会等待该短时段结束。通知、审计和历史记录保留，禁止手工删库。测试结束时检查申请终态，异常时尝试撤销本轮未结束申请并注销。若进程被强制终止，按对应时间和运行标识查找测试账号未结束记录，通过公开接口撤销。

报告 `integration-<构建号>.json` 保留前后端提交、运行标识、测试申请 ID、用例和检查结果。清理失败、业务不符或审计缺失会令构建失败。该阶段发生在发布之后，独立于部署脚本的网关失败回退。失败时保留已发布版本供定位，避免无变更时循环重发。
