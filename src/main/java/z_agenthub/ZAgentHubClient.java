package z_agenthub;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lingofuse.DataHandle;
import lingofuse.Framework;
import lingofuse.LingoFuseStatus;
import lingofuse.NetworkEvents;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Official Java client for the unified Z-AgentHub LingoFuse JSON protocol.
 *
 * <p>The client is a thin typed layer over the 22 JSON APIs exposed by the
 * {@code ZAgentHub} application. The production transport uses the vendored
 * LingoFuse Java binding; tests can inject a mock {@link Transport}.
 */
public final class ZAgentHubClient implements AutoCloseable {

    public static final String DEFAULT_ENDPOINT = "ipc:z_agenthub";
    public static final String DEFAULT_APP_NAME = "ZAgentHub";
    public static final long DEFAULT_TIMEOUT_MS = 10_000L;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Options options;
    private Transport transport;

    public ZAgentHubClient() {
        this(new Options());
    }

    public ZAgentHubClient(Options options) {
        this.options = (options == null ? new Options() : options).normalized();
    }

    /** Creates a client with an injected transport for protocol tests. */
    public ZAgentHubClient(Options options, Transport transport) {
        this.options = (options == null ? new Options() : options).normalized();
        this.transport = transport;
    }

    public Options options() {
        return options;
    }

    /** Opens the process-wide LingoFuse connection if not already open. */
    public synchronized void connect() throws ApiException {
        if (transport != null) {
            return;
        }
        transport = LingoFuseTransport.connect(options);
    }

    private synchronized Transport ensureTransport() throws ApiException {
        if (transport == null) {
            transport = LingoFuseTransport.connect(options);
        }
        return transport;
    }

    /** Releases the LingoFuse connection. */
    @Override
    public synchronized void close() throws ApiException {
        Transport current = transport;
        transport = null;
        if (current != null) {
            current.close();
        }
    }

    /**
     * Invokes any of the 22 Z-AgentHub APIs and returns the decoded object.
     * Business APIs return an envelope; {@code service_info} returns the
     * service object directly.
     */
    public ObjectNode callRaw(String apiName, ObjectNode payload) throws ApiException {
        if (apiName == null || apiName.trim().isEmpty()) {
            throw new ApiException("", "INVALID_ARGUMENT",
                    "api name must not be empty", null, null);
        }
        ObjectNode request = payload == null
                ? MAPPER.createObjectNode()
                : payload.deepCopy();
        if (!options.token.isEmpty() && !request.has("token")) {
            request.put("token", options.token);
        }
        Transport current = ensureTransport();
        JsonNode response = current.call(apiName.trim(), request, options.timeoutMs);
        if (response == null || !response.isObject()) {
            throw new ApiException(apiName, "INVALID_RESPONSE",
                    "response is not a JSON object", null, response);
        }
        return (ObjectNode) response;
    }

    private ObjectNode requestData(String apiName, ObjectNode payload) throws ApiException {
        ObjectNode raw = callRaw(apiName, payload);
        JsonNode okNode = raw.get("ok");
        if (okNode == null || !okNode.isBoolean()) {
            throw new ApiException(apiName, "INVALID_RESPONSE",
                    "response is missing the ok field", null, raw);
        }
        if (!okNode.booleanValue()) {
            JsonNode statusNode = raw.get("status");
            Integer status = statusNode != null && statusNode.canConvertToInt()
                    ? statusNode.intValue() : null;
            String message = raw.path("error").asText("");
            if (message.isEmpty()) {
                message = "API " + apiName + " failed";
            }
            throw new ApiException(apiName, "API_ERROR", message, status, raw);
        }
        JsonNode data = raw.get("data");
        if (data == null || data.isNull()) {
            return MAPPER.createObjectNode();
        }
        if (!data.isObject()) {
            throw new ApiException(apiName, "INVALID_RESPONSE",
                    "data field is not a JSON object", null, raw);
        }
        return (ObjectNode) data;
    }

