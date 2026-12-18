package com.jiawa.lyw.assistant;

import dev.langchain4j.service.MemoryId;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.spring.AiService;
import reactor.core.publisher.Flux;

import static dev.langchain4j.service.spring.AiServiceWiringMode.EXPLICIT;

@AiService(wiringMode = EXPLICIT,
        streamingChatModel = "openAiStreamingChatModel",
        chatMemoryProvider = "chatMemoryProvider",
        tools = "PostTools")
public interface Assistant {
    String PROMPT_TEMPLATE = "zhaozhi-prompt-template.txt";
    /**
     * 分离聊天记录
     * @param memoryId 对话记忆键，必须由服务端按当前会员生成，不能直接使用客户端输入
     * @param userMessage 用户消息
     * @return
     */
    @SystemMessage(fromResource = PROMPT_TEMPLATE)
    Flux<String> chat(@MemoryId String memoryId, @UserMessage String userMessage);
}
