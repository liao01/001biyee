package com.jiawa.lyw.moderation.application;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ContentRiskServiceTests {
    @Test
    void highRiskWithoutUsableReasonAndEvidenceIsUnknownAndRequiresReview() {
        var queued = new ArrayList<ContentRiskService.Assessment>();
        var service = new ContentRiskService(candidate -> new ContentRiskService.ProviderResult(
                ContentRiskService.Risk.HIGH, "", ""), queued::add);
        var candidate = new ContentRiskService.Candidate(UUID.randomUUID(), 42, ContentRiskService.Kind.ITINERARY,
                "测试行程", "测试数据：行程");

        var result = service.assess(candidate);

        assertEquals(ContentRiskService.Risk.UNKNOWN, result.risk());
        assertEquals(List.of(result), queued);
        assertFalse(result.publishable());
    }
    @Test
    void unavailableProviderQueuesUnknownRiskInsteadOfApprovingContent() {
        var queued = new ArrayList<ContentRiskService.Assessment>();
        var service = new ContentRiskService(candidate -> { throw new IllegalStateException("unavailable"); }, queued::add);
        var candidate = new ContentRiskService.Candidate(UUID.randomUUID(), 42, ContentRiskService.Kind.COMMENT,
                "测试评论", "测试数据：内容");

        var result = service.assess(candidate);

        assertEquals(ContentRiskService.Risk.UNKNOWN, result.risk());
        assertFalse(result.publishable());
        assertEquals(List.of(result), queued);
        assertEquals("内容安全服务暂不可用", result.reason());
    }
}