    /** Calls {@code service_info}; returns the service object directly. */
    public ObjectNode serviceInfo() throws ApiException {
        ObjectNode raw = callRaw("service_info", MAPPER.createObjectNode());
        JsonNode okNode = raw.get("ok");
        if (okNode != null && okNode.isBoolean() && !okNode.booleanValue()) {
            JsonNode statusNode = raw.get("status");
            Integer status = statusNode != null && statusNode.canConvertToInt()
                    ? statusNode.intValue() : null;
            String message = raw.path("error").asText("");
            if (message.isEmpty()) {
                message = "service_info failed";
            }
            throw new ApiException("service_info", "API_ERROR", message, status, raw);
        }
        return raw;
    }

    public ObjectNode health() throws ApiException {
        return requestData("health", MAPPER.createObjectNode());
    }

    public ObjectNode manifest() throws ApiException {
        return requestData("manifest", MAPPER.createObjectNode());
    }

    public ObjectNode tools() throws ApiException {
        return requestData("tools", MAPPER.createObjectNode());
    }

    /** Creates a session; an empty agent defaults to {@code "default"}. */
    public Session createSession(String title, String agent) throws ApiException {
        ObjectNode payload = MAPPER.createObjectNode();
        payload.put("title", title == null ? "" : title);
        String normalizedAgent = agent == null || agent.trim().isEmpty()
                ? "default" : agent.trim();
        payload.put("agent", normalizedAgent);
        ObjectNode data = requestData("create_session", payload);
        JsonNode raw = data.get("session");
        if (raw == null || !raw.isObject()) {
            throw new ApiException("create_session", "INVALID_RESPONSE",
                    "response contains no session", null, data);
        }
        Session session = Session.fromJson(raw);
        if (session.id == null || session.id.trim().isEmpty()) {
            throw new ApiException("create_session", "INVALID_RESPONSE",
                    "session id is empty", null, data);
        }
        return session;
    }

    /** Lists sessions; {@code limit <= 0} omits the limit field. */
    public SessionList listSessions(int limit) throws ApiException {
        ObjectNode payload = MAPPER.createObjectNode();
        if (limit > 0) {
            payload.put("limit", limit);
        }
        ObjectNode data = requestData("list_sessions", payload);
        SessionList list = new SessionList();
        JsonNode sessionsNode = data.get("sessions");
        if (sessionsNode != null && sessionsNode.isArray()) {
            for (JsonNode item : sessionsNode) {
                list.sessions.add(Session.fromJson(item));
            }
        }
        list.count = data.has("count") && data.get("count").canConvertToInt()
                ? data.get("count").intValue() : list.sessions.size();
        if (list.count == 0) {
            list.count = list.sessions.size();
        }
        return list;
    }

    /** Reads one session by id. */
    public Session getSession(String sessionId) throws ApiException {
        ObjectNode payload = MAPPER.createObjectNode();
        payload.put("session_id", sessionId);
        ObjectNode data = requestData("get_session", payload);
        JsonNode raw = data.get("session");
        if (raw == null || !raw.isObject()) {
            throw new ApiException("get_session", "INVALID_RESPONSE",
                    "response contains no session", null, data);
        }
        Session session = Session.fromJson(raw);
        if (session.id == null || session.id.trim().isEmpty()) {
            throw new ApiException("get_session", "INVALID_RESPONSE",
                    "session id is empty", null, data);
        }
        return session;
    }

    /** Deletes a session by id. */
    public void deleteSession(String sessionId) throws ApiException {
        ObjectNode payload = MAPPER.createObjectNode();
        payload.put("session_id", sessionId);
        requestData("delete_session", payload);
    }

