package com.jiawa.lyw.controller.ai;

import com.jiawa.lyw.assistant.Assistant;
import com.jiawa.lyw.domain.ChatForm;
import com.jiawa.lyw.identity.application.CurrentMemberProvider;
import com.jiawa.lyw.operations.application.AiCallMetrics;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** 对话记忆必须按当前会员隔离：客户端提供的对话编号不能指向其他会员的记忆。 */
class XiaozhiMemoryIsolationTests {

    private static String memoryKeyFor(long memberId, Long clientConversation) {
        var assistant = mock(Assistant.class);
        when(assistant.chat(anyString(), anyString())).thenReturn(Flux.just("ok"));
        CurrentMemberProvider currentMember = () -> memberId;
        var controller = new XiaozhiController(assistant, mock(AiCallMetrics.class), currentMember, "chat-model");
        var form = new ChatForm();
        form.setMemoryId(clientConversation);
        form.setMessage("你好");
        assertEquals("ok", controller.chat(form).blockLast());
        var key = ArgumentCaptor.forClass(String.class);
        verify(assistant).chat(key.capture(), eq("你好"));
        return key.getValue();
    }

    @Test void sameClientConversationIdNeverSharesMemoryAcrossMembers() {
        assertNotEquals(memoryKeyFor(1001L, 42L), memoryKeyFor(1002L, 42L));
    }

    @Test void memoryKeyIsStableForTheSameMemberAndConversation() {
        assertEquals(memoryKeyFor(1001L, 42L), memoryKeyFor(1001L, 42L));
        assertNotEquals(memoryKeyFor(1001L, 42L), memoryKeyFor(1001L, 43L));
    }

    @Test void missingConversationIdStillScopesToTheMember() {
        assertNotEquals(memoryKeyFor(1001L, null), memoryKeyFor(1002L, null));
    }
}
