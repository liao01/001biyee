package com.jiawa.lyw.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class BookingReferenceProviderConditionTests {
    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Probe.class);

    @Test
    void providerIsDisabledWhenTheAddressIsAbsentOrBlank() {
        runner.run(context -> assertThat(context).doesNotHaveBean("provider"));
        // 示例配置写成 ${BOOKING_REFERENCE_PROVIDER_BASE_URL:}，未设置变量时得到空字符串。
        runner.withPropertyValues("app.booking-reference.provider-base-url=")
                .run(context -> assertThat(context).doesNotHaveBean("provider"));
        runner.withPropertyValues("app.booking-reference.provider-base-url=   ")
                .run(context -> assertThat(context).doesNotHaveBean("provider"));
    }

    @Test
    void providerIsEnabledWhenAnAddressIsConfigured() {
        runner.withPropertyValues("app.booking-reference.provider-base-url=https://booking-provider.example.invalid")
                .run(context -> assertThat(context).hasBean("provider"));
    }

    @Configuration
    @Conditional(BookingReferenceConfiguration.ProviderConfigured.class)
    static class Probe {
        @Bean String provider() { return "provider"; }
    }
}
