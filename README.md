# LAST · 专辑限量抢购与候补管理平台

LAST 是一个面向限量专辑发售场景的前后端分离项目，包含粉丝端、商家端和管理端。项目覆盖商家入驻、专辑与活动审核、抢购、异步建单、候补递补、退款审核和库存异常核对。平台客服接入 DeepSeek，可查本人退款进度、催促商家审核，也支持人工接管。

抢购库存通过 Redis Lua 原子预占，RabbitMQ 负责异步建单，MySQL 保存订单、请求状态和恢复任务。请求资格校验和状态落库仍会访问数据库。

> 当前付款、退款属于业务模拟，没有接入真实支付渠道。本项目用于学习、开发和演示；已有测试结果不代表生产环境的容量或完整正确性保证。

## 功能

| 端 | 主要功能 |
| --- | --- |
| 粉丝端 | 注册登录、活动浏览、抢购与结果查询、模拟支付、取消订单、候补、申请退款与平台复核、消息通知、AI 与人工客服 |
| 商家端 | 入驻申请与激活、专辑与活动管理、候补管理、退款审核、催办提醒、订单咨询、联系平台 |
| 管理端 | 商家、专辑与活动审核，订单与候补管理，活动维护与库存核对，异常请求结案，退款复核与人工客服 |

### 退款与平台客服

- 粉丝提交退款申请后由商家审核。商家驳回时可查看原因，并在申诉期限内申请平台复核。申请满 72 小时且商家仍未处理时，粉丝可以主动申请平台介入。
- AI 客服可回答活动、订单、退款和候补问题。查询个人订单和退款时，后端按当前用户限制查询范围。
- 用户可以从对应订单进入平台客服并催促商家审核。会话关联的订单与最近查询的订单不一致时，先确认要催哪一笔。
- 用户可主动转人工。回复生成失败时，已有查询结果可作为备用回复。后台任务领取冲突时会尝试其他任务，连续处理失败的任务会转人工。

### 订单与异常处理

- 每个用户在同一活动中最多保留一笔待支付或已支付订单；订单关闭、退款后可按活动状态再次参与。
- 待支付时限固定为 **15 分钟**，超时关闭结合 RabbitMQ 延迟消息与数据库定时扫描。
- 订单取消、超时或退款后，通过持久化任务处理候补递补、资格交接及库存释放。
- 付款提醒按截止时间分批发送。单笔失败时继续处理后续订单，仍符合提醒条件的失败记录可在下轮重试。
- 抢购请求或订单后续任务结束后，后台为相关 Redis 标记设置过期时间。处理成功后记录处理时间，后续扫描跳过已处理记录。
- 不确定的资格归属或库存冲突会进入核对流程，避免直接猜测性加库存。
- 建单结果查询遇到临时网络错误会有限重试，并保留重新查询及查看订单的入口。
- 粉丝及入驻申请人的部分消息通过 WebSocket 提醒；相关页面还提供刷新机制。

## 技术栈与运行环境

| 项目 | 当前配置或要求 |
| --- | --- |
| 后端 | Java 17、Spring Boot 4.1.2、Spring Security、Spring Data JPA / Hibernate |
| 数据库 | MySQL 8.0+；部分测试使用 H2 |
| 库存与会话 | Redis |
| 消息队列 | RabbitMQ，使用 TTL 与死信机制处理延迟消息 |
| AI 客服 | DeepSeek API、平台知识库、异步回复任务与人工接管 |
| 前端 | Vue 3、Vue Router、Pinia、Axios、Vite 8 |
| Node.js | Vite 要求 `^20.19.0` 或 `>=22.12.0`；本机开发验证使用 24.11.1 |
| 构建 | Maven Wrapper、npm；三个前端分别维护 `package-lock.json` |

以下命令以 **Windows PowerShell** 为例。先确认 `java`、`node`、`npm` 和 `mysql` 可在命令行使用。Maven Wrapper 首次运行会下载 Maven 和依赖，需要网络连接。

## 目录结构

