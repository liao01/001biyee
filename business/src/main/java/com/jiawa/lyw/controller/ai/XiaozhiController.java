package com.jiawa.lyw.controller.ai;

import com.jiawa.lyw.assistant.Assistant;
import com.jiawa.lyw.context.LoginMemberContext;
import com.jiawa.lyw.domain.ChatForm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@Slf4j
@RestController
@RequestMapping("/web/xiaozhi")
public class XiaozhiController {

    private final Assistant assistant;

    public XiaozhiController(Assistant assistant) {
        this.assistant = assistant;
    }

    @PostMapping(value = "/chat", produces = "text/stream;charset=utf-8")
    public Flux<String> chat(@RequestBody ChatForm chatForm) {
        // 记忆键在请求线程内由当前登录会员确定；客户端编号只区分同一会员的不同对话。
        String memory = memoryKey(LoginMemberContext.getId(), chatForm.getMemoryId());
        return assistant.chat(memory, chatForm.getMessage());
    }

    static String memoryKey(long memberId, Long conversationId) {
        return "member:" + memberId + ":conversation:" + (conversationId == null ? "default" : conversationId);
    }
}
