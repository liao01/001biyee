package com.jiawa.lyw.service;

import com.jiawa.lyw.context.LoginMemberContext;
import com.jiawa.lyw.exception.BusinessException;
import com.jiawa.lyw.mapper.PostMapperCust;
import com.jiawa.lyw.req.DelPostReq;
import com.jiawa.lyw.req.PageReq;
import com.jiawa.lyw.resp.MemberLoginResp;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PostDeletionTests {
    final PostMapperCust mapper = mock(PostMapperCust.class);
    final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    final PostService service = new PostService();
    final DelPostReq req = new DelPostReq();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "postMapperCust", mapper);
        ReflectionTestUtils.setField(service, "eventPublisher", events);
        MemberLoginResp member = new MemberLoginResp();
        member.setId(100L);
        LoginMemberContext.setMember(member);
        req.setPostId(42L);
    }

    @AfterEach
    void tearDown() {
        LoginMemberContext.removeMember();
    }

    @Test
    void memberDeletesOnlyTheirOwnPost() {
        when(mapper.updateStatusForAuthor(42L, 100L, "2")).thenReturn(1);
        assertTrue(service.del(req));
        verify(events).publishEvent(new PublicPostDeleted(42L));
        verify(mapper, never()).updateStatus(any(), any());
    }

    @Test
    void deletingSomeoneElsesPostFails() {
        assertFalse(service.del(req));
        verifyNoInteractions(events);
        verify(mapper, never()).updateStatus(any(), any());
    }

    @Test
    void adminDeletesAnyPostButUnknownPostFails() {
        when(mapper.updateStatus(42L, "2")).thenReturn(1);
        service.deleteByAdmin(req);
        req.setPostId(43L);
        assertThrows(BusinessException.class, () -> service.deleteByAdmin(req));
        verify(events).publishEvent(new PublicPostDeleted(42L));
        verifyNoMoreInteractions(events);
    }

    @Test
    void adminSearchTreatsBlankFiltersAsNoFilter() {
        when(mapper.searchPublicPostsForAdmin(null, null)).thenReturn(List.of());
        PageReq page = new PageReq();
        page.setPage(1);
        page.setSize(10);
        assertEquals(0, service.searchForAdmin(page, "  ", "").getTotal());
        verify(mapper).searchPublicPostsForAdmin(null, null);
    }
}
