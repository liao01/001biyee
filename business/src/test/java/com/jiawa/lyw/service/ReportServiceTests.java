package com.jiawa.lyw.service;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ReportServiceTests {

    @Test
    void reportsZeroWhenNobodyPostedToday() {
        assertEquals("0", postDayCount(null));
    }

    @Test
    void reportsTheStoredCount() {
        assertEquals("3", postDayCount("3"));
    }

    @SuppressWarnings("unchecked")
    private static String postDayCount(String stored) {
        ValueOperations<String, String> values = mock(ValueOperations.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(startsWith("post:count:"))).thenReturn(stored);
        ReportService service = new ReportService();
        ReflectionTestUtils.setField(service, "stringRedisTemplate", redis);
        return service.getPostDayCount().getPostDayCount();
    }
}
