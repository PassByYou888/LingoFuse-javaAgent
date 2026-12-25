# LingoFuse-javaAgent — Z-AgentHub 的 Java 客户端

> **Z 系开源项目导航**：本项目属于 Z 系开源生态。项目入口 [github.com/PassByYou888/Z-AgentHub](https://github.com/PassByYou888/Z-AgentHub) · 能力与下载总览 [zpascal.net](https://zpascal.net/) · 桌面工作台 [Z-Studio](https://zpascal.net/zstudio.html) · 开源主页 [GitHub @PassByYou888](https://github.com/PassByYou888) · 问题反馈 [Issues](https://github.com/PassByYou888/LingoFuse-javaAgent/issues)

> 中文版：[readme_zh.md](readme_zh.md) | English version: [readme.md](readme.md)

**LingoFuse-javaAgent 是 [Z-AgentHub](https://github.com/PassByYou888/Z-AgentHub) 的官方 Java 客户端。** 它通过统一的 LingoFuse JSON 协议连接服务端，不包含自建 Python LLM/Agent 服务。

所有智能体能力——本地/远程模型、多模态输入、结构化输出、会话、任务编排、MCP 与鉴权——统一由 Z-AgentHub 提供；本仓库提供类型化 Java 客户端、纯 Java 协议自测与互通探针。

---

<!-- z-agenthub-language-fit-start -->

## Java：让业务 Agent 穿过事务与权限边界

大企业通常不缺模型，缺的是一个能在事务里安全工作、尊重既有权限并说明自己改了什么 的 Agent。Java 本来就守着这些边界；这个客户端让 Agent 穿过边界办事，而不是绕开边界。

### 后台请求如何穿过 Java 边界

```mermaid
flowchart TB
    Request["业务请求"] --> Adapter["Java 服务适配层"]
    Adapter --> Guard["鉴权 / 事务边界"]
    Guard --> Hub["Z-AgentHub 规划与会话"]
    Hub --> Tool["选定的 Java 工具"]
    Tool --> Ledger["对账 / 报表 / 队列"]
    Ledger --> Audit["结果与审计记录"]
    Audit --> Adapter
    Adapter --> Reviewer["人工复核"]
```

### 遗留 Java 为什么让 Agent 不敢下手

- 框架重、启动慢、内存开销大，在核心系统旁再跑一套 Agent 服务成本很高。
- 注解、事务和授权规则都在现有技术栈里；绕开它们的新 Agent 通路会直接变成合规问题。
- 多年业务逻辑散落在服务和队列里，大范围生成代码比定点调用工具危险得多。

### Java 客户端和工具提供者能做什么

- 把选定的 Spring 服务、队列和对账任务暴露成 LingoFuse 工具，保留原有鉴权与事务上下文。
- 由 Z-AgentHub 规划后台任务，一次只调用一个有边界的 Java 动作，策略要求时停下来等审批。
- Agent 会话与其他 Web、桌面客户端共用同一个 Hub，运维、审计和支持看到同一份工作状态。

### 后台任务：瓶颈与 Agent 通路

| 后台任务 | 现有瓶颈 | Agent 协助路径 |
| --- | --- | --- |
| 对账 | 人工查询再贴表格 | 工具调用受控 Java 任务 |
| 审批材料 | 跨系统复制数据 | 会话保留同一套证据 |
| 故障定位 | 人工翻日志 | Agent 缩小到故障服务 |

模型循环和会话状态归 Z-AgentHub；事务、权限和企业集成归 Java。本仓库提供类型化客户端、探针与原生工具示例。

---

## 架构

```mermaid
flowchart LR
    subgraph CLIENT["Java 侧（本仓库）"]
        APP["Java 应用"]
        SDK["ZAgentHubClient<br/>src/main/java/z_agenthub"]
        PROBE["互通探针<br/>ZAgentHubProbe"]
        BIND["内置 LingoFuse 绑定<br/>src/main/java/lingofuse"]
    end
    subgraph LF["LingoFuse"]
        EP["ipc:z_agenthub"]
        NAME["ZAgentHub"]
    end
    subgraph HUB["Z-AgentHub 服务端"]
        RT["HubRuntime"]
        CAP["模型网关 / 多模态 / 会话 / 编排 / MCP"]
    end
    APP --> SDK --> BIND --> EP --> NAME --> RT
    PROBE --> SDK
    RT --> CAP
```

| 层 | 职责 |
| --- | --- |
| Z-AgentHub | 智能体主循环、模型 Provider、会话、任务编排、MCP、鉴权与审计 |
| LingoFuse | 跨语言 IPC 传输、JSON Call 与统一错误信封 |
| 内置绑定 | Java FFM 访问 LingoFuse 原生库的底层封装 |
| 本仓库 | Z-AgentHub 协议客户端与互通探针 |

---

## 统一协议

- 默认端点：`ipc:z_agenthub`
- 目标应用：`ZAgentHub`
- 传输：LingoFuse JSON Call
- 成功信封：`{"ok":true,"status":200,"data":{...}}`
- 失败信封：`{"ok":false,"status":<code>,"error":"...","data":{...}}`
- 鉴权：服务端启用鉴权时，请求 JSON 增加 `token` 字段
- 默认能力：22 个 JSON API，覆盖发现、会话、任务与编排

`service_info` 直接返回服务信息；其余业务接口返回统一信封。客户端先调用 `service_info`、`health`、`manifest`，再创建会话或提交任务。

### 客户端 API

```java
import z_agenthub.ZAgentHubClient;

public final class Demo {
    public static void main(String[] args) throws Exception {
        ZAgentHubClient.Options opts = new ZAgentHubClient.Options();
        opts.endpoint = "ipc:z_agenthub";
        opts.appName = "ZAgentHub";
        opts.timeoutMs = 10_000;
        opts.token = "";

        try (ZAgentHubClient client = new ZAgentHubClient(opts)) {
            client.connect();
            var info = client.serviceInfo();
            var session = client.createSession("java-demo", "default");

            ZAgentHubClient.ChatOptions chat = new ZAgentHubClient.ChatOptions();
            chat.sessionId = session.id;
            var reply = client.chat("总结当前任务", chat);

            System.out.println(info.path("version").asText() + " " + reply.answer);
            client.deleteSession(session.id);
        }
    }
}
```

- `connect()` / `close()`：初始化与清理 LingoFuse IPC 连接
- `callRaw(api, payload)`：通用原始调用，返回完整 JSON 对象
- `serviceInfo()` / `health()` / `manifest()` / `tools()`：能力发现
- `createSession(title, agent)`：创建会话
- `listSessions(limit)` / `getSession(id)` / `deleteSession(id)`：会话管理
- `chat(message, options)`：发送消息，返回 `taskId`、`task` 与 `answer`

全部 22 个 API 都可以通过 `callRaw` 调用；测试中可实现 `ZAgentHubClient.Transport` 注入模拟传输层。

---

## 快速开始

### 1. 启动 Z-AgentHub LingoFuse 服务端

按 [Z-AgentHub 客户端接入文档](https://github.com/PassByYou888/Z-AgentHub/blob/main/docs/CLIENT_INTEGRATION.md) 启动服务端，默认监听 `ipc:z_agenthub`。

### 2. 环境要求

- JDK 22 或更高版本（绑定使用标准 FFM API）
- `LingoFuse64.dll` / `liblingofuse.so` / `liblingofuse.dylib` 位于加载器搜索路径
- Jackson 2.17.2（Maven 自动解析；`build.ps1` 会把三个 jar 下载到 `target/libs`）

LingoFuse Java 绑定已内置于 `src/main/java/lingofuse`，本仓库不要求本机预先存在 LingoFuse 源码目录。

### 3. 构建与测试

不使用 Maven：

```powershell
.\build.ps1
```

使用 Maven：

```powershell
mvn -B package
mvn -B test-compile
```

### 4. 运行互通探针

执行 `.\build.ps1` 后：

```powershell
java --enable-native-access=ALL-UNNAMED -cp "target/classes;target/libs/*" z_agenthub.ZAgentHubProbe
```

也可以传参：

```powershell
java --enable-native-access=ALL-UNNAMED -cp "target/classes;target/libs/*" z_agenthub.ZAgentHubProbe --endpoint ipc:z_agenthub --app ZAgentHub --timeout 10000 --chat "Hello"
```

使用 `--session <id>` 可加入已有会话，`--keep-session` 保留新建会话，`--delete-session` 在退出前删除目标会话。环境变量：`Z_AGENTHUB_ENDPOINT`、`Z_AGENTHUB_APP`、`Z_AGENTHUB_TOKEN`、`Z_AGENTHUB_SESSION`。

成功时最后一行标准输出为 JSON 对象（LingoFuse 原生库可能先打印一行 `Quiet = True` 状态信息），包含 `service`、`version`、`apis_count`、`health_ok`、`tools_count`、`session_ok`、`list_contains_session`、`roundtrip`、`session_deleted` 等字段。

---

## 仓库结构

| 路径 | 说明 |
| --- | --- |
| `src/main/java/z_agenthub/ZAgentHubClient.java` | 类型化 Z-AgentHub 客户端与 LingoFuse 传输层 |
| `src/main/java/z_agenthub/ZAgentHubProbe.java` | 统一协议互通探针 |
| `src/test/java/z_agenthub/ProtocolSelfTest.java` | 纯 Java 协议自测 |
| `src/main/java/lingofuse/` | 内置 LingoFuse Java 绑定 |
| `build.ps1` | 依赖下载、编译与自测脚本 |
| `pom.xml` | Maven 构建元数据 |

---

## 跨语言互通

Pascal、C++、C#、TypeScript、Go、Rust、Java 客户端共享同一个端点、应用名与 JSON 契约：

- [LingoFuse-pasAgent](https://github.com/PassByYou888/LingoFuse-pasAgent)（Pascal v1）
- [LingoFuse-pasAgent-v3](https://github.com/PassByYou888/LingoFuse-pasAgent-v3)（Pascal v3）
- [LingoFuse-cppAgent](https://github.com/PassByYou888/LingoFuse-cppAgent)（C++）
- [LingoFuse-csharpAgent](https://github.com/PassByYou888/LingoFuse-csharpAgent)（C#）
- [LingoFuse-tsAgent](https://github.com/PassByYou888/LingoFuse-tsAgent)（TypeScript）
- [LingoFuse-goAgent](https://github.com/PassByYou888/LingoFuse-goAgent)（Go）
- [LingoFuse-rustAgent](https://github.com/PassByYou888/LingoFuse-rustAgent)（Rust）
- [LingoFuse-javaAgent](https://github.com/PassByYou888/LingoFuse-javaAgent)（Java，本仓库）

任一语言客户端创建的会话与任务都保存在同一个 Z-AgentHub 实例中，可被其他语言客户端读取或继续。

---

## 边界

- 本仓库不包含模型推理、Agent 主循环、Provider 网关、会话存储、任务编排或 MCP 服务端实现，这些由 Z-AgentHub 负责。
- 服务端能力以 `manifest` 实时响应为准。
- 内置的 `lingofuse` 包是底层 LingoFuse 绑定，本仓库在其上实现 Z-AgentHub 协议客户端。

## 许可证

MIT，见 [LICENSE](LICENSE) 与 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
