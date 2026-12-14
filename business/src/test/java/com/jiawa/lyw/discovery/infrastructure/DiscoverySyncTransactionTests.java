package com.jiawa.lyw.discovery.infrastructure;

import com.jiawa.lyw.discovery.application.DiscoveryRebuild;
import com.jiawa.lyw.operations.application.OperationsTasks;
import com.jiawa.lyw.itinerary.application.PublicItineraryWithdrawn;
import com.jiawa.lyw.service.PublicPostDeleted;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import static org.mockito.Mockito.*;

class DiscoverySyncTransactionTests {
    @Test
    void onlyCommittedWithdrawalAndDeletionSynchronizeAndFailureReconciles() {
        try (var context = new AnnotationConfigApplicationContext(Config.class)) {
            var rebuild = context.getBean(DiscoveryRebuild.class);
            var transaction = new TransactionTemplate(context.getBean(AbstractPlatformTransactionManager.class));
            var first = UUID.randomUUID();
            transaction.executeWithoutResult(status -> {
                context.publishEvent(new PublicItineraryWithdrawn(first));
                context.publishEvent(new PublicPostDeleted(42));
                verifyNoInteractions(rebuild);
            });
            verify(rebuild).removeItinerary(first);
            verify(rebuild).removePost(42);
            var rolledBack = UUID.randomUUID();
            transaction.executeWithoutResult(status -> {
                context.publishEvent(new PublicItineraryWithdrawn(rolledBack));
                context.publishEvent(new PublicPostDeleted(84));
                status.setRollbackOnly();
            });
            verify(rebuild, never()).removeItinerary(rolledBack);
            verify(rebuild, never()).removePost(84);
            doThrow(new IllegalStateException("temporary failure")).when(rebuild).removePost(99);
            transaction.executeWithoutResult(status -> context.publishEvent(new PublicPostDeleted(99)));
            var tasks = context.getBean(OperationsTasks.class);
            context.getBean(DiscoverySync.class).enqueue();
            verify(tasks).enqueueDiscovery();
            verify(rebuild, never()).rebuild();
            context.getBean(DiscoverySync.class).reconcile();
            verify(tasks).work(any());
        }
    }

    @Configuration
    @EnableTransactionManagement
    static class Config {
        @Bean DiscoveryRebuild rebuild() { return mock(DiscoveryRebuild.class); }
        @Bean OperationsTasks tasks() { return mock(OperationsTasks.class); }
        @Bean DiscoverySync sync(DiscoveryRebuild rebuild, OperationsTasks tasks) { return new DiscoverySync(rebuild, tasks); }
        @Bean AbstractPlatformTransactionManager transactionManager() {
            return new AbstractPlatformTransactionManager() {
                protected Object doGetTransaction() { return new Object(); }
                protected void doBegin(Object transaction, TransactionDefinition definition) { }
                protected void doCommit(DefaultTransactionStatus status) { }
                protected void doRollback(DefaultTransactionStatus status) { }
            };
        }
    }
}
