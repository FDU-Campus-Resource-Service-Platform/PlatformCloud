# M2 的 DEV 持续交付

Jenkins 任务 `Platform-M2-DEV` 使用本目录的 Jenkinsfile。它每五分钟检查 PlatformCloud 和 PlatformView 的 `main`，任一仓库有新提交就构建这两个版本。前端仓库的默认分支不影响此选择。使用 `python3 ci/m2/job.py` 生成任务 XML，通过 Jenkins 的 createItem 导入，首次构建后生效。流水线配置更新时重新生成 XML 并更新任务。任务从 GitHub 官方 API 读取两端提交号，按提交下载并核对源码包，定时检查没有变更时跳过构建与发布。已有任务使用 Build Now 可重跑当前版本。

## 环境依赖

- 复用 DEV Jenkins 的 JDK 21、Maven Wrapper 缓存、Docker CLI、Python 3、`platform-registry` 和 `platform-dev-ssh` 凭据。仓库与基础镜像地址取自 Jenkins 的 `PLATFORM_REGISTRY` 和 `JAVA_IMAGE`。
- DEV 已通过 Platform-Deploy 初始化网络、中间件、Nacos、业务库和 APISIX 页面路由。M1、D、教室和前端已有可追溯版本。部署任务只管理 `platform-classroom-service` 和 `platform-view`，与原任务共用 DEV 发布锁。
- 本地验证命令为 `python3 -m unittest discover -s ci/m2 -v` 和 `bash mvnw -pl platform-classroom-service/platform-classroom-biz -am clean verify`。前端在 PlatformView 根目录执行 `docker build --target verified .`，包含锁文件安装、类型检查、打包和 Chromium 用例。

## 发布与回退

两端测试通过后，推送镜像并归档 `release.json`。发布机先读取容器实际镜像和源码提交，再拉取两个新摘要。先更新教室服务，健康后再更新前端，避免同时重建时交换地址。验收失败时自动恢复发布前的两个镜像并再次检查。Flyway 变更需兼容前一版。

发布和回退均核对实际镜像与提交，并从 DEV 网络读取当前前端容器地址。直接验证首页、JS、CSS 和教室图片后，使用 DEV 现有的 APISIX 管理凭据，仅在地址变化时更新 `dev-platform-view` 的单节点上游并回读。网关返回的资源类型和内容必须与容器一致，教室接口未登录应返回 HTTP 401 和业务码 1211。连续通过十轮才算成功。若在流水线外重建前端导致地址变化，请在 Jenkins 手动重跑当前版本以重新同步上游。

Jenkins 成功后归档 `deployed.json`。DEV 同时将状态保存到部署根目录的 `.runtime/dev/m2-current.json` 和 `m2-previous.json`。需要手动回退时，先核对上一个版本，在 DEV 本次构建的 `/opt/platformcloud/m2-dev/ci/releases/<构建号>-<后端提交>-<前端提交>/` 目录运行 `python3 release.py rollback`。回退共用相同的校验、互斥锁和状态记录。