    /** Sends a chat message and returns the normalized task result. */
    public ChatResult chat(String message, ChatOptions opts) throws ApiException {
        ChatOptions chatOptions = opts == null ? new ChatOptions() : opts;
        ObjectNode payload = MAPPER.createObjectNode();
        payload.put("message", message == null ? "" : message);
        payload.put("wait", chatOptions.wait == null ? true : chatOptions.wait);
        if (chatOptions.sessionId != null && !chatOptions.sessionId.trim().isEmpty()) {
            payload.put("session_id", chatOptions.sessionId.trim());
        }
        if (chatOptions.agent != null && !chatOptions.agent.trim().isEmpty()) {
            payload.put("agent", chatOptions.agent.trim());
        }
        ObjectNode data = requestData("chat", payload);
        Task task = Task.fromJson(data.get("task"));
        String taskId = data.path("task_id").asText("");
        if (taskId.isEmpty()) {
            taskId = task.id;
        }
        if (taskId.isEmpty()) {
            throw new ApiException("chat", "INVALID_RESPONSE",
                    "chat returned no task id", null, data);
        }
        if (task.id.isEmpty()) {
            task.id = taskId;
        }
        ChatResult result = new ChatResult();
        result.sessionId = data.path("session_id").asText("");
        result.taskId = taskId;
        result.task = task;
        result.answer = task.extractAnswer();
        return result;
    }

    /** Returns the answer from {@code result.answer} or the top-level task answer. */
    public static String extractAnswer(Task task) {
        return task == null ? "" : task.extractAnswer();
    }

    /** Client configuration. */
    public static final class Options {
        public String endpoint = DEFAULT_ENDPOINT;
        public String appName = DEFAULT_APP_NAME;
        public long timeoutMs = DEFAULT_TIMEOUT_MS;
        public String token = "";

        Options normalized() {
            if (endpoint == null || endpoint.trim().isEmpty()) {
                endpoint = DEFAULT_ENDPOINT;
            } else {
                endpoint = endpoint.trim();
            }
            if (appName == null || appName.trim().isEmpty()) {
                appName = DEFAULT_APP_NAME;
            } else {
                appName = appName.trim();
            }
            if (timeoutMs <= 0) {
                timeoutMs = DEFAULT_TIMEOUT_MS;
            }
            token = token == null ? "" : token.trim();
            return this;
        }
    }

    /** Error returned for protocol, transport and service failures. */
    public static final class ApiException extends Exception {
        public final String api;
        public final String code;
        public final Integer status;
        public final JsonNode payload;

        public ApiException(String api, String code, String message,
                            Integer status, JsonNode payload) {
            super(format(api, message, status));
            this.api = api == null ? "" : api;
            this.code = code == null ? "" : code;
            this.status = status;
            this.payload = payload;
        }

        private static String format(String api, String message, Integer status) {
            String base = "agenthub: " + (message == null ? "" : message);
            if (status != null) {
                return base + (api != null && !api.isEmpty()
                        ? " (API " + api + ", status " + status + ")"
                        : " (status " + status + ")");
            }
            if (api != null && !api.isEmpty()) {
                return base + " (API " + api + ")";
            }
            return base;
        }
    }

    /** A Z-AgentHub conversation session. */
    public static final class Session {
        public String id = "";
        public String title = "";
        public String agent = "";
        public String createdAt = "";
        public String updatedAt = "";
        public JsonNode messages = MAPPER.createArrayNode();

        static Session fromJson(JsonNode node) {
            Session session = new Session();
            if (node == null || !node.isObject()) {
                return session;
            }
            session.id = node.path("id").asText("");
            session.title = node.path("title").asText("");
            session.agent = node.path("agent").asText("");
            session.createdAt = node.path("created_at").asText("");
            session.updatedAt = node.path("updated_at").asText("");
            if (node.has("messages") && node.get("messages").isArray()) {
                session.messages = node.get("messages");
            }
            return session;
        }
    }

    /** Response of {@code list_sessions}. */
    public static final class SessionList {
        public final List<Session> sessions = new ArrayList<>();
        public int count;
    }

    /** A Z-AgentHub task record. */
    public static final class Task {
        public String id = "";
        public String status = "";
        public JsonNode result;
        public String error = "";
        public String answer = "";

