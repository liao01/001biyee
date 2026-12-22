package com.jiawa.lyw.service;

import com.jiawa.lyw.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(OutputCaptureExtension.class)
class KaptchaServiceTests {
    @Test
    @SuppressWarnings("unchecked")
    void doesNotLogCodesAndConsumesOnlyOnSuccess(CapturedOutput output) {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get("test-challenge")).thenReturn("Z9xT");
        KaptchaService service = new KaptchaService();
        ReflectionTestUtils.setField(service, "stringRedisTemplate", redis);
        assertThatThrownBy(() -> service.validCode("Q3cP", "test-challenge")).isInstanceOf(BusinessException.class);
        verify(redis, never()).delete("test-challenge");
        service.validCode("z9Xt", "test-challenge");
        verify(redis).delete("test-challenge");
        assertThat(output.getAll()).doesNotContain("Z9xT", "z9Xt", "Q3cP");
    }
}
