# PlatformCloud · 校园资源服务平台后端

PlatformCloud 使用 Maven 聚合工程及 `api` / `biz` 组织方式。JDK 21，Maven 3.9+，Java 基础包为 `com.oriole.platform`。

## 模块

| 目录 | 职责 |
| --- | --- |
| `platform-common` | 跨服务稳定复用的公共代码库，不单独部署 |
| `platform-identity-service` | D 层身份与权限服务，包含 `platform-identity-api` 和 `platform-identity-biz` |
| `platform-resource-service` | D 层空间主数据服务，包含 `platform-resource-api` 和 `platform-resource-biz` |
| `platform-support-service` | D 层通知与操作审计服务，首版共用部署单元，包含 `platform-support-api` 和 `platform-support-biz` |
| `platform-seat-service` | M1 自习座位预约，包含 `platform-seat-api` 和 `platform-seat-biz` |
| `platform-classroom-service` | M2 整教室预约与审批，包含 `platform-classroom-api` 和 `platform-classroom-biz` |
| `platform-maintenance-service` | M3 物业报修工单，包含 `platform-maintenance-api` 和 `platform-maintenance-biz` |

当前根工程包含一个 common、三个 D 层服务和 M1/M2/M3 三个业务服务。D 层提供身份/RBAC、空间和座位静态主数据、通知及操作审计能力；M1 已接入座位搜索与时段预约，M2/M3 保留骨架。`platform-common` 是共享代码库，不单独运行或注册到 Nacos。

各 `*-api` 子模块维护对外 DTO 和 Feign 契约；`*-biz` 子模块维护 Controller、Service、MyBatis Mapper、Flyway 迁移和服务配置。公共协议沿用 Wisepen：`platform-common` 提供 `R`、`PageR`、`IResult`、`ResultKey`、通用错误和 Spring 异常处理；身份、资源和支撑服务各自维护领域错误枚举。

## 项目约定

`AGENTS.md` 与 `docs/agents/` 使用 PlatformCloud 项目名称，模块边界和验证命令对应当前 Maven 工程；其余编码、日志、错误码和 OpenAPI 约定沿用参考规范。文档中的框架类型与注解须在代码中实际存在后使用，不能视为已经实现。