        static Task fromJson(JsonNode node) {
            Task task = new Task();
            if (node == null || !node.isObject()) {
                return task;
            }
            task.id = node.path("id").asText("");
            task.status = node.path("status").asText("");
            task.result = node.get("result");
            task.error = node.path("error").asText("");
            task.answer = node.path("answer").asText("");
            return task;
        }

        public String extractAnswer() {
            if (result != null && result.isObject()) {
                JsonNode nested = result.get("answer");
                if (nested != null && nested.isTextual()) {
                    return nested.asText();
                }
            }
            return answer == null ? "" : answer;
        }
    }

    /** Controls a chat request. */
    public static final class ChatOptions {
        public String sessionId;
        public String agent;
        /** Defaults to {@code true} when null, matching the Z-AgentHub protocol. */
        public Boolean wait;
    }

    /** Normalized result of a chat call. */
    public static final class ChatResult {
        public String sessionId = "";
        public String taskId = "";
        public Task task = new Task();
        public String answer = "";
    }

    /** Transport boundary for LingoFuse calls; mockable in tests. */
    public interface Transport {
        JsonNode call(String apiName, ObjectNode payload, long timeoutMs) throws ApiException;
        void close() throws ApiException;
    }

    /** Production LingoFuse IPC transport. */
    private static final class LingoFuseTransport implements Transport {
        private static final ObjectMapper IO_MAPPER = new ObjectMapper();
        private final String appName;

        private LingoFuseTransport(String appName) {
            this.appName = appName;
        }

        static LingoFuseTransport connect(Options opts) throws ApiException {
            try {
                Framework.setOption("Quiet", "True");
                Framework.setOption("ConsoleOutput", "False");
                Framework.setOption("Wait_Connection_ReadyOk", "True");
                Framework.setOption("Overlap_Connection", "True");
                Framework.setOption("Wait_Connection_Timeout", Long.toString(opts.timeoutMs));
                Framework.resetPrepare();
                int rc = Framework.prepareClient(opts.endpoint, null);
                if (rc < 0) {
                    throw new ApiException("", "CONNECT_FAILED",
                            "LF_PrepareClient rejected endpoint " + opts.endpoint
                                    + " (duplicate address?)", null, null);
                }
                int done = Framework.prepareDone();
                if (done != 1 && !LingoFuseStatus.checkMainThread()) {
                    throw new ApiException("", "CONNECT_FAILED",
                            "LF_PrepareDone returned " + done
                                    + " and the main thread is not running", null, null);
                }
                return new LingoFuseTransport(opts.appName);
            } catch (ApiException e) {
                throw e;
            } catch (RuntimeException e) {
                throw new ApiException("", "CONNECT_FAILED", e.getMessage(), null, null);
            }
        }

        @Override
        public JsonNode call(String apiName, ObjectNode payload, long timeoutMs)
                throws ApiException {
            try (DataHandle param = new DataHandle(apiName)) {
                param.writeString(IO_MAPPER.writeValueAsString(payload));
                try (DataHandle response = Framework.call(appName, param, timeoutMs)) {
                    if (response.size() <= 0) {
                        throw new ApiException(apiName, "CALL_TIMEOUT",
                                "API timed out or target unreachable", null, null);
                    }
                    String text = response.readString();
                    return IO_MAPPER.readTree(text);
                }
            } catch (ApiException e) {
                throw e;
            } catch (JsonProcessingException e) {
                throw new ApiException(apiName, "INVALID_RESPONSE",
                        e.getMessage(), null, null);
            } catch (RuntimeException e) {
                throw new ApiException(apiName, "CALL_FAILED", e.getMessage(), null, null);
            }
        }

        @Override
        public void close() throws ApiException {
            try {
                NetworkEvents.clear();
            } catch (RuntimeException ignored) {
                // Clear is best-effort during shutdown.
            }
            Framework.exitMainThread();
            Framework.shutdown();
        }
    }
}