package z_agenthub;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Plain-Java protocol self-test; runs without an external test framework. */
public final class ProtocolSelfTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final class MockTransport implements ZAgentHubClient.Transport {
        final List<String> apis = new ArrayList<>();
        final List<ObjectNode> payloads = new ArrayList<>();
        final Deque<JsonNode> replies = new ArrayDeque<>();
        boolean closed;

        @Override
        public JsonNode call(String apiName, ObjectNode payload, long timeoutMs) {
            apis.add(apiName);
            payloads.add(payload.deepCopy());
            if (replies.isEmpty()) {
                throw new RuntimeException("no mock reply");
            }
            return replies.removeFirst();
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private ProtocolSelfTest() {
    }

    private static JsonNode reply(String text) {
        try {
            return MAPPER.readTree(text);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) throws Exception {
        testOptionsDefaults();
        testServiceInfoAndToken();
        testEnvelopeAndErrors();
        testSessionLifecycle();
        testChatNormalization();
        testCloseIsIdempotent();
        System.out.println("ProtocolSelfTest: 6 passed");
    }

    private static ZAgentHubClient.Options testOptions() {
        ZAgentHubClient.Options opts = new ZAgentHubClient.Options();
        opts.endpoint = "  ";
        opts.appName = "";
        opts.timeoutMs = 0;
        opts.token = "  secret  ";
        return opts;
    }

    private static void testOptionsDefaults() throws Exception {
        ZAgentHubClient client = new ZAgentHubClient(testOptions());
        check(client.options().endpoint.equals(ZAgentHubClient.DEFAULT_ENDPOINT), "default endpoint");
        check(client.options().appName.equals(ZAgentHubClient.DEFAULT_APP_NAME), "default app");
        check(client.options().timeoutMs == ZAgentHubClient.DEFAULT_TIMEOUT_MS, "default timeout");
        check(client.options().token.equals("secret"), "trimmed token");
    }

    private static void testServiceInfoAndToken() throws Exception {
        MockTransport mock = new MockTransport();
        mock.replies.add(reply("{\"name\":\"Z-AgentHub\",\"version\":\"1.1.1\",\"apis\":[1,2]}"));
        ZAgentHubClient client = new ZAgentHubClient(testOptions(), mock);
        ObjectNode info = client.serviceInfo();
        check(info.path("name").asText().equals("Z-AgentHub"), "service name");
        check(mock.apis.equals(List.of("service_info")), "api recorded");
        check(mock.payloads.get(0).path("token").asText().equals("secret"), "token injected");
    }

    private static void testEnvelopeAndErrors() throws Exception {
        MockTransport mock = new MockTransport();
        mock.replies.add(reply("{\"ok\":true,\"data\":{\"ok\":true,\"pid\":7}}"));
        mock.replies.add(reply("{\"ok\":false,\"status\":503,\"error\":\"busy\"}"));
        mock.replies.add(reply("{\"data\":{}}"));
        ZAgentHubClient client = new ZAgentHubClient(testOptions(), mock);
        check(client.health().path("pid").asInt() == 7, "unwrapped data");
        try {
            client.manifest();
            throw new AssertionError("expected API_ERROR");
        } catch (ZAgentHubClient.ApiException e) {
            check(e.code.equals("API_ERROR") && e.status == 503, "api error mapping");
            check(e.getMessage().contains("busy"), "error message");
        }
        try {
            client.tools();
            throw new AssertionError("expected INVALID_RESPONSE");
        } catch (ZAgentHubClient.ApiException e) {
            check(e.code.equals("INVALID_RESPONSE"), "missing ok mapping");
        }
    }

    private static void testSessionLifecycle() throws Exception {
        MockTransport mock = new MockTransport();
        mock.replies.add(reply("{\"ok\":true,\"data\":{\"session\":{\"id\":\"s1\",\"title\":\"t\",\"agent\":\"default\"}}}"));
        mock.replies.add(reply("{\"ok\":true,\"data\":{\"session\":{\"id\":\"s1\",\"title\":\"t\"}}}"));
        mock.replies.add(reply("{\"ok\":true,\"data\":{\"sessions\":[{\"id\":\"s1\"}],\"count\":0}}"));
        mock.replies.add(reply("{\"ok\":true,\"data\":{}}"));
        ZAgentHubClient client = new ZAgentHubClient(testOptions(), mock);
        ZAgentHubClient.Session created = client.createSession("t", " ");
        check(created.id.equals("s1") && created.agent.equals("default"), "session create");
        check(client.getSession("s1").id.equals("s1"), "session get");
        ZAgentHubClient.SessionList listed = client.listSessions(100);
        check(listed.count == 1 && listed.sessions.get(0).id.equals("s1"), "session list");
        client.deleteSession("s1");
        check(mock.apis.get(3).equals("delete_session"), "session delete");
    }

    private static void testChatNormalization() throws Exception {
        MockTransport mock = new MockTransport();
        mock.replies.add(reply("{\"ok\":true,\"data\":{\"session_id\":\"s9\",\"task\":{\"id\":\"tk1\",\"status\":\"done\",\"result\":{\"answer\":\"hello\"}}}}"));
        ZAgentHubClient client = new ZAgentHubClient(testOptions(), mock);
        ZAgentHubClient.ChatOptions opts = new ZAgentHubClient.ChatOptions();
        opts.sessionId = "s9";
        ZAgentHubClient.ChatResult result = client.chat("hi", opts);
        check(result.taskId.equals("tk1") && result.answer.equals("hello"), "chat answer");
        check(result.sessionId.equals("s9"), "chat session");
        check(mock.payloads.get(0).path("wait").booleanValue(), "wait defaults true");

        ZAgentHubClient.Task nested = new ZAgentHubClient.Task();
        nested.answer = "top";
        nested.result = reply("{\"answer\":\"nested\"}");
        check(nested.extractAnswer().equals("nested"), "nested answer preferred");
    }

    private static void testCloseIsIdempotent() throws Exception {
        MockTransport mock = new MockTransport();
        ZAgentHubClient client = new ZAgentHubClient(testOptions(), mock);
        client.close();
        client.close();
        check(mock.closed, "transport closed");
    }
}