部署及环境文档统一维护在 [Platform-Deploy](https://github.com/FDU-Campus-Resource-Service-Platform/Platform-Deploy)。`docs/agents/` 保留后端代码协作规范。

根 POM 沿用参考项目的 Spring Boot 3.2.4、Spring Cloud 2023.0.1、Spring Cloud Alibaba 2023.0.1.0 和相关依赖版本；构建插件显式指定版本，确保 Spring Boot 打包和 JUnit 5 测试可执行。

## 导入与构建

在 IDEA 中打开本目录的 `pom.xml`，作为 Maven 项目导入；Project SDK 与 Maven Runner 选择 JDK 21。

Windows：

```powershell
.\mvnw.cmd --batch-mode --no-transfer-progress clean verify
```

Linux / macOS：

```bash
bash ./mvnw --batch-mode --no-transfer-progress clean verify
```

构建后可分别启动六个运行服务。三个 D 服务启动命令为：

```text
java -jar platform-identity-service/platform-identity-biz/target/platform-identity-biz-1.0.0.jar
java -jar platform-resource-service/platform-resource-biz/target/platform-resource-biz-1.0.0.jar
java -jar platform-support-service/platform-support-biz/target/platform-support-biz-1.0.0.jar
```

三个 M 服务启动命令为：

```text
java -jar platform-seat-service/platform-seat-biz/target/platform-seat-biz-1.0.0.jar
java -jar platform-classroom-service/platform-classroom-biz/target/platform-classroom-biz-1.0.0.jar
java -jar platform-maintenance-service/platform-maintenance-biz/target/platform-maintenance-biz-1.0.0.jar
```

M1/M2/M3 默认端口为 18081、18082、18083；D 身份、资源、支撑服务默认端口为 18084、18085、18086。健康端点均为 `/actuator/health`。三个 D 服务使用 MyBatis Plus 和 Flyway；DEV 的服务连接配置由各自 Nacos Data ID 提供。API 契约和启动配置见 `*-api` / `*-biz` 模块及 [部署仓库](https://github.com/FDU-Campus-Resource-Service-Platform/Platform-Deploy)。三个 D 服务已部署在 DEV；APISIX 路由 `/api/identity/*`、`/api/resources/*`、`/api/support/*` 指向对应 Nacos 服务实例。

## 团队开始开发

1. 克隆本仓库，在 IDEA 导入根 `pom.xml`，使用 JDK 21。
2. 复制 `.env.example` 为 `.env`，只填写 Nacos 地址、用户名、密码、命名空间和 Spring profile；数据库地址、账号密码、服务调用 URL 和端口全部从 Nacos YAML 获取。
3. 安装 IDEA EnvFile 插件，使用共享 `IdentityApplication`、`ResourceApplication`、`SupportApplication` 启动项读取 `.env`。
4. 复制 `dev.properties.example` 为 `dev.properties` 并填写唯一的开发者标识；同一台电脑上的各服务使用同一标识。个人实例以 `127.0.0.1` 注册到 DEV Nacos 的 `DEVELOPER_<标识>` 服务发现 group，Feign 按服务名直接调用自己的实例。配置 YAML 仍从 `DEFAULT_GROUP` 读取，无需复制。本机联调需启动调用链依赖的服务，缺少个人实例时返回不可用，不回退服务器或其他开发者实例。DEV 网关和容器只访问无 developer 标签的公共实例。
5. 在 `feature/<任务>` 分支实现 M1/M2/M3，复用 D 层 `*-api` 契约，通过 PR 合并。当前 D 底座可供调用，M1 搜索与预约的联调方式见下文，M2/M3 仍是骨架。

DEV API 入口为 `http://113.44.243.40`，资源查询示例 `GET /api/resources/campuses`。身份登录 `POST /api/identity/login`，通知与审计使用 `/api/support/*`。初始管理员账号由管理员单独分发；公共服务数据不会在个人服务启动时重新初始化。

本机使用 `SPRING_PROFILES_ACTIVE=dev`，从 Nacos 读取 `platform-identity-service-dev.yaml`、`platform-resource-service-dev.yaml`、`platform-support-service-dev.yaml`，其中直接填写开发服公网数据库地址。容器由 Compose 设置 `prod`，读取对应 `*-prod.yaml`，数据库使用 `mysql:3306`。这里的 dev/prod 表示运行方式，三台 DEV/TEST/PROD 服务器由各自独立的 Nacos 区分。服务间使用 Feign + Nacos + Spring Cloud LoadBalancer 直连，APISIX 只承接服务器入口流量。发布后的 Nacos YAML 均为完整配置，不要求 Java 进程从 `.env` 补充业务字段。

## M1 座位搜索和预约

M1 使用 D 身份服务的 `/api/identity/me` 获取当前用户，从资源服务的 `/api/resources/seats/active` 分页读取启用的校区、楼宇、房间下的启用座位。预约记录和同一座位的事务锁由 M1 自己存储。

| 方法与路径 | 参数和结果 |
| --- | --- |
| `GET /api/seat/search` | 必填 `campusId`、`startsAt`、`endsAt`。可选 `buildingId`、`floorId`、`roomId`、`seatType`。返回 `seats` 和 `nextAfterId`。下一页将游标传入 `afterId`，直到没有游标。每次扫描 `size` 个候选座位，默认 50，最多 100。整页均被预约时也应继续按游标翻页。 |
| `POST /api/seat/reservations` | Bearer 登录，JSON 包含 `campusId`、`seatId`、`startsAt`、`endsAt`。成功返回预约 ID、用户、座位和时段。同一用户重试相同预约返回原记录，重叠占用返回业务码 7113。 |
| `GET /api/seat/reservations/mine` | Bearer 登录，只返回自己的记录，按开始时间倒序。可传 `page`（从 1 开始）与 `size`（默认 20，最多 100）。 |

时间使用北京时间，如 `2027-01-05T09:00:00`。首版接受未来的自选时段，精确到秒，前一笔的结束时间可以等于后一笔的开始时间。

联调时先更新 D 资源服务，再启动 M1。在 Nacos 的 `platform-seat-service-<profile>.yaml` 中提供 M1 专用 MySQL 库的 `spring.datasource` 配置。身份和资源服务使用已有 Feign 契约按服务名发现，不再配置 `identity.service-url` 和 `resource.service-url`。本机运行 M1 时，同时启动带相同 developer 标识的身份、资源服务。Flyway 启动时创建预约表和锁表。

## 镜像与流水线

根 `Dockerfile` 由全部 Java 服务共用。构建前先运行 Maven 测试与打包：

```bash
bash ./mvnw --batch-mode --no-transfer-progress clean verify
docker build --build-arg MODULE_NAME=platform-identity-service/platform-identity-biz -t platform-identity:local .
```

`platform-common` 打包进依赖它的服务，不单独部署。Jenkins `PlatformCloud` 任务通过 `GIT_REF` 选择应用分支，通过三个 `DEPLOY_*_SERVICE` 勾选 D 服务，通过 `DEPLOY_ENVIRONMENT` 选择只构建、部署 DEV、部署 TEST 或晋级 PROD。`PUBLISH_IMAGES=false` 仍构建本地镜像，但不推送和部署；部署 DEV/TEST 必须推送镜像。编译测试覆盖全仓，镜像只构建勾选的服务。

后端流水线定义和发布工具固定来源于管理员配置的 SCM 版本，`GIT_REF` 只决定应用代码，避免切换旧分支时恢复旧任务参数。部署仓库版本由管理员通过 `PLATFORM_DEPLOY_CONFIG_REF` 固定，日常构建页面不再提供该参数。部分发布归档仅包含所选镜像；部署端保留未选服务版本，并保存完整镜像集合及每个服务的 Git 提交。首次环境发布必须勾选全部三个 D 服务。common 修改需要同时勾选所有受影响服务，平台不自动推断依赖。

PROD 使用 TEST 当前完整部署记录，忽略服务勾选，不重新构建。发布前显示整套镜像并等待人工确认，确认后再次读取 TEST 记录核对；生产镜像及各服务源码版本必须与 TEST 一致。正式环境服务器和中间件不由后端构建任务初始化。

基础设施、应用 Compose、Nacos/APISIX、环境切换和发布/回退命令见 [Platform-Deploy](https://github.com/FDU-Campus-Resource-Service-Platform/Platform-Deploy)。仓库只提交 `.env.example` 和 `dev.properties.example`，本机真实文件保持 Git 忽略。

## IDEA 包显示

Project 面板启用 `Compact Middle Packages` / `Hide Empty Middle Packages`，让连续空包折叠为 `com.oriole.platform.seat.api` 这样的单行名称。该功能只改变显示方式，磁盘仍使用标准 Java 包目录。

如果外层目录已作为普通项目打开，请先重新加载 Maven 工程；也可以直接用本目录的 `pom.xml` 打开后端项目。

## Git 与 CI

构建产物、本地配置与缓存被忽略；`AGENTS.md`、`docs/`、Maven Wrapper 和 `.github/` 保持可提交。`.github/workflows/ci.yml` 对提交与 PR 执行全量构建测试，GitHub 分支保护仍需在远端配置。提交代码前由本人验收 AI 改动。
