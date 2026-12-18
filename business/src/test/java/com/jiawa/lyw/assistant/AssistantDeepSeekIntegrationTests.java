package com.jiawa.lyw.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.service.PostService;
import com.jiawa.lyw.tools.PostTools;
import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.support.ResourcePropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 用本机替身验证生产配置下小智真正走 DeepSeek 的流式接口，包括工具调用与多轮记忆。 */
class AssistantDeepSeekIntegrationTests {

    private static final ObjectMapper JSON = new ObjectMapper();
    private final List<JsonNode> requests = new CopyOnWriteArrayList<>();
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();
    private HttpServer server;

    @BeforeEach
    void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            paths.add(exchange.getRequestURI().getPath());
            authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
            requests.add(JSON.readTree(exchange.getRequestBody()));
            String body = requests.size() == 1 ? toolCall() : text("\\u676d\\u5dde", "\\u5f88\\u7f8e");
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    @AfterEach
    void stopStub() {
        server.stop(0);
    }

    @Test
    void streamsThroughDeepSeekWithToolCallsAndMemory() {
        PostService posts = mock(PostService.class);
        when(posts.findAll(any(), any())).thenReturn(List.of());
        new ApplicationContextRunner()
                .withInitializer(context -> {
                    context.getBeanFactory().registerSingleton("postService", posts);
                    try {
                        context.getEnvironment().getPropertySources()
                                .addLast(new ResourcePropertySource("classpath:application-prod.properties"));
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                })
                .withPropertyValues(
                        "DEEPSEEK_BASE_URL=http://127.0.0.1:" + server.getAddress().getPort(),
                        "DEEPSEEK_API_KEY=test-placeholder",
                        "DEEPSEEK_MODEL_NAME=deepseek-chat",
                        "DASHSCOPE_API_KEY=unused-placeholder")
                .withConfiguration(AutoConfigurations.of(
                        dev.langchain4j.openai.spring.AutoConfig.class,
                        dev.langchain4j.spring.LangChain4jAutoConfig.class))
                .withUserConfiguration(TestApplication.class)
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    var assistant = context.getBean(Assistant.class);

                    assertEquals("杭州很美", reply(assistant, "member:1:conversation:1", "推荐一个城市"));
                    verify(posts).findAll(any(), any());
                    assertEquals("杭州很美", reply(assistant, "member:1:conversation:1", "再说一遍"));
                    assertEquals("杭州很美", reply(assistant, "member:2:conversation:1", "你好"));
                });

        assertEquals(4, requests.size());
        assertTrue(paths.stream().allMatch("/chat/completions"::equals), paths.toString());
        assertTrue(authorizations.stream().allMatch("Bearer test-placeholder"::equals));
        for (JsonNode request : requests) {
            assertEquals("deepseek-chat", request.path("model").asText());
            assertTrue(request.path("stream").asBoolean());
            assertFalse(request.path("tools").isEmpty());
            for (JsonNode tool : request.path("tools")) {
                assertTrue(tool.path("function").path("name").asText().matches("[a-zA-Z0-9_-]{1,64}"));
            }
        }
        assertEquals("tool", requests.get(1).path("messages").path(3).path("role").asText());
        assertTrue(requests.get(2).path("messages").toString().contains("推荐一个城市"));
        assertFalse(requests.get(3).path("messages").toString().contains("推荐一个城市"));
    }

    private static String reply(Assistant assistant, String memoryId, String message) {
        return String.join("", assistant.chat(memoryId, message).collectList().block(Duration.ofSeconds(10)));
    }

    private static String toolCall() {
        return event("{\"role\":\"assistant\",\"tool_calls\":[{\"index\":0,\"id\":\"call_1\",\"type\":\"function\","
                + "\"function\":{\"name\":\"list_posts\",\"arguments\":\"{}\"}}]}", null)
                + event("{}", "tool_calls") + "data: [DONE]\n\n";
    }

    /** 用 JSON 转义：LangChain4j 按 JVM 默认编码读取流，线上容器为 UTF-8，中文 Windows 不是。 */
    private static String text(String... parts) {
        var body = new StringBuilder();
        for (String part : parts) {
            body.append(event("{\"content\":\"" + part + "\"}", null));
        }
        return body.append(event("{}", "stop")).append("data: [DONE]\n\n").toString();
    }

    private static String event(String delta, String finishReason) {
        return "data: {\"id\":\"1\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"deepseek-chat\","
                + "\"choices\":[{\"index\":0,\"delta\":" + delta + ",\"finish_reason\":"
                + (finishReason == null ? "null" : "\"" + finishReason + "\"") + "}]}\n\n";
    }

    @Configuration(proxyBeanMethods = false)
    @AutoConfigurationPackage(basePackageClasses = Assistant.class)
    static class TestApplication {
        @Bean("PostTools")
        PostTools postTools() {
            return new PostTools();
        }

        @Bean
        ChatMemoryProvider chatMemoryProvider() {
            var memories = new java.util.concurrent.ConcurrentHashMap<Object, dev.langchain4j.memory.ChatMemory>();
            return id -> memories.computeIfAbsent(id,
                    key -> MessageWindowChatMemory.builder().id(key).maxMessages(10).build());
        }
    }
}
