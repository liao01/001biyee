package com.jiawa.lyw.controller.ai;

import com.jiawa.lyw.assistant.Assistant;
import com.jiawa.lyw.context.LoginMemberContext;
import com.jiawa.lyw.domain.ChatForm;
import com.jiawa.lyw.resp.MemberLoginResp;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** 对话记忆必须按当前登录会员隔离：客户端提供的对话编号不能指向其他会员的记忆。 */
class XiaozhiMemoryIsolationTests {

    @AfterEach
    void clearLoginContext() {
        LoginMemberContext.removeMember();
    }

    private static String memoryKeyFor(long memberId, Long clientConversation) {
        var member = new MemberLoginResp();
        member.setId(memberId);
        LoginMemberContext.setMember(member);
        try {
            var assistant = mock(Assistant.class);
            when(assistant.chat(anyString(), anyString())).thenReturn(Flux.just("ok"));
            var controller = new XiaozhiController(assistant);
            var form = new ChatForm();
            form.setMemoryId(clientConversation);
            form.setMessage("你好");
            assertEquals("ok", controller.chat(form).blockLast());
            var key = ArgumentCaptor.forClass(String.class);
            verify(assistant).chat(key.capture(), eq("你好"));
            return key.getValue();
        } finally {
            LoginMemberContext.removeMember();
        }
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

    @Test void chatWithoutLoggedInMemberIsRejectedBeforeReachingTheModel() {
        var assistant = mock(Assistant.class);
        var form = new ChatForm();
        form.setMemoryId(42L);
        form.setMessage("你好");
        assertThrows(RuntimeException.class, () -> new XiaozhiController(assistant).chat(form));
        verifyNoInteractions(assistant);
    }
}
