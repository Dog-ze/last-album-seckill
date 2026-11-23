# LAST · 专辑限量抢购与候补管理平台

LAST 是一个面向限量专辑发售场景的前后端分离项目，包含粉丝端、商家端和管理端。项目覆盖商家入驻、专辑及活动审核、抢购、异步建单、待支付订单、候补递补、库存恢复和异常核对流程。

抢购库存通过 Redis Lua 原子预占，RabbitMQ 负责异步建单，MySQL 保存订单、请求状态和恢复任务。请求资格校验和状态落库仍会访问数据库。

> 当前付款、退款属于业务模拟，没有接入真实支付渠道。本项目用于学习、开发和演示；已有测试结果不代表生产环境的容量或完整正确性保证。

## 功能

| 端 | 主要功能 |
| --- | --- |
| 粉丝端 | 注册登录、活动浏览、抢购与结果查询、订单支付/取消/退款、加入和退出候补、消息通知、订单客服 |
| 商家端 | 入驻申请与激活、资料重新提交、专辑草稿和曲目管理、封面上传、活动创建和发布、候补管理、订单咨询、联系平台 |
| 管理端 | 管理首页、商家审核、专辑审核、活动审核、订单与候补管理、活动维护及库存核对、异常请求核对结案、商家咨询 |

### 订单与异常处理

- 每个用户在同一活动中最多保留一笔待支付或已支付订单；订单关闭、退款后可按活动状态再次参与。
- 待支付时限固定为 **15 分钟**，超时关闭结合 RabbitMQ 延迟消息与数据库定时扫描。
- 订单取消、超时或退款后，通过持久化任务处理候补递补、资格交接及库存释放。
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
| 前端 | Vue 3、Vue Router、Pinia、Axios、Vite 8 |
| Node.js | Vite 要求 `^20.19.0` 或 `>=22.12.0`；本机开发验证使用 24.11.1 |
| 构建 | Maven Wrapper、npm；三个前端分别维护 `package-lock.json` |

以下命令以 **Windows PowerShell** 为例。先确认 `java`、`node`、`npm` 和 `mysql` 可在命令行使用。Maven Wrapper 首次运行会下载 Maven 和依赖，需要网络连接。

## 目录结构

| 路径 | 内容 |
| --- | --- |
| `LAST/src/main/java` | 后端业务、接口、安全配置、消息消费者和调度任务 |
| `LAST/src/main/resources` | 公开开发配置与生产配置 |
| `LAST/src/test` | 后端测试及测试配置 |
| `LAST/config` | 本地配置示例与说明；真实本地配置不提交 |
| `LAST/sql/last-required-schema.sql` | 唯一的数据库补充/升级 SQL |
| `frontend/fan-h5` | 粉丝端 |
| `frontend/merchant-web` | 商家端 |
| `frontend/admin-web` | 管理端 |
| `frontend/shared` | 三端复用的路由权限、会话失效及专辑介绍工具 |

下文的“仓库根目录”指同时包含 `LAST` 和 `frontend` 的目录。

## 本地启动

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

**实体自动建表不能代替这一步。** SQL 不会由应用自动执行，也不是完整空库建表文件。它会检查重复有效订单及冲突结构，不会自动删除订单、回填未知资格或修改 Redis 库存。

已有数据库升级前需先备份并停止所有写入实例。不要使用遇错继续执行的选项。更多说明见 [SQL 执行说明](LAST/sql/README.md)。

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

## 使用流程与规则

1. 管理员通过环境变量初始化账号，登录管理端。
2. 商家从商家端提交入驻申请，管理员审核通过后，申请人完成激活成为商家。
3. 商家创建专辑及曲目，提交专辑审核；通过后创建活动并提交活动审核。
4. 活动通过审核后，商家设置开售和结束时间并发布。
5. 粉丝注册登录后参与抢购，查询异步建单结果并在截止时间前模拟支付。
6. 售罄后，符合条件的用户可加入候补；原订单关闭或退款时按队列递补。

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

后端测试包含 H2 场景，部分 Redis 或真实服务集成用例需要显式启用和独立环境。普通测试通过不等于所有外部服务集成测试已执行。

例如，在安装了独立 Redis 可执行程序后，可显式运行相关隔离测试，将下列路径替换为自己的可执行文件路径：

```powershell
.\mvnw.cmd -Dtest=DuplicateRollbackRedisTest "-Dlast.test.redisExecutable=C:/path/to/redis-server.exe" test
```

该用例启动临时 Redis 进程。涉及真实服务的集成测试应使用专用测试资源。

在每个前端目录分别运行：

```powershell
npm test
npm run build
```

### 已完成的开发验证

- 前端测试与构建验证；测试数量以当前命令输出为准。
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

压测脚本目前在开发者本地仓库外，未随本仓库提供。完整后端集成测试、严格审核并发测试和长时间压力测试仍需在对应环境执行，不能将上述检查视为全量测试通过。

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
