# PlatformCloud 校园资源服务平台后端

这是一个模块化单体。团队按业务模块并行开发，统一运行 [PlatformApplication](platform-bootstrap/src/main/java/com/oriole/platform/PlatformApplication.java)，共用一个 Spring 上下文、一个数据库和一套 Flyway 版本。前端仍在独立的 PlatformView 仓库。

| 从哪里开始 | 入口 |
| --- | --- |
| 认领模块、确认边界和剩余工作 | [团队分工和依赖关系](docs/agents/module-boundaries.md) |
| 在现有功能分支上继续开发 | [旧目录到新模块的迁移说明](docs/migration.md) |
| 对接权限、空间、通知和审计 | [公共能力接口](docs/shared-apis.md) |
| 复核申请、整室占用和撤销 | [教室审批联调](platform-classroom/README.md) |
| 联调报修、验收和座位下架与恢复 | [物业报修联调](platform-maintenance/README.md) |
| 验证改动 | [测试与检查](docs/agents/verification.md) |

## 先验证，再启动

使用 JDK 21 和仓库里的 Maven Wrapper。IDEA 从根 `pom.xml` 导入，Project SDK、Maven Runner 和 Importer 都选择 JDK 21。共享启动项只有 `PlatformApplication`。

在后端根目录运行以下任一命令。测试使用独立 H2 内存库，执行各模块同一套 Flyway 脚本。常规开发无需连接共享环境。

```powershell
.\mvnw.cmd -B -ntp clean verify
```

```bash
bash ./mvnw -B -ntp clean verify
```

唯一可启动的应用包是 `platform-bootstrap/target/platform-bootstrap-1.0.0.jar`。其他模块的 JAR 是编译和测试所需的库。

## 本机运行

**首次启动会执行数据库迁移。** 使用个人独立、已创建的空 MySQL 库或已按本方案初始化的库。旧的分服务库有各自的版本历史，不能直接作为应用数据源。禁止在旧库上删除历史表、开启自动基线或强行修复校验和。

| 环境变量 | 用途 |
| --- | --- |
| `SPRING_DATASOURCE_URL` | 指向上述独立库的 JDBC URL，例如 `jdbc:mysql://127.0.0.1:3306/campus_local?serverTimezone=Asia/Shanghai` |
| `SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD` | 使用本机独立账号，具备建表、索引和读写权限 |
| `IDENTITY_BOOTSTRAP_USERNAME` | 首位管理员账号，默认 `admin` |
| `IDENTITY_BOOTSTRAP_PASSWORD`、`IDENTITY_BOOTSTRAP_TOKEN` | 初始化时分别提供管理员初始密码和一次性令牌，默认均为空，空值会拒绝初始化 |
| `SERVER_PORT` | HTTP 端口，默认 `8080` |

仅在本地进程环境或 IDE 私人配置中提供凭据。新入口不会自动读取旧 `.env`、`dev.properties` 或各微服务的 Nacos 配置。日常联调无需配置 Feign、服务注册、内部令牌或开发者路由。

```bash
java -jar platform-bootstrap/target/platform-bootstrap-1.0.0.jar
```

1. 用 `GET /actuator/health` 检查应用是否就绪。
2. 空库首次使用时，向 `POST /api/identity/bootstrap` 发送 `X-Bootstrap-Token` 请求头。初始化仅允许一次。随后从启动配置移除两个初始化密钥。
3. 通过 `POST /api/identity/login` 提交 `username` 和 `password`。后续请求带 `Authorization: Bearer <accessToken>`。管理员建立账号、角色、授权和空间层级。联调至少使用申请人、初审人、终审人三个独立账号。
4. 本地前端通过 `API_PROXY_TARGET=http://127.0.0.1:8080` 代理 `/api`。前端仍按 `code`、`key`、`msg`、`data` 解析响应，业务失败可使用 HTTP 200。

## 构建和发布边界

本地镜像使用 `docker build -t platform:local .`。构建上下文只包含单应用包。旧 Jenkinsfile、发布清单脚本和 Platform-Deploy 仍按旧服务选择镜像，当前不可用于发布单体。旧 `ci/m2` 仅保留离线断言。启用发布前的迁移事项见 [交接清单](docs/migration.md#发布前的交接清单)。

维护旧版本时可查阅[迁移前主线的 README](https://github.com/FDU-Campus-Resource-Service-Platform/PlatformCloud/blob/92536be38d266a1c20ce65a64ee20adc27e4787a/README.md)。
