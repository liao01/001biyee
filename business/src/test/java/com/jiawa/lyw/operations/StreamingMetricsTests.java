package com.jiawa.lyw.operations;

import com.jiawa.lyw.assistant.Assistant;
import com.jiawa.lyw.controller.ai.XiaozhiController;
import com.jiawa.lyw.domain.ChatForm;
import com.jiawa.lyw.operations.application.AiCallMetrics;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StreamingMetricsTests {
    @Test void oneMetricPerSubscriptionEvenOnFailureAndCancellation() {
        var assistant = mock(Assistant.class);
        var metrics = mock(AiCallMetrics.class);
        var controller = new XiaozhiController(assistant, metrics, () -> 7L, "chat-model");
        var form = new ChatForm();
        form.setMemoryId(42L);
        form.setMessage("private.test@example.org");
        when(assistant.chat("member:7:conversation:42", form.getMessage()))
                .thenReturn(Flux.just("ok")).thenReturn(Flux.error(new IllegalStateException(form.getMessage())))
                .thenReturn(Flux.never());
        var response = controller.chat(form);
        verifyNoInteractions(metrics);
        assertEquals("ok", response.blockLast());
        var failure = assertThrows(IllegalStateException.class, response::blockLast);
        assertFalse(failure.toString().contains("example.org"));
        assertNull(failure.getCause());
        response.subscribe().dispose();
        verify(metrics).record(argThat(d -> d.capability() == AiCallMetrics.Capability.CHAT
                && d.model().equals("chat-model") && !d.template().contains("example")), anyLong(), eq(true), isNull());
        verify(metrics, times(2)).record(any(), anyLong(), eq(false), isNull());
        verifyNoMoreInteractions(metrics);
    }

    @Test void untrustedDimensionsAndMalformedChargesAreNotRecordedAsKnown() {
        var input = new AiCallMetrics.Descriptor(AiCallMetrics.Capability.ITINERARY,"secret.test@example.org","sk-placeholder");
        assertEquals("unknown",input.model());
        assertEquals("unknown",input.template());
        assertNull(AiCallMetrics.Charge.of("0.000000000001","USD"));
        assertNull(AiCallMetrics.Charge.of("-10","USD"));
        assertNull(AiCallMetrics.Charge.of("1","ZZZ"));
    }
}
