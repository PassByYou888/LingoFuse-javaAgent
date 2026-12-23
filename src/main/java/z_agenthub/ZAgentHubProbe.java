package z_agenthub;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.LinkedHashMap;
import java.util.Map;

/** Interoperability probe for LingoFuse-javaAgent. */
public final class ZAgentHubProbe {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final class ProbeOptions {
        String endpoint = envOr("Z_AGENTHUB_ENDPOINT", ZAgentHubClient.DEFAULT_ENDPOINT);
        String appName = envOr("Z_AGENTHUB_APP", ZAgentHubClient.DEFAULT_APP_NAME);
        String token = envOr("Z_AGENTHUB_TOKEN", "");
        long timeoutMs = 10_000L;
        String sessionId = envOr("Z_AGENTHUB_SESSION", "");
        String title = "java-agent probe";
        boolean keepSession;
        boolean deleteSession;
        String chat = "";
        boolean help;
    }

    private ZAgentHubProbe() {
    }

    private static String envOr(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    private static ProbeOptions parseArgs(String[] args) {
        ProbeOptions opts = new ProbeOptions();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--endpoint" -> opts.endpoint = value(args, ++i, arg);
                case "--app" -> opts.appName = value(args, ++i, arg);
                case "--token" -> opts.token = value(args, ++i, arg);
                case "--timeout" -> {
                    String raw = value(args, ++i, arg);
                    try {
                        opts.timeoutMs = Long.parseLong(raw);
                    } catch (NumberFormatException e) {
                        throw new IllegalArgumentException("invalid --timeout value: " + raw);
                    }
                }
                case "--session" -> opts.sessionId = value(args, ++i, arg);
                case "--title" -> opts.title = value(args, ++i, arg);
                case "--chat" -> opts.chat = value(args, ++i, arg);
                case "--keep-session" -> opts.keepSession = true;
                case "--delete-session" -> opts.deleteSession = true;
                case "--help", "-h" -> opts.help = true;
                default -> throw new IllegalArgumentException("unexpected argument: " + arg);
            }
        }
        return opts;
    }

    private static String value(String[] args, int index, String flag) {
        if (index >= args.length) {
            throw new IllegalArgumentException("missing value for " + flag);
        }
        return args[index];
    }

    private static void usage() {
        System.err.println("Usage: ZAgentHubProbe [--endpoint ADDR] [--app APP] [--token TOKEN]");
        System.err.println("  [--timeout MS] [--session ID] [--title TEXT] [--keep-session] [--chat MESSAGE]");
        System.err.println("  [--delete-session]");
    }

    private static boolean boolField(JsonNode node, String field) {
        return node != null && node.path(field).isBoolean() && node.path(field).booleanValue();
    }

    private static int arraySize(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value != null && value.isArray() ? value.size() : 0;
    }

    private static Map<String, Object> run(ProbeOptions opts) throws Exception {
        long timeoutMs = opts.timeoutMs <= 0 ? 10_000L : opts.timeoutMs;
        ZAgentHubClient.Options clientOptions = new ZAgentHubClient.Options();
        clientOptions.endpoint = opts.endpoint;
        clientOptions.appName = opts.appName;
        clientOptions.timeoutMs = timeoutMs;
        clientOptions.token = opts.token;

        ZAgentHubClient client = new ZAgentHubClient(clientOptions);
        try {
            client.connect();
            ObjectNode info = client.serviceInfo();
            ObjectNode health = client.health();
            ObjectNode manifest = client.manifest();
            ObjectNode tools = client.tools();

            boolean createdHere = false;
            String sessionId = opts.sessionId.trim();
            if (sessionId.isEmpty()) {
                ZAgentHubClient.Session created = client.createSession(opts.title, "default");
                sessionId = created.id;
                createdHere = true;
            }
            ZAgentHubClient.Session session = client.getSession(sessionId);
            final String lookupId = sessionId;
            ZAgentHubClient.SessionList listed = client.listSessions(100);
            boolean listContains = listed.sessions.stream().anyMatch(item -> item.id.equals(lookupId));

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("language", "java");
            result.put("client", "LingoFuse-javaAgent");
            result.put("endpoint", opts.endpoint);
            result.put("app", opts.appName);
            result.put("service", text(info.get("name")));
            result.put("version", text(info.get("version")));
            result.put("app_name", text(info.get("app_name")));
            result.put("apis_count", arraySize(info, "apis"));
            result.put("health_ok", boolField(health, "ok"));
            result.put("manifest_kind", text(manifest.get("kind")));
            result.put("tools_count", arraySize(tools, "tools"));
            result.put("session_id", session.id);
            result.put("session_title", session.title);
            result.put("session_ok", session.id.equals(sessionId));
            result.put("list_count", listed.count);
            result.put("list_contains_session", listContains);
            result.put("roundtrip", true);

            if (!opts.chat.trim().isEmpty()) {
                ZAgentHubClient.ChatOptions chatOptions = new ZAgentHubClient.ChatOptions();
                chatOptions.sessionId = sessionId;
                try {
                    ZAgentHubClient.ChatResult chatResult = client.chat(opts.chat, chatOptions);
                    result.put("chat_ok", true);
                    result.put("chat_task_id", chatResult.taskId);
                    result.put("chat_answer", chatResult.answer);
                } catch (ZAgentHubClient.ApiException chatError) {
                    result.put("chat_ok", false);
                    result.put("chat_error", chatError.getMessage());
                }
            }

            if ((createdHere && !opts.keepSession) || opts.deleteSession) {
                client.deleteSession(sessionId);
                result.put("session_deleted", true);
            }
            return result;
        } finally {
            client.close();
        }
    }

    private static String text(JsonNode node) {
        return node == null || node.isNull() ? "" : node.asText();
    }

    public static void main(String[] args) {
        ProbeOptions opts;
        try {
            opts = parseArgs(args);
        } catch (IllegalArgumentException e) {
            System.err.println("[java-agent probe] " + e.getMessage());
            usage();
            System.exit(2);
            return;
        }
        if (opts.help) {
            usage();
            return;
        }
        try {
            Map<String, Object> result = run(opts);
            System.out.println(MAPPER.writeValueAsString(result));
        } catch (Exception e) {
            System.err.println("[java-agent probe] ERROR: " + e.getMessage());
            System.exit(1);
        }
    }
}