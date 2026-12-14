package com.jiawa.lyw.controller.ai;

import com.jiawa.lyw.assistant.Assistant;
import com.jiawa.lyw.domain.ChatForm;
import com.jiawa.lyw.operations.application.AiCallMetrics;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@RestController
@RequestMapping("/web/xiaozhi")
public class XiaozhiController {

    private final Assistant assistant;
    private final AiCallMetrics metrics;
    private final AiCallMetrics.Descriptor descriptor;

    public XiaozhiController(Assistant assistant, AiCallMetrics metrics,
            @Value("${langchain4j.community.dashscope.streaming-chat-model.model-name:}") String model) {
        this.assistant = assistant;
        this.metrics = metrics;
        this.descriptor = new AiCallMetrics.Descriptor(AiCallMetrics.Capability.CHAT, model, promptVersion());
    }

    private static String promptVersion() {
        try (var input = Assistant.class.getResourceAsStream("/" + Assistant.PROMPT_TEMPLATE)) {
            if (input == null) return "unknown";
            var digest = java.security.MessageDigest.getInstance("SHA-256").digest(input.readAllBytes());
            return java.util.HexFormat.of().formatHex(digest, 0, 12);
        } catch (java.io.IOException | java.security.NoSuchAlgorithmException unavailable) {
            return "unknown";
        }
    }

    @PostMapping(value = "/chat", produces = "text/stream;charset=utf-8")
    public Flux<String> chat(@RequestBody ChatForm chatForm) {
        int memory = Math.toIntExact(chatForm.getMemoryId());
        return Flux.defer(() -> {
            var call = new AiCallMetrics.Attempt(metrics, descriptor);
            return Flux.defer(() -> assistant.chat(memory, chatForm.getMessage()))
                    .onErrorMap(failure -> new IllegalStateException("对话服务暂不可用"))
                    .doFinally(signal -> call.finish(signal == reactor.core.publisher.SignalType.ON_COMPLETE));
        });
    }
}
