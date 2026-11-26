package com.jiawa.lyw.itinerarycollaboration.infrastructure;

import com.jiawa.lyw.identity.application.MemberDirectoryApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryOwnershipApplicationService;
import com.jiawa.lyw.itinerarycollaboration.application.CollaborationCommandHasher;
import com.jiawa.lyw.itinerarycollaboration.application.CollaborationRepository;
import com.jiawa.lyw.itinerarycollaboration.application.DefaultItineraryCollaborationApplicationService;
import com.jiawa.lyw.itinerarycollaboration.application.ItineraryCollaborationApplicationService;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.time.Clock;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.Mockito.mock;

class ItineraryCollaborationTransactionProxyTests {
    @Test
    void classBasedTransactionProxyCreatesTheCollaborationApplicationService() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(Config.class)) {
            assertInstanceOf(ItineraryCollaborationApplicationService.class,
                    context.getBean(ItineraryCollaborationApplicationService.class));
        }
    }

    @Configuration
    @EnableTransactionManagement(proxyTargetClass = true)
    static class Config {
        @Bean
        PlatformTransactionManager transactionManager() {
            return mock(PlatformTransactionManager.class);
        }

        @Bean
        CollaborationRepository repository() {
            return mock(CollaborationRepository.class);
        }

        @Bean
        MemberDirectoryApplicationService directory() {
            return mock(MemberDirectoryApplicationService.class);
        }

        @Bean
        ItineraryOwnershipApplicationService ownership() {
            return mock(ItineraryOwnershipApplicationService.class);
        }

        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }

        @Bean
        DefaultItineraryCollaborationApplicationService collaboration(
                CollaborationRepository repository,
                MemberDirectoryApplicationService directory,
                ItineraryOwnershipApplicationService ownership,
                Clock clock
        ) {
            return new DefaultItineraryCollaborationApplicationService(
                    repository, directory, ownership, () -> 1L, new CollaborationCommandHasher(), clock
            );
        }
    }
}
