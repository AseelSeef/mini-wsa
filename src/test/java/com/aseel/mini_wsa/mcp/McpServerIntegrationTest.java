package com.aseel.mini_wsa.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import com.aseel.mini_wsa.dto.DataTimeRange;
import com.aseel.mini_wsa.entity.SecurityEventEntity;
import com.aseel.mini_wsa.model.Action;
import com.aseel.mini_wsa.model.AttackCategory;
import com.aseel.mini_wsa.model.Severity;
import com.aseel.mini_wsa.repository.SecurityEventRepository;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import tools.jackson.databind.json.JsonMapper;

/**
 * End-to-end MCP test: a real MCP client talks Streamable HTTP to the running server.
 * Tool calls run on server threads, so fixtures are committed (not rolled back)
 * and deleted after each test. A random negative configId isolates them.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class McpServerIntegrationTest {

    private static final Instant EARLIEST = Instant.parse("2045-02-01T10:00:00Z");
    private static final Instant LATEST = EARLIEST.plusSeconds(90);

    @LocalServerPort
    private int port;

    @Autowired
    private SecurityEventRepository repository;

    @Autowired
    private JsonMapper jsonMapper;

    private McpSyncClient client;
    private int configId;
    private final List<SecurityEventEntity> fixtures = new ArrayList<>();

    @BeforeEach
    void connect() {
        configId = -ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE);

        HttpClientStreamableHttpTransport transport = HttpClientStreamableHttpTransport
                .builder("http://localhost:" + port)
                .endpoint("/mcp")
                .build();
        client = McpClient.sync(transport)
                .requestTimeout(Duration.ofSeconds(10))
                .build();
        client.initialize();
    }

    @AfterEach
    void cleanUp() {
        try {
            if (client != null) {
                client.closeGracefully();
            }
        } finally {
            // Fixtures are committed, so they must be removed even if closing the client fails.
            repository.deleteAll(fixtures);
        }
    }

    @Test
    void listsAllToolsWithExpectedSchemas() {
        Map<String, Tool> tools = client.listTools().tools().stream()
                .collect(Collectors.toMap(Tool::name, t -> t));
        assertEquals(Set.of("getSummary", "getDataTimeRange", "getSamples", "getTimeSeries"), tools.keySet());

        assertEquals(Set.of("configId", "from", "to"), properties(tools.get("getSummary")).keySet());

        @SuppressWarnings("unchecked")
        Map<String, Object> category = (Map<String, Object>) properties(tools.get("getSamples")).get("category");
        Set<String> allCategories = Arrays.stream(AttackCategory.values()).map(Enum::name).collect(Collectors.toSet());
        assertEquals(allCategories, Set.copyOf((List<?>) category.get("enum")));
        assertTrue(required(tools.get("getSamples")).isEmpty());

        assertEquals(Set.of("from", "to", "interval"), required(tools.get("getTimeSeries")));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> properties(Tool tool) {
        return (Map<String, Object>) tool.inputSchema().get("properties");
    }

    private Set<Object> required(Tool tool) {
        Object required = tool.inputSchema().get("required");
        return required == null ? Set.of() : Set.copyOf((List<?>) required);
    }

    @Test
    void getDataTimeRangeSucceeds() {
        // Saved out of time order, so the result cannot depend on insertion order.
        save("middle", EARLIEST.plusSeconds(30));
        save("latest", LATEST);
        save("earliest", EARLIEST);

        CallToolResult result = client.callTool(
                new CallToolRequest("getDataTimeRange", Map.of("configId", configId)));

        assertFalse(Boolean.TRUE.equals(result.isError()), () -> "Unexpected tool error: " + text(result));
        DataTimeRange range = jsonMapper.readValue(text(result), DataTimeRange.class);
        assertEquals(EARLIEST, range.earliest());
        assertEquals(LATEST, range.latest());
        assertEquals(3L, range.totalEvents());
    }

    @Test
    void invalidDateReturnsToolError() {
        CallToolResult result = client.callTool(new CallToolRequest("getSummary",
                Map.of("configId", configId, "from", "not-a-date", "to", "2045-02-01T12:00:00Z")));

        // A bad argument must come back as a tool-level error the model can read,
        // not as a JSON-RPC protocol error (which callTool would throw).
        assertTrue(Boolean.TRUE.equals(result.isError()), () -> "Expected tool error: " + text(result));
        String message = text(result);
        assertTrue(message.contains("Invalid from value 'not-a-date'"), message);
    }

    private String text(CallToolResult result) {
        return result.content().stream()
                .filter(TextContent.class::isInstance)
                .map(c -> ((TextContent) c).text())
                .collect(Collectors.joining("\n"));
    }

    private void save(String suffix, Instant timestamp) {
        SecurityEventEntity entity = new SecurityEventEntity();
        entity.setEventId("mcp-" + UUID.randomUUID() + "-" + suffix);
        entity.setConfigId(configId);
        entity.setTimestamp(timestamp);
        entity.setReceivedAt(timestamp);
        entity.setRuleCategory(AttackCategory.BOT);
        entity.setRuleSeverity(Severity.HIGH);
        entity.setAction(Action.DENY);
        entity.setClientIp("192.0.2.10");
        entity.setPath("/login");
        entity.setAttackType("MCP fixture");
        entity.setThreatScore(20);
        fixtures.add(repository.save(entity));
    }
}
