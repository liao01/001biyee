package com.jiawa.lyw.discovery.infrastructure;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.jiawa.lyw.discovery.application.DiscoveryRebuild;
import com.jiawa.lyw.discovery.domain.PublicSearchDocument;
import com.jiawa.lyw.service.PublicPostDeleted;
import com.jiawa.lyw.support.MySqlIntegrationDatabase;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class DiscoverySyncOpenSearchIT {
    @Test
    void databaseCommitDeletesIndexDocumentButRollbackPreservesIt() throws Exception {
        String endpoint = System.getenv("LYW_OPENSEARCH_TEST_URL");
        String dsn = System.getenv("LYW_MIGRATION_TEST_DSN");
        assumeTrue(endpoint != null && endpoint.matches("http://(127\\.0\\.0\\.1|localhost):[0-9]+")
                && dsn != null && !dsn.isBlank());
        String alias = "lyw-issue26-sync-" + UUID.randomUUID().toString().replace("-", "");
        var index = new OpenSearchIndex(URI.create(endpoint), alias, JsonMapper.builder().build());
        var snapshots = new ArrayList<String>();
        try (var database = new MySqlIntegrationDatabase(); var context = new AnnotationConfigApplicationContext()) {
            var source = new DriverManagerDataSource(database.jdbcUrl(), database.username(), database.password());
            var jdbc = new JdbcTemplate(source);
            jdbc.execute("CREATE TABLE discovery_sync_test (id BIGINT PRIMARY KEY, deleted BOOLEAN NOT NULL)");
            jdbc.update("INSERT INTO discovery_sync_test VALUES (42, false), (84, false)");
            var transactionManager = new DataSourceTransactionManager(source);
            var rebuild = new DiscoveryRebuild(null, null, null, docs -> { }, index::removeItinerary, index::removePost);
            context.register(Config.class);
            context.registerBean(DiscoverySync.class, () -> new DiscoverySync(rebuild,
                    new com.jiawa.lyw.operations.application.OperationsTasks(jdbc, transactionManager, java.time.Clock.systemUTC())));
            context.refresh();
            index.rebuild(List.of(new PublicSearchDocument("travelogue", "42", "测试数据：提交", List.of()),
                    new PublicSearchDocument("travelogue", "84", "测试数据：回滚", List.of())));
            var transaction = new TransactionTemplate(transactionManager);
            transaction.executeWithoutResult(status -> {
                jdbc.update("UPDATE discovery_sync_test SET deleted = true WHERE id = 84");
                context.publishEvent(new PublicPostDeleted(84));
                status.setRollbackOnly();
            });
            assertFalse(jdbc.queryForObject("SELECT deleted FROM discovery_sync_test WHERE id = 84", Boolean.class));
            var afterRollback = index.openSnapshot(); snapshots.add(afterRollback);
            assertEquals(2, index.search(afterRollback, "", "travelogue", null, 10).hits().size());
            transaction.executeWithoutResult(status -> {
                jdbc.update("UPDATE discovery_sync_test SET deleted = true WHERE id = 42");
                context.publishEvent(new PublicPostDeleted(42));
            });
            assertTrue(jdbc.queryForObject("SELECT deleted FROM discovery_sync_test WHERE id = 42", Boolean.class));
            var afterCommit = index.openSnapshot(); snapshots.add(afterCommit);
            assertEquals(List.of("84"), index.search(afterCommit, "", "travelogue", null, 10).hits().stream().map(PublicSearchDocument::id).toList());
        } finally {
            for (String snapshot : snapshots) index.closeSnapshot(snapshot);
            for (String name : index.createdIndexes()) {
                var request = HttpRequest.newBuilder(URI.create(endpoint + "/" + name)).DELETE().build();
                int status = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
                assertTrue(status == 200 || status == 404);
            }
        }
    }

    @Configuration
    @EnableTransactionManagement
    static class Config { }
}
