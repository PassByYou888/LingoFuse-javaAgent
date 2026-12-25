# LingoFuse-javaAgent — Java Client for Z-AgentHub

> **Z-series open-source navigation**: this project is part of the Z-series open-source ecosystem. Project entry [github.com/PassByYou888/Z-AgentHub](https://github.com/PassByYou888/Z-AgentHub) · Capability and download overview [zpascal.net](https://zpascal.net/) · Desktop workbench [Z-Studio](https://zpascal.net/zstudio.html) · GitHub [@PassByYou888](https://github.com/PassByYou888) · Feedback [Issues](https://github.com/PassByYou888/LingoFuse-javaAgent/issues)

> Chinese version: [readme_zh.md](readme_zh.md) | English version: [readme.md](readme.md)

**Official Java client for [Z-AgentHub](https://github.com/PassByYou888/Z-AgentHub).** It connects to the unified LingoFuse JSON protocol and does not contain a self-hosted Python LLM or agent service.

All agent capabilities — local or remote models, multimodal input, structured output, sessions, task orchestration, MCP and authentication — are provided by Z-AgentHub. This repository supplies the typed Java client, a plain-Java protocol self-test and an interoperability probe.

---

<!-- z-agenthub-language-fit-start -->

## Java: business Agents that can cross transaction and permission boundaries

Large enterprises rarely lack a model. They lack an Agent that can safely work inside a transaction, respect existing permissions and report what it changed. Java already holds those boundaries; this client lets an Agent work through them rather than around them.

### A back-office request through Java boundaries

```mermaid
flowchart TB
    Request["Business request"] --> Adapter["Java service adapter"]
    Adapter --> Guard["Auth / transaction boundary"]
    Guard --> Hub["Z-AgentHub planning and session"]
    Hub --> Tool["Selected Java tool"]
    Tool --> Ledger["Reconciliation / report / queue"]
    Ledger --> Audit["Result and audit record"]
    Audit --> Adapter
    Adapter --> Reviewer["Human reviewer"]
```

### Why legacy Java makes Agents hesitate

- Heavy frameworks, slow startup and memory overhead make throwaway Agent services expensive to run beside core systems.
- Annotations, transactions and authorization rules live in the existing stack; a new Agent path that bypasses them is a compliance problem.
- Years of business logic are spread across services and queues, so broad code generation is riskier than targeted tool calls.

### What a Java client and tool provider can do

- Expose selected Spring services, queues and reconciliation jobs as LingoFuse tools with the existing auth and transaction context intact.
- Let Z-AgentHub plan a back-office task, call one bounded Java action at a time and pause for approval where policy requires it.
- Keep the Agent session in the same Hub used by web and desktop clients, so operations, audit and support see one version of the work.

### Back-office job: bottleneck and Agent-assisted path

| Back-office job | Current bottleneck | Agent-assisted path |
| --- | --- | --- |
| Reconciliation | Manual query and spreadsheet | Tool calls bounded Java job |
| Approval packet | Copy data across systems | Session keeps one evidence set |
| Failure triage | Search logs by hand | Agent narrows the failing service |

Z-AgentHub runs the model loop and session state; Java keeps transactions, permissions and enterprise integration. This repository supplies the typed client, probe and native tool examples.

---

## Architecture

```mermaid
flowchart LR
    subgraph CLIENT["Java side (this repository)"]
        APP["Java application"]
        SDK["ZAgentHubClient<br/>src/main/java/z_agenthub"]
        PROBE["Interoperability probe<br/>ZAgentHubProbe"]
        BIND["Vendored LingoFuse binding<br/>src/main/java/lingofuse"]
    end
    subgraph LF["LingoFuse"]
        EP["ipc:z_agenthub"]
        NAME["ZAgentHub"]
    end
    subgraph HUB["Z-AgentHub server"]
        RT["HubRuntime"]
        CAP["Model gateway / multimodal / sessions / orchestration / MCP"]
    end
    APP --> SDK --> BIND --> EP --> NAME --> RT
    PROBE --> SDK
    RT --> CAP
```

| Layer | Responsibility |
| --- | --- |
| Z-AgentHub | Agent loop, models, sessions, tasks, MCP, auth |
| LingoFuse | IPC transport, JSON Call and error envelope |
| Vendored binding | Low-level Java FFM binding access |
| This repository | Z-AgentHub protocol client and probe |

---

## Unified protocol

- Default endpoint: `ipc:z_agenthub`
- Target application: `ZAgentHub`
- Transport: LingoFuse JSON Call
- Success envelope: `{"ok":true,"status":200,"data":{...}}`
- Error envelope: `{"ok":false,"status":<code>,"error":"...","data":{...}}`
- Authentication: add a `token` field when the server enables auth
- Capabilities: 22 JSON APIs for discovery, sessions, tasks and orchestration

`service_info` returns service information directly; every other business API uses the envelope. The client calls `service_info`, `health` and `manifest` first, then creates a session or submits tasks.

### Client API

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
            var reply = client.chat("Summarize the current task", chat);

            System.out.println(info.path("version").asText() + " " + reply.answer);
            client.deleteSession(session.id);
        }
    }
}
```

Methods:

- `connect()` / `close()`: manage the LingoFuse IPC connection
- `callRaw(api, payload)`: generic raw call returning the full JSON object
- `serviceInfo()` / `health()` / `manifest()` / `tools()`: discovery
- `createSession(title, agent)`: create a session
- `listSessions(limit)` / `getSession(id)` / `deleteSession(id)`: sessions
- `chat(message, options)`: send a message, return task id, task and answer

Any of the 22 APIs can be called through `callRaw`. Implement `ZAgentHubClient.Transport` to inject a mock transport in tests.

---

## Quick start

### 1. Start the Z-AgentHub LingoFuse server

Follow the [Z-AgentHub client integration guide](https://github.com/PassByYou888/Z-AgentHub/blob/main/docs/CLIENT_INTEGRATION.md) and start the server on `ipc:z_agenthub`.

### 2. Requirements

- JDK 22 or later (the binding uses the standard FFM API)
- `LingoFuse64.dll` / `liblingofuse.so` / `liblingofuse.dylib` on the loader search path
- Jackson 2.17.2 (Maven resolves it; `build.ps1` downloads the three jars into `target/libs`)

The LingoFuse Java binding is vendored under `src/main/java/lingofuse`, so this repository does not require a local LingoFuse checkout.

### 3. Build and test

Without Maven:

```powershell
.\build.ps1
```

With Maven:

```powershell
mvn -B package
mvn -B test-compile
```

### 4. Run the interoperability probe

After `.\build.ps1`:

```powershell
java --enable-native-access=ALL-UNNAMED -cp "target/classes;target/libs/*" z_agenthub.ZAgentHubProbe
```

Or pass arguments:

```powershell
java --enable-native-access=ALL-UNNAMED -cp "target/classes;target/libs/*" z_agenthub.ZAgentHubProbe --endpoint ipc:z_agenthub --app ZAgentHub --timeout 10000 --chat "Hello"
```

Use `--session <id>` to join an existing session, `--keep-session` to keep a created session, and `--delete-session` to delete the target session before exit. Environment variables: `Z_AGENTHUB_ENDPOINT`, `Z_AGENTHUB_APP`, `Z_AGENTHUB_TOKEN`, `Z_AGENTHUB_SESSION`.

Successful output puts one JSON object on the final stdout line (the LingoFuse native library may print a `Quiet = True` status line before it). The object contains `service`, `version`, `apis_count`, `health_ok`, `tools_count`, `session_ok`, `list_contains_session`, `roundtrip` and `session_deleted`.

---

## Repository layout

| Path | Description |
| --- | --- |
| `src/main/java/z_agenthub/ZAgentHubClient.java` | Typed Z-AgentHub client and transport |
| `src/main/java/z_agenthub/ZAgentHubProbe.java` | Unified-protocol probe |
| `src/test/java/z_agenthub/ProtocolSelfTest.java` | Plain-Java protocol self-test |
| `src/main/java/lingofuse/` | Vendored LingoFuse Java binding |
| `build.ps1` | Download, compile and self-test script |
| `pom.xml` | Maven build metadata |

---

## Cross-language interoperability

The Pascal, C++, C#, TypeScript, Go, Rust and Java clients share the same endpoint, application name and JSON contract:

- [LingoFuse-pasAgent](https://github.com/PassByYou888/LingoFuse-pasAgent) (Pascal v1)
- [LingoFuse-pasAgent-v3](https://github.com/PassByYou888/LingoFuse-pasAgent-v3) (Pascal v3)
- [LingoFuse-cppAgent](https://github.com/PassByYou888/LingoFuse-cppAgent) (C++)
- [LingoFuse-csharpAgent](https://github.com/PassByYou888/LingoFuse-csharpAgent) (C#)
- [LingoFuse-tsAgent](https://github.com/PassByYou888/LingoFuse-tsAgent) (TypeScript)
- [LingoFuse-goAgent](https://github.com/PassByYou888/LingoFuse-goAgent) (Go)
- [LingoFuse-rustAgent](https://github.com/PassByYou888/LingoFuse-rustAgent) (Rust)
- [LingoFuse-javaAgent](https://github.com/PassByYou888/LingoFuse-javaAgent) (Java, this repository)

Sessions and tasks created by one language client are stored in the same Z-AgentHub instance and can be inspected or continued by any other client.

---

## Boundaries

- This repository does not contain model inference, the agent loop, provider gateway, session storage, task orchestration or an MCP server. Those belong to Z-AgentHub.
- Server capabilities are defined by the live `manifest` response.
- The vendored `lingofuse` package is the low-level LingoFuse binding; this repository adds the Z-AgentHub protocol client on top of it.

## License

MIT. See [LICENSE](LICENSE) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Licensing and legal risk self-assessment checklist

> This checklist is an engineering self-assessment. It is not legal advice and does not warrant clean title; read the root `LICENSE`, `THIRD_PARTY_NOTICES.md` and `LICENSES/` before use or distribution.

- **Root license**: MIT (see the root `LICENSE`); third-party components (if any) retain their own licenses.
- **Source redistribution**: keep the root `LICENSE`, copyright notices, source-file headers and third-party license notices; when modifying third-party files, keep the original notices and state the changes.
- **Binary and model distribution**: ship this repository's license and third-party notices with the package; if Release assets contain third-party libraries or models, attach their full license texts and attribution as required upstream.
- **Commercial / closed-source distribution**: you may use the original parts after retaining the copyright and license notices; if GPL/LGPL/proprietary third-party files are included, check their obligations item by item and replace them or obtain a license first.
- **Patents and standards**: where codecs, algorithms, models or industry standards are involved, the repository license grants no patent license; perform your own FTO / patent assessment before commercial distribution.
- **No warranty**: the software is provided "as is", without warranties of merchantability, fitness for a particular purpose or non-infringement; use at your own risk.
- **Conclusion**: if you cannot accept any residual risk above, replace the relevant components, obtain a license, or stop using or distributing the project.
