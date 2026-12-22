package com.jiawa.lyw.config;

import com.jiawa.lyw.bookingreference.application.BookingReferenceRepository;
import com.jiawa.lyw.bookingreference.application.BookingReferenceApplicationService;
import com.jiawa.lyw.bookingreference.application.BookingReferenceSearchCache;
import com.jiawa.lyw.bookingreference.application.BookingReferenceSearchGateway;
import com.jiawa.lyw.bookingreference.application.CandidateTokenService;
import com.jiawa.lyw.bookingreference.application.DefaultCandidateTokenService;
import com.jiawa.lyw.bookingreference.application.DefaultBookingReferenceApplicationService;
import com.jiawa.lyw.bookingreference.application.BookingReferenceCommandHasher;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceError;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceException;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels;
import com.jiawa.lyw.bookingreference.domain.ProviderUnavailableException;
import com.jiawa.lyw.bookingreference.infrastructure.BookingReferenceMapper;
import com.jiawa.lyw.bookingreference.infrastructure.HttpBookingReferenceSearchGateway;
import com.jiawa.lyw.bookingreference.infrastructure.TravelMcpGateway;
import org.springframework.beans.factory.annotation.Value;
import com.jiawa.lyw.bookingreference.infrastructure.MyBatisBookingReferenceRepository;
import com.jiawa.lyw.bookingreference.infrastructure.RedisBookingReferenceSearchCache;
import com.jiawa.lyw.itinerary.application.ItineraryArrangementApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryIdGenerator;
import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Instant;
import java.time.Clock;

/** 预订参考模块的装配：无供应商配置时保留手工录入所需的安全降级能力。 */
@Configuration
@MapperScan(basePackageClasses = BookingReferenceMapper.class, annotationClass = Mapper.class)
@EnableConfigurationProperties(BookingReferenceProperties.class)
public class BookingReferenceConfiguration {
    @Bean
    BookingReferenceRepository bookingReferenceRepository(BookingReferenceMapper mapper) {
        return new MyBatisBookingReferenceRepository(mapper);
    }

    @Bean
    BookingReferenceSearchCache bookingReferenceSearchCache(StringRedisTemplate redis) {
        return new RedisBookingReferenceSearchCache(redis);
    }

    @Bean
    BookingReferenceApplicationService bookingReferenceApplicationService(
            BookingReferenceRepository repository,
            ItineraryArrangementApplicationService arrangements,
            BookingReferenceSearchGateway gateway,
            BookingReferenceSearchCache cache,
            CandidateTokenService tokens,
            ItineraryIdGenerator ids,
            Clock clock,
            BookingReferenceProperties properties
    ) {
        return new DefaultBookingReferenceApplicationService(
                repository, arrangements, gateway, cache, tokens, new BookingReferenceCommandHasher(), ids, clock,
                properties.freshTtl(), properties.fallbackTtl()
        );
    }

    @Bean
    @ConditionalOnMissingBean(BookingReferenceSearchGateway.class)
    BookingReferenceSearchGateway unavailableBookingReferenceSearchGateway() {
        return query -> {
            throw new ProviderUnavailableException();
        };
    }

    @Bean
    @ConditionalOnMissingBean(CandidateTokenService.class)
    CandidateTokenService unavailableCandidateTokenService() {
        return new CandidateTokenService() {
            @Override
            public String issue(BookingReferenceModels.CandidateDraft candidate, Instant expiresAt) {
                throw invalidToken();
            }

            @Override
            public BookingReferenceModels.VerifiedCandidate verifySignature(String token) {
                throw invalidToken();
            }

            @Override
            public void requireUnexpired(BookingReferenceModels.VerifiedCandidate candidate, Instant now) {
                throw invalidToken();
            }
        };
    }

    @Configuration
    @Conditional(ProviderConfigured.class)
    static class ProviderConfiguration {
        @Bean
        @Primary
        BookingReferenceSearchGateway bookingReferenceSearchGateway(BookingReferenceProperties properties,
                @Value("${app.booking-reference.dida-key:}") String dida,
                @Value("${app.booking-reference.variflight-key:}") String variflight,
                @Value("${app.booking-reference.quota-directory:}") String quotaDirectory, Clock clock) {
            if (!dida.isBlank() || !variflight.isBlank()) {
                if (properties.providerBaseUrl() != null) {
                    throw new IllegalArgumentException("Configure either direct MCP or the generic booking provider");
                }
                return new TravelMcpGateway(properties, dida, variflight, quotaDirectory.isBlank() ? null : java.nio.file.Path.of(quotaDirectory), clock);
            }
            return new HttpBookingReferenceSearchGateway(properties);
        }

        @Bean
        @Primary
        CandidateTokenService candidateTokenService(BookingReferenceProperties properties) {
            return new DefaultCandidateTokenService(properties.candidateSigningKey());
        }
    }

    static final class ProviderConfigured implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return java.util.stream.Stream.of("provider-base-url", "dida-key", "variflight-key")
                    .anyMatch(key -> !context.getEnvironment().getProperty("app.booking-reference." + key, "").isBlank());
        }
    }

    private static BookingReferenceException invalidToken() {
        return new BookingReferenceException(BookingReferenceError.INVALID_CANDIDATE_TOKEN, "预订候选无效");
    }
}
