# OpenClaw Connector (Java)

一个最小可运行的 Java（Spring Boot）工程，实现：
**浏览器 WebSocket → 后端 WebSocket（OpenClaw Gateway 协议）→ OpenClaw Gateway**。

用于快速验证 OpenClaw Gateway 的 WebSocket 控制/聊天链路。

## 架构概览

```mermaid
sequenceDiagram
  participant Browser as Browser (WebSocket)
  participant Backend as Java Bridge (Spring Boot)
  participant Gateway as OpenClaw Gateway

  Browser->>Backend: /ws/demo 连接 + 发送 JSON（Gateway frame）
  Backend->>Gateway: 连接 Gateway WS + 处理 connect.challenge
  Gateway-->>Backend: event connect.challenge
  Backend-->>Gateway: req connect（含 token + Ed25519 device 签名）
  Gateway-->>Backend: res {payload.type:"hello-ok", ...}
  Backend-->>Browser: bridge-status / 转发 Gateway 的 res、event（chat 流式）
  Browser->>Backend: chat.send 的 req frame
  Gateway-->>Backend: event chat（delta/final）
  Backend-->>Browser: 转发给页面展示
```

## 目录结构（关键点）

- `src/main/java/com/openclaw/connector/gateway/OpenClawGatewayClient.java`
  - 出站：使用 `java.net.http.HttpClient` 建立到 Gateway 的 WS 连接
  - 入站：解析 Gateway 的 `event` / `res`，并进行握手（`connect.challenge` → `connect` → `hello-ok`）
- `src/main/java/com/openclaw/connector/device/DeviceIdentityService.java`
  - 生成/加载 Ed25519 keypair（落盘到 `openclaw.device-state-path`）
  - 构造与签名 `connect.params.device`（v3 payload 拼接与签名内容需与 Gateway 协议一致）
- `src/main/java/com/openclaw/connector/bridge/DemoWebSocketHandler.java`
  - 入站：实现 `/ws/demo` 的浏览器 WS
  - 将浏览器发来的 Gateway frame 原样转发到后端→Gateway（仅做最小前置校验）
- `src/main/java/com/openclaw/connector/bridge/BrowserGatewayBridge.java`
  - 将 Gateway 的 `res` / `event` 广播到所有已连接的浏览器会话
- `src/main/resources/static/index.html`
  - 一个最简单的对话页面：发送 `chat.send`，接收 `event chat` 流式输出

## 对接方式（协议层）

本工程对接 OpenClaw Gateway 的 WebSocket：

- WS 为 **文本帧 JSON**
- 三种顶层帧：
  - 请求：`{ "type": "req", "id", "method", "params" }`
  - 响应：`{ "type": "res", "id", "ok", "payload" | "error" }`
  - 事件：`{ "type": "event", "event", "payload", "seq?" }`

握手流程（后端负责）：
1. 等待 Gateway 发送 `event connect.challenge`（包含 `nonce`）
2. 生成 `connect.params.device`（Ed25519 签名 v3 payload）
3. 发送 `req connect`，直到收到 `res` 且 `payload.type === "hello-ok"`

页面侧（浏览器）只需对接本工程的 `/ws/demo`：
1. 发送 Gateway frame（例如 `chat.send` 的 `req`）
2. 监听来自后端的 `event chat`（delta/final）展示对话

## 配置说明

`src/main/resources/application.yml` 主要配置：

- `openclaw.gateway-url`
  - Gateway WS 地址（如：`ws://127.0.0.1:18789/`）
- `openclaw.token`
  - 必须与 Gateway 的 `gateway.auth.token` / 环境变量 `OPENCLAW_GATEWAY_TOKEN` 一致
- `openclaw.min-protocol` / `openclaw.max-protocol`
  - 建议与 Gateway 默认 `3` 保持一致
- `openclaw.client-id`
  - 必须为 Gateway 允许的常量（例如 `webchat-ui` / `openclaw-control-ui` / `webchat` / `cli`）
- `openclaw.client-mode`
  - 必须为 Gateway 允许的 mode（例如 `webchat` / `cli` / `ui` / `backend` / `node`）
- `openclaw.role`
  - 对应 `connect.params.role`（`operator` 或 `node`）
- `openclaw.scopes`
  - operator 侧 scopes（例如 `operator.read`、`operator.write`、`operator.admin`）
- `openclaw.device-state-path`
  - Ed25519 身份的持久化路径（包含私钥，请注意权限）
- `openclaw.platform` / `openclaw.device-family`
  - 用于 v3 设备签名 payload 中的元信息；未配置时可能与 `hello-ok` 返回的策略不一致

### 常见问题

1. `1008 origin not allowed`
   - 这是 Gateway 对 WebSocket 握手 `Origin` 校验。
   - 工程默认会从 `openclaw.gateway-url` 推导 `Origin`；如仍失败需要修改 OpenClaw `gateway.controlUi.allowedOrigins` 或补充配置项 `openclaw.gateway-ws-origin`。
2. `1008 device signature invalid`
   - 通常是 `connect.params` 中声明的字段（尤其是 device 签名 v3 payload 的字段：client/platform/role/scopes/deviceFamily 等）与签名时使用的内容不一致。
   - 本工程已保证：签名 payload 使用与 `connect.params.client.platform` / `client.deviceFamily` 相同的值。

## 启动与验证

1. 启动 OpenClaw Gateway（确保端口与 `openclaw.gateway-url` 一致）
2. 启动本工程（默认端口由 `SERVER_PORT` 控制）

示例：
```bash
cd /path/to/openclaw-connector
export OPENCLAW_GATEWAY_TOKEN="$(jq -r '.gateway.auth.token' ~/.openclaw/openclaw.json)"
SERVER_PORT=8081 mvn spring-boot:run
```

3. 浏览器打开：
 - `http://localhost:8081/`

页面会把消息发送到后端 `/ws/demo`，后端再用 Gateway 协议转发到 OpenClaw Gateway。

## 安全注意

- `openclaw.device-state-path` 会落盘 **私钥**，请确保目录权限合适（建议仅本人可读写）。
- 不要把 `OPENCLAW_GATEWAY_TOKEN` / device 私钥泄露到前端或日志中。