| 路径 | 内容 |
| --- | --- |
| `LAST/src/main/java` | 后端业务、接口、安全配置、消息消费者和调度任务 |
| `LAST/src/main/resources` | 公开开发配置与生产配置 |
| `LAST/src/main/resources/support-kb` | 平台客服知识库 |
| `LAST/src/test` | 后端测试及测试配置 |
| `LAST/config` | 本地配置示例与说明；真实本地配置不提交 |
| `LAST/sql/last-required-schema.sql` | 唯一的数据库补充/升级 SQL |
| `frontend/fan-h5` | 粉丝端 |
| `frontend/merchant-web` | 商家端 |
| `frontend/admin-web` | 管理端 |
| `frontend/shared` | 三端复用的路由权限、会话失效及专辑介绍工具 |
| `scripts/load-test/seckill.cjs` | 抢购并发测试脚本 |

下文的“仓库根目录”指同时包含 `LAST` 和 `frontend` 的目录。

## 本地启动

已有第一版数据库的用户可先看[从第一版升级](#从第一版升级)。

### 1. 启动依赖服务并创建数据库

准备并启动 MySQL、Redis 和 RabbitMQ。默认本地连接设置如下，可在本地配置中覆盖：

| 服务 | 默认地址 |
| --- | --- |
| MySQL | `localhost:3306`，数据库 `album_platform` |
| Redis | `localhost:6379` |
| RabbitMQ | `localhost:5672` |
| 后端 HTTP | `localhost:8080` |

新数据库可以先在 MySQL 客户端创建：

```sql
CREATE DATABASE IF NOT EXISTS album_platform CHARACTER SET utf8mb4;
```

项目不会自动创建 MySQL 数据库本身。RabbitMQ 的队列和交换机由正常启动时的应用配置声明；如果已有同名队列，需核对其参数是否一致。

### 2. 填写本地连接信息

在仓库根目录打开 PowerShell：

```powershell
if (-not (Test-Path '.\LAST\config\application-local.yml')) {
    Copy-Item '.\LAST\config\application-local.example.yml' '.\LAST\config\application-local.yml'
}
notepad '.\LAST\config\application-local.yml'
```

填写自己的数据库和 RabbitMQ 密码。已有本地配置时保留原文件，避免覆盖连接信息。

公开的 `application.yml` 不包含真实密码。`LAST/config/application-local.yml` 位于源码资源目录外、被 Git 忽略，默认 Maven 构建不会将其作为资源打包进 JAR。

默认配置会尝试导入 `./config/application-local.yml` 和 `./LAST/config/application-local.yml`，因此从后端目录或仓库根目录启动都能找到这份本地配置。

也可以在**启动后端的同一个 PowerShell 窗口**设置环境变量：

```powershell
$env:LAST_DB_PASSWORD = 'YOUR_DATABASE_PASSWORD'
$env:LAST_RABBIT_PASSWORD = 'YOUR_RABBITMQ_PASSWORD'
```

将示例占位符替换为自己的值。项目没有额外配置 `.env` 自动加载；只创建 `.env` 文件不会自动设置这些环境变量。

| 环境变量 | 用途 |
| --- | --- |
| `LAST_DB_URL` | JDBC 地址，开发环境默认连接本地 `album_platform` |
| `LAST_DB_USERNAME` | 数据库账号，开发环境默认 `root` |
| `LAST_DB_PASSWORD` | 数据库密码 |
| `LAST_RABBIT_HOST` / `LAST_RABBIT_PORT` | RabbitMQ 地址，开发环境默认 `localhost:5672` |
| `LAST_RABBIT_USERNAME` | RabbitMQ 账号，开发环境默认 `guest` |
| `LAST_RABBIT_PASSWORD` | RabbitMQ 密码 |
| `LAST_ADMIN_INITIAL_PASSWORD` | 首次创建管理员时的密码 |

**启用 AI 客服。** 在启动后端的 PowerShell 窗口设置自己的 DeepSeek 密钥。可通过 `DEEPSEEK_MODEL` 指定模型，应用默认配置为 `deepseek-flash`。

```powershell
$env:DEEPSEEK_API_KEY = 'YOUR_DEEPSEEK_API_KEY'
```

没有密钥时，可在启动前关闭 AI 自动回复，让新会话进入人工队列。

```powershell
$env:APP_DEEPSEEK_PLATFORM_REPLIES_ENABLED = 'false'
```

重新启用时将开关设置为 `true`。真实密钥留在本地环境变量中。

开发环境自定义 Redis 连接时，在本地 YAML 中补充 `spring.data.redis.host`、`port`、`password` 等属性。生产配置另外读取 `LAST_REDIS_HOST` 和 `LAST_REDIS_PASSWORD`。

详见 [本地配置说明](LAST/config/README.md)。

### 3. 首次建立基础表

**首次初始化空数据库时执行这一节；已有完整结构的开发库可以跳过基础建表。**

在仓库根目录的 PowerShell 中进入后端目录并构建：

```powershell
Set-Location '.\LAST'
.\mvnw.cmd -DskipTests package
```

这条构建命令跳过测试执行，仍会编译测试源码，不表示后端测试已全部通过。

默认开发配置为 `ddl-auto: update`。可以先启动一次后端让实体建立基础表；初始化阶段禁用消息消费、调度及管理员创建，并绑定本机临时端口：

```powershell
java -jar '.\target\LAST-0.0.1-SNAPSHOT.jar' `
    --server.address=127.0.0.1 `
    --server.port=0 `
    --spring.rabbitmq.listener.simple.auto-startup=false `
    --spring.rabbitmq.listener.direct.auto-startup=false `
    --spring.rabbitmq.dynamic=false `
    --app.scheduling.enabled=false `
    --app.seckill-cleanup.enabled=false `
    --app.order-followup.enabled=false `
    --app.admin.initial-password=
```

确认日志显示应用启动成功、没有建表错误后，按 **Ctrl+C** 停止。初始化期间不要调用业务接口。

### 4. 执行统一 SQL

基础表建立后、正常开放业务之前，执行：

```text
LAST/sql/last-required-schema.sql
```

保持后端停止。在后端目录打开 MySQL 客户端，例如：

```powershell
mysql --host=127.0.0.1 --user=root --password album_platform
```

账号与示例不同时换成自己的账号。输入密码进入客户端后执行：

```sql
SOURCE sql/last-required-schema.sql;
```

也可以用数据库管理工具打开整个文件执行，工具需要支持 `DELIMITER` 和存储过程。

成功时最后返回：

```text
LAST database supplements verified/applied successfully
```

该文件包含：

- 有效订单计算列和唯一索引，阻止同一用户在同一活动中出现多笔有效订单。
- 超时消息、交接恢复、请求恢复的三个调度索引。
- 兼容旧数据库所需的字段及超时消息任务表。
- 退款申请与审核事件表、平台客服会话与消息表、已读游标和 AI 回复任务表。
- Redis 标记清理处理时间字段和扫描索引。

**实体自动建表不能代替这一步。** SQL 不会由应用自动执行，也不是完整空库建表文件。它会检查重复有效订单及冲突结构，不会自动删除订单、回填未知资格或修改 Redis 库存。

更多说明见 [SQL 执行说明](LAST/sql/README.md)。

### 5. 正常启动后端与初始化管理员

在后端目录的 PowerShell 中设置自己的管理员初始密码，再正常启动：

```powershell
$env:LAST_ADMIN_INITIAL_PASSWORD = 'REPLACE_WITH_YOUR_ADMIN_PASSWORD'
java -jar '.\target\LAST-0.0.1-SNAPSHOT.jar'
```

- 管理员账号为 `admin`，**没有内置默认密码**。
- 必须替换上面的密码占位符。管理员密码经 BCrypt 保存，应控制在 72 个 UTF-8 字节以内。
- 该环境变量只在 `admin` 不存在且密码非空时创建账号；已有管理员不会被重置密码。
- 后续开发也可在后端目录使用 `.\mvnw.cmd spring-boot:run` 启动。

后端默认地址为 `http://localhost:8080`。可在另一个 PowerShell 窗口检查依赖健康状态：

```powershell
Invoke-RestMethod 'http://localhost:8080/actuator/health'
```

### 6. 启动三个前端

分别新开三个 PowerShell 窗口，每个窗口先进入仓库根目录，再执行对应命令。

**粉丝端：**

```powershell
Set-Location '.\frontend\fan-h5'
npm ci
npm run dev -- --port 5173 --strictPort
```

**管理端：**

```powershell
Set-Location '.\frontend\admin-web'
npm ci
npm run dev -- --port 5174 --strictPort
```

**商家端：**

```powershell
Set-Location '.\frontend\merchant-web'
npm ci
npm run dev -- --port 5175 --strictPort
```

| 端 | 访问地址 |
| --- | --- |
| 粉丝端 | `http://localhost:5173` |
| 管理端 | `http://localhost:5174` |
| 商家端 | `http://localhost:5175` |

以上端口由启动命令显式指定，三个前端的 Vite 配置本身没有固定端口。`--strictPort` 会在端口被占用时明确报错，避免自动换到其他端口。

开发代理将 `/api`、`/uploads` 转发到 `localhost:8080`；粉丝端和商家端还配置了 `/ws` 代理。首次安装后正常开发可直接运行启动命令，不必每次重新 `npm ci`。

## 从第一版升级

1. 备份第一版 MySQL 数据库。建议先在副本上执行升级，确认订单等已有数据可正常读取。
2. 停止正在写入目标数据库的后端实例、消息消费者和定时任务。
3. 连接目标数据库，按照[执行统一 SQL](#4-执行统一-sql)运行最新版 `LAST/sql/last-required-schema.sql`。等待脚本输出成功提示。执行遇错时先处理报错。
4. 使用新版代码构建并启动后端及三个前端。确认能查看已有订单，再验证退款申请、商家审核和平台客服。

旧库已有基础表时，可直接执行升级脚本。生产环境使用 `ddl-auto: validate`，数据库升级须在启动新版后端前完成。

## 使用流程与规则

1. 管理员通过环境变量初始化账号，登录管理端。
2. 商家从商家端提交入驻申请，管理员审核通过后，申请人完成激活成为商家。
3. 商家创建专辑及曲目，提交专辑审核；通过后创建活动并提交活动审核。
4. 活动通过审核后，商家设置开售和结束时间并发布。
5. 粉丝注册登录后参与抢购，查询异步建单结果并在截止时间前模拟支付。
6. 售罄后，符合条件的用户可加入候补；原订单关闭或退款时按队列递补。
7. 粉丝对符合条件的已付款订单申请退款，商家审核后执行模拟退款。符合条件时可从客服会话申请平台介入或复核。

当前业务约束：

- 每人每活动限购一件；付款时限固定 15 分钟。
- 退款仅限满足活动状态、时间及订单状态要求的已付款订单；活动结束前 5 分钟内不允许退款。
- 活动维护用于暂停新抢购及加入候补，已有订单及恢复任务仍可能继续处理。核对库存时必须结合订单和未完成任务。
- 专辑封面支持 PNG、JPEG，单文件最大 5MB，并校验实际图片内容。文件默认保存在后端工作目录的 `uploads` 下。
- 注册及商家入驻密码的字符长度限制为 6～50，同时还需满足 BCrypt 的 72 字节限制。

## 测试与验证

### 执行测试

在后端目录运行后端测试：

```powershell
.\mvnw.cmd test
```

后端套件包含 H2 测试和使用真实 Redis 的测试。相关测试会在本机空闲端口启动密码隔离的临时 Redis，结束时自动关闭。请将 `redis-server` 加入 `PATH`。Windows 上还会检查 `D:/Redis/redis/redis-server.exe`。启动失败会使相应测试失败。

也可以指定可执行文件路径：

```powershell
.\mvnw.cmd "-Dlast.test.redisExecutable=C:/path/to/redis-server.exe" test
```

在每个前端目录分别运行：

```powershell
npm test
npm run build
```

本次更新涉及的后端专项回归可单独运行：

```powershell
.\mvnw.cmd "-Dtest=PaymentReminderBatchTest,PaymentReminderServiceTest,FanPlatformAiClaimRetryTest,FanPlatformAiReplyFlowTest,TerminalMarkerExpiryScanTest,TerminalMarkerExpiryServiceTest" test
```

### 已完成的开发验证

- 三个前端共 132 项测试通过，生产构建均成功。
- 后端 31 项专项测试通过，覆盖同一截止时间的 1,500 笔订单分批提醒及失败补发、AI 任务领取与回复、Redis 标记清理重试。AI 回复流程测试使用模拟模型响应，真实 DeepSeek 连通性需单独验证。
- 新增的 Redis 标记清理字段和索引已在隔离 MySQL 8 数据库重复执行验证，旧记录保留。
- 后端主源码、测试源码编译，以及针对密码边界、状态保护、恢复任务的离线检查。
- 隔离 Redis 验证预占、补偿、资格交接、重复执行和异常输入。
- 隔离 MySQL 验证统一 SQL 的首次执行、重复执行、唯一约束、旧库兼容及冲突结构处理。
- 人工验证长密码提示、建单查询中断后的恢复、提交审核后的旧页面修改拒绝等场景。

开发阶段的同机单轮抢购记录：

| 场景 | 结果 | 一次实测的全部 HTTP 请求返回耗时 |
| --- | --- | --- |
| 100 个不同用户抢 50 件 | 50 成功、50 售罄，脚本校验通过 | 约 499ms |
| 300 个不同用户抢 50 件 | 50 成功、250 售罄，脚本校验通过 | 约 825ms |
| 500 个不同用户抢 50 件 | 50 成功、450 售罄，脚本校验通过 | 约 1525ms |
| 同一用户同时提交 20 次 | 仅一次受理成功，其余重复或冲突 | 各轮约几十毫秒 |

这些是不同开发轮次的本机记录，不是持续并发、分布式部署或生产容量承诺。计时为抢购 HTTP 响应耗时，异步订单完成和库存一致性由脚本另行校验。

仓库内的 `scripts/load-test/seckill.cjs` 可复现「多个用户抢固定库存」场景。脚本默认连接 `http://127.0.0.1:18080`。启动本地测试后端前，按上文初始化独立测试数据库和管理员，用 `LAST_DB_URL` 指向测试库，并设置 `SERVER_PORT=18080`。用 `SPRING_DATA_REDIS_DATABASE` 指定独立的 Redis 数据库（也可使用单独的 Redis 实例），用 `SPRING_RABBITMQ_VIRTUAL_HOST` 指向已为测试账号授权的 vhost。脚本会在该实例创建商家、专辑、活动、粉丝和订单，保留测试数据用于核对。

在仓库根目录运行以下 PowerShell 命令，填写该测试实例的管理员密码：

```powershell
$env:LAST_LOAD_ADMIN_PASSWORD = '填写测试实例的管理员密码'
node .\scripts\load-test\seckill.cjs 100 50
```

首次可以用 `2 1` 验证环境。脚本通过正常注册和登录接口准备粉丝账号，触发登录限流时会等待后继续，准备阶段单独于抢购计时。运行过程中会公布新建活动 ID，结果 JSON 保存在 `LAST/target/load-test/`。报告给出抢购响应耗时和通过轮询观察到的建单耗时，两组各有 P50、P95、P99 和最大值。`100 50` 的通过标准是 50 个请求被受理、50 个返回售罄、管理端有 50 笔对应的待付款订单、活动剩余库存为 0，同一账号无重复订单。其它本地端口可通过 `LAST_LOAD_BASE_URL` 指定。

完整后端集成测试、审核并发和长时间压力测试仍需在对应环境执行。

## 构建与部署说明

后端通过 Maven 生成可执行 JAR，三个前端分别构建出各自的 `dist`。`frontend/shared` 必须随源码保留，构建时会被相关前端引用。

启用生产配置时使用：

```powershell
java -jar '.\target\LAST-0.0.1-SNAPSHOT.jar' --spring.profiles.active=prod
```

生产配置要求提供数据库、RabbitMQ 和 Redis 的环境变量，具体键见 `LAST/src/main/resources/application-prod.yml`。生产模式采用 `ddl-auto: validate`，**只验证结构，不会创建或升级数据库**。

生产部署还需自行配置静态站点、前端 history 路由回退、`/api` 与 `/uploads` 的 HTTP 代理，以及需要的 `/ws` WebSocket 代理。Vite 的开发代理不会随 `dist` 自动成为生产反向代理。

从其他工作目录启动后端时，需要显式指定外部配置位置，例如设置 `spring.config.additional-location`。上传文件目录应使用稳定、可持久化的位置，可通过 `album.upload.root-dir` 配置；不要把真实凭据重新写回源码资源目录。

## 常见问题

| 现象 | 优先检查 |
| --- | --- |
| 后端无法连接 MySQL / RabbitMQ | 服务是否启动，本地配置是否填写，环境变量是否设置在启动进程中 |
| 登录不了管理端 | 是否设置初始管理员密码、`admin` 是否已创建；已有账号不会因重新设置变量而重置 |
| SQL 提示基础表不存在 | 先完成实体基础建表，再执行补充 SQL；生产 `validate` 不会建表 |
| SQL 提示重复有效订单或定义冲突 | 停止写入、核对数据与结构，按错误处理；不要绕过唯一约束 |
| 前端请求 `/api` 失败 | 后端 8080 是否可用，前端是否通过 Vite 启动及代理 |
| 待支付订单已关闭，资格还在处理中 | 检查恢复任务、消息队列及调度日志，必要时走管理员核对流程 |
| 克隆项目后看不到原有封面 | 运行时 `uploads` 不随仓库提交，需单独准备或恢复上传文件 |

## 提交范围

仓库保留源码、测试、锁文件、公开配置、本地配置示例和统一 SQL。真实本地配置、运行时上传文件、依赖目录、构建产物、日志、备份及内部检查报告通过 `.gitignore` 排除。

不需要单独启动 `frontend/shared`。它不是缓存目录，不能从前端源码中删除。

## 可选部署配置

默认单机启动沿用原来的 Redis 键名和本机通知。以下 Spring profile 可以按部署方式组合，例如 `SPRING_PROFILES_ACTIVE=prod,proxy,redis-cluster,multi-instance`。

| Profile | 启用场景 | 配置 |
| --- | --- | --- |
| `proxy` | Nginx 与后端同机，Nginx 直接面向客户端 | 将 `deploy/nginx/last-backend.conf` 合并到现有站点的 server 块。Tomcat 只监听 IPv4 回环地址，按 Nginx 覆盖写入的客户端 IP 限流。 |
| `redis-cluster` | 抢购使用 Redis Cluster | 设置 `LAST_REDIS_CLUSTER_NODES` 为逗号分隔的节点地址，生产配置继续使用 `LAST_REDIS_PASSWORD`。节点公布的地址必须能从所有应用实例访问。 |
| `multi-instance` | 多份后端之间转发实时提醒 | 所有实例使用同一 Redis 并启用此 profile，设置相同的 `LAST_NOTIFICATION_CHANNEL`。共用 Redis 的不同环境使用不同频道。 |

**已有库存切换。** 开启 `redis-cluster` 会切换库存、已购买用户集合、预扣、两类回滚及订单交接标记的键名。空环境可直接启用；已有业务数据时，先停止所有写入（包括消费者和补偿任务），按数据库中的 activityId 迁移上述键，保留类型、内容和剩余 TTL，核对库存、资格和未完成任务后再统一切换全部实例。已经接受新写入后，回退也需要同步最新数据。应用不会自动迁移或覆盖已有库存。

Nginx 示例默认转发到本机 8080。多后端时将两个 location 的目标改成实际 upstream；容器、跨主机或上游 CDN 需根据实际可信入口调整监听地址和代理配置。普通通知和客服回复先提交到数据库，再发送在线提醒。离线期间的记录由客户端重新查询。
