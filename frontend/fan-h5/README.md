# LAST 抢购平台

用户浏览与搜索活动，参与抢购或候补，查看订单、模拟付款和消息通知。

## 本地运行

使用 Node.js 22.12 或更高版本（建议 Node.js 24 LTS）。在当前目录执行：

```shell
npm ci
npm run dev
```

打开终端输出的本地地址。运行多个前端时，Vite 会选择可用端口，以实际输出为准。

后端需要单独启动，默认地址为 `http://localhost:8080`。数据库、Redis、RabbitMQ 等后端准备步骤请查看后端项目说明。

## 接口与登录

- 页面通过 `/api` 请求后端，开发代理位于 `vite.config.js`。
- 图片通过 `/uploads` 代理到后端。
- 通知连接通过 `/ws/notifications` 接收消息，开发代理须开启 WebSocket 支持。
- 请使用对应身份登录；本目录不提供默认账号或真实凭据。

## 测试与构建

```shell
npm test
npm run build
```

构建结果在 `dist/`。部署时需要为 `/api`、`/uploads`、`/ws` 配置后端转发，并为前端路由设置入口回退；Vite 的开发代理不会包含在构建产物中。

付款功能用于项目演示，为模拟付款。
