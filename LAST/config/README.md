# 本地连接配置

`application-local.example.yml` 是可提交到 GitHub 的示例，不包含真实密码。

`application-local.yml` 保存这台电脑的真实连接信息，已被根目录 `.gitignore` 排除。它位于源码资源目录外，不会被默认 Maven 资源打包流程放入 JAR。

## 在当前电脑启动

这次整理已经将原配置中的数据库和 RabbitMQ 密码保存在 `application-local.yml`，无需重新填写。

默认配置会尝试导入以下两个位置，因此从项目根目录 `project` 或后端目录 `project/LAST` 启动均能找到本地配置：

- `./config/application-local.yml`
- `./LAST/config/application-local.yml`

修改配置后，重新编译并重启后端。

## 其他人克隆项目后启动

1. 将本目录中的 `application-local.example.yml` 复制为 `application-local.yml`。
2. 在本地文件中填写自己的连接密码。若连接地址或账号与默认设置不同，也可以在该文件中补充覆盖。
3. 按项目数据库说明准备数据库和 SQL，再启动后端。

也可以不创建本地文件，在启动进程前设置环境变量：

```powershell
$env:LAST_DB_PASSWORD = '自己的数据库密码'
$env:LAST_RABBIT_PASSWORD = '自己的 RabbitMQ 密码'
```

默认配置还支持 `LAST_DB_URL`、`LAST_DB_USERNAME`、`LAST_RABBIT_HOST`、`LAST_RABBIT_PORT`、`LAST_RABBIT_USERNAME`。生产配置沿用 `application-prod.yml` 中的环境变量要求。

从其他工作目录启动 JAR 时，需要显式指定配置位置，例如使用 Spring Boot 的 `spring.config.additional-location`；不要将真实本地配置复制进 `src/main/resources`。

## 压测脚本

旧压测脚本曾直接读取 `src/main/resources/application.yml` 的密码文本。现在该位置是环境变量占位符，不能再将其当成真实密码传给 MySQL。

已在 `LAST/target/config-compatible-scripts` 准备三个兼容版本，优先使用 `LAST_DB_PASSWORD`，其次读取本地配置。原脚本位于项目目录之外的 `D:\black_project\LAST\scripts`，可以在 PowerShell 中执行以下命令更新：

```powershell
Copy-Item -Path 'D:\black_project\LAST\project\LAST\target\config-compatible-scripts\*.cjs' -Destination 'D:\black_project\LAST\scripts' -Force
```

兼容版本已通过语法和本地密码解析检查，本次没有重新执行抢购压测。
