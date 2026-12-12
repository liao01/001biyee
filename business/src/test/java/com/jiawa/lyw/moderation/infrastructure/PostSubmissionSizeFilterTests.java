package com.jiawa.lyw.moderation.infrastructure;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class PostSubmissionSizeFilterTests {
    @Test
    void boundsActualChunkedBodyBeforeController() throws Exception {
        var filter = new PostSubmissionSizeFilter();
        var request = new MockHttpServletRequest("POST", "/web/post/post-save") {
            @Override public long getContentLengthLong() { return -1; }
        };
        request.setContent(new byte[PostSubmissionSizeFilter.MAX_BODY_BYTES + 1]);
        var response = new MockHttpServletResponse();
        var invoked = new AtomicBoolean();
        filter.doFilter(request, response, (req, res) -> invoked.set(true));
        assertEquals(413, response.getStatus());
        assertFalse(invoked.get());
    }

    @Test
    void passesSmallBodyUnchanged() throws Exception {
        var request = new MockHttpServletRequest("POST", "/web/post/post-save");
        request.setContent("{\"title\":\"ok\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var response = new MockHttpServletResponse();
        var invoked = new AtomicBoolean();
        new PostSubmissionSizeFilter().doFilter(request, response, (req, res) -> {
            assertEquals("{\"title\":\"ok\"}", ((HttpServletRequest) req).getReader().readLine());
            invoked.set(true);
        });
        assertTrue(invoked.get());
    }
}
