package com.jiawa.lyw.travelogue.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.identity.application.MemberDirectoryApplicationService;
import com.jiawa.lyw.itinerary.infrastructure.ItineraryConfiguration;
import com.jiawa.lyw.itinerarycollaboration.infrastructure.ItineraryCollaborationConfiguration;
import com.jiawa.lyw.itineraryexpense.infrastructure.ItineraryExpenseConfiguration;
import com.jiawa.lyw.itineraryexecution.infrastructure.ItineraryExecutionConfiguration;
import com.jiawa.lyw.service.PostCategoryService;
import com.jiawa.lyw.service.PublicPostLookup;
import com.jiawa.lyw.discovery.application.TravelogueVisibility;
import com.jiawa.lyw.discovery.application.DiscoveryRebuild;
import com.jiawa.lyw.discovery.infrastructure.DiscoverySync;
import com.jiawa.lyw.discovery.domain.PublicSearchDocument;
import com.jiawa.lyw.itinerary.application.ItineraryPublicationApplicationService;
import com.jiawa.lyw.support.MySqlIntegrationDatabase;
import com.jiawa.lyw.travelogue.application.TravelogueApplication;
import com.jiawa.lyw.travelogue.application.PublishedTravelogueIds;
import com.jiawa.lyw.travelogue.application.TravelogueGateway;
import com.jiawa.lyw.travelogue.infrastructure.TravelogueConfiguration;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import javax.sql.DataSource;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes=TravelogueHttpIT.Config.class)
class TravelogueHttpIT {
    static final MySqlIntegrationDatabase DB = new MySqlIntegrationDatabase();
    static final AtomicInteger CALLS = new AtomicInteger();
    static String sent;
    static final java.util.concurrent.atomic.AtomicBoolean FAIL = new java.util.concurrent.atomic.AtomicBoolean();
    static volatile java.util.concurrent.CountDownLatch entered, release;
    @Autowired DataSource dataSource;
    @Autowired TravelogueApplication application;
    @Autowired PublishedTravelogueIds publishedIds;
    @Autowired PublicPostLookup publicPosts;
    @Autowired ItineraryPublicationApplicationService publications;
    @Autowired ObjectMapper json;
    JdbcTemplate jdbc;
    @BeforeEach void prepare() {
        jdbc=new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO member(id,name) VALUES (42,'IT-TEST-#25-owner'),(84,'IT-TEST-#25-reader')");
        jdbc.update("INSERT INTO itinerary(id,owner_member_id,title,start_date,end_date,time_zone,base_currency,status,version) VALUES(100,42,'IT-TEST-#25','2026-10-01','2026-10-02','Asia/Shanghai','CNY','COMPLETED',1)");
        jdbc.update("INSERT INTO itinerary_execution_record(id,itinerary_id,actor_member_id,command_id,request_hash,place_name,experience,visited_at) VALUES(300,100,42,'00000000-0000-0000-0000-000000002500',?,'PRIVATE-PLACE','PRIVATE-EXPERIENCE','2026-10-01 02:00:00')", "a".repeat(64));
        CALLS.set(0);
    }
    @AfterAll static void close() { DB.close(); }
    @Test void completedOwnerCanReviewSaveAndPublishExactlyOnce() throws Exception {
        MockMvc owner=mvc(42);
        String gen="{\"commandId\":\"00000000-0000-0000-0000-000000002501\",\"selected\":[{\"visitId\":\"300\",\"publicDescription\":\"测试数据：湖边散步\"}]}";
        owner.perform(get("/web/itineraries/100/travelogues/commands/00000000-0000-0000-0000-000000002501")).andExpect(status().isOk()).andExpect(jsonPath("$.content.state").value("missing"));
        mvc(84).perform(get("/web/itineraries/100/travelogues/commands/00000000-0000-0000-0000-000000002501")).andExpect(status().isNotFound());
        mvc(84).perform(post("/web/itineraries/100/travelogues/generate").contentType(MediaType.APPLICATION_JSON).content(gen)).andExpect(status().isNotFound());
        String response=owner.perform(post("/web/itineraries/100/travelogues/generate").contentType(MediaType.APPLICATION_JSON).content(gen)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String id=json.readTree(response).path("content").path("id").asText();
        owner.perform(get("/web/itineraries/100/travelogues/commands/00000000-0000-0000-0000-000000002501")).andExpect(status().isOk()).andExpect(jsonPath("$.content.state").value("completed")).andExpect(jsonPath("$.content.draftId").value(id));
        owner.perform(post("/web/itineraries/100/travelogues/commands/00000000-0000-0000-0000-000000002501/cancel")).andExpect(status().isConflict());
        String cancelled=gen.replace("000000002501", "000000002508");
        owner.perform(post("/web/itineraries/100/travelogues/commands/00000000-0000-0000-0000-000000002508/cancel")).andExpect(status().isOk()).andExpect(jsonPath("$.content.state").value("cancelled"));
        owner.perform(post("/web/itineraries/100/travelogues/generate").contentType(MediaType.APPLICATION_JSON).content(cancelled)).andExpect(status().isBadRequest());
        assertEquals(1,CALLS.get()); assertTrue(sent.contains("湖边散步")); assertFalse(sent.contains("PRIVATE-PLACE")); assertFalse(sent.contains("PRIVATE-EXPERIENCE"));
        owner.perform(post("/web/itineraries/100/travelogues/generate").contentType(MediaType.APPLICATION_JSON).content(gen)).andExpect(status().isOk());
        assertEquals(1,CALLS.get());
        String concurrentGen=gen.replace("000000002501", "000000002503");
        var executor=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var start=new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.Callable<Integer> request=()->{ start.await(); return mvc(42).perform(post("/web/itineraries/100/travelogues/generate").contentType(MediaType.APPLICATION_JSON).content(concurrentGen)).andReturn().getResponse().getStatus(); };
            var first=executor.submit(request); var second=executor.submit(request); start.countDown();
            int one=first.get(), two=second.get(); assertTrue((one==200 && (two==200 || two==409)) || (two==200 && one==409)); assertEquals(2,CALLS.get());
        } finally { executor.shutdownNow(); }
        owner.perform(patch("/web/itineraries/100/travelogues/"+id).contentType(MediaType.APPLICATION_JSON).content("{\"commandId\":\"00000000-0000-0000-0000-000000002505\",\"version\":1,\"title\":\"测试标题\",\"content\":\"测试正文\"}")).andExpect(status().isOk());
        String edit="{\"commandId\":\"00000000-0000-0000-0000-000000002505\",\"version\":1,\"title\":\"测试标题\",\"content\":\"测试正文\"}";
        owner.perform(patch("/web/itineraries/100/travelogues/"+id).contentType(MediaType.APPLICATION_JSON).content(edit)).andExpect(status().isOk()).andExpect(jsonPath("$.content.version").value(2));
        owner.perform(patch("/web/itineraries/100/travelogues/"+id).contentType(MediaType.APPLICATION_JSON).content(edit.replace("测试正文", "不同内容"))).andExpect(status().isBadRequest());
        String category=jdbc.queryForObject("SELECT code FROM post_category WHERE enabled=1 LIMIT 1",String.class);
        String pub=json.writeValueAsString(java.util.Map.of("commandId","00000000-0000-0000-0000-000000002502","version",2,"confirmed",true,"category",category));
        assertTrue(publishedIds.after(0, 10).isEmpty());
        owner.perform(post("/web/itineraries/100/travelogues/"+id+"/publish").contentType(MediaType.APPLICATION_JSON).content(pub)).andExpect(status().isOk()).andExpect(jsonPath("$.content.postId").isNotEmpty());
        long publishedPost = jdbc.queryForObject("SELECT post_id FROM itinerary_travelogue_draft WHERE id=?", Long.class, Long.parseLong(id));
        assertEquals(List.of(publishedPost), publishedIds.after(0, 10));
        assertTrue(publishedIds.after(publishedPost, 10).isEmpty());
        assertEquals("测试标题", publicPosts.find(List.of(publishedPost)).get(0).title());
        var visibility = new TravelogueVisibility(publishedIds, publicPosts);
        var indexed = new PublicSearchDocument("travelogue", Long.toString(publishedPost), "过期标题", List.of());
        assertEquals("测试标题", visibility.current(List.of(indexed)).get(0).title());
        var rebuilt = new java.util.concurrent.atomic.AtomicReference<List<PublicSearchDocument>>();
        var rebuild = new DiscoveryRebuild(publications, publishedIds, publicPosts, rebuilt::set);
        rebuild.rebuild();
        assertEquals("测试正文", rebuilt.get().get(0).content());
        var attempts = new AtomicInteger();
        var recovered = new java.util.concurrent.atomic.AtomicReference<List<PublicSearchDocument>>();
        var retryable = new DiscoveryRebuild(publications, publishedIds, publicPosts, docs -> {
            if (attempts.getAndIncrement() == 0) throw new IllegalStateException("test index unavailable");
            recovered.set(docs);
        });
        var sync = new DiscoverySync(retryable);
        sync.reconcile();
        assertNull(recovered.get());
        sync.reconcile();
        assertEquals("测试正文", recovered.get().get(0).content());
        jdbc.update("UPDATE post SET status='2' WHERE id=?", publishedPost);
        assertTrue(publicPosts.find(List.of(publishedPost)).isEmpty());
        assertTrue(visibility.current(List.of(indexed)).isEmpty());
        rebuild.rebuild();
        assertTrue(rebuilt.get().isEmpty());
        jdbc.update("UPDATE post SET status='1' WHERE id=?", publishedPost);
        owner.perform(post("/web/itineraries/100/travelogues/"+id+"/publish").contentType(MediaType.APPLICATION_JSON).content(pub)).andExpect(status().isOk());
        owner.perform(patch("/web/itineraries/100/travelogues/"+id).contentType(MediaType.APPLICATION_JSON).content(edit)).andExpect(status().isOk()).andExpect(jsonPath("$.content.version").value(2));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM post WHERE user_id=42 AND title='测试标题'",Integer.class));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM itinerary_travelogue_source WHERE draft_id=?",Integer.class,Long.parseLong(id)));
        entered=new java.util.concurrent.CountDownLatch(1); release=new java.util.concurrent.CountDownLatch(1);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        String slow=gen.replace("000000002501", "000000002504");
        try {
            var generation=pool.submit(()->mvc(42).perform(post("/web/itineraries/100/travelogues/generate").contentType(MediaType.APPLICATION_JSON).content(slow)).andReturn().getResponse().getStatus());
            assertTrue(entered.await(4,java.util.concurrent.TimeUnit.SECONDS));
            owner.perform(get("/web/itineraries/100/travelogues/commands/00000000-0000-0000-0000-000000002504")).andExpect(status().isOk()).andExpect(jsonPath("$.content.state").value("pending"));
            owner.perform(post("/web/itineraries/100/travelogues/commands/00000000-0000-0000-0000-000000002504/cancel")).andExpect(status().isConflict());
            var update=pool.submit(()->jdbc.update("UPDATE itinerary SET version=version+1 WHERE id=100"));
            assertEquals(1,update.get(2,java.util.concurrent.TimeUnit.SECONDS));
            release.countDown();
            assertEquals(409,generation.get(5,java.util.concurrent.TimeUnit.SECONDS));
        } finally { release.countDown(); pool.shutdownNow(); entered=null; release=null; }
        jdbc.update("UPDATE itinerary_travelogue_command SET lease_until=DATE_SUB(CURRENT_TIMESTAMP(3), INTERVAL 1 SECOND) WHERE command_id='00000000-0000-0000-0000-000000002504'");
        owner.perform(post("/web/itineraries/100/travelogues/generate").contentType(MediaType.APPLICATION_JSON).content(slow)).andExpect(status().isOk());
        String failure=gen.replace("000000002501", "000000002506");
        FAIL.set(true);
        owner.perform(post("/web/itineraries/100/travelogues/generate").contentType(MediaType.APPLICATION_JSON).content(failure)).andExpect(status().isConflict());
        owner.perform(get("/web/itineraries/100/travelogues/commands/00000000-0000-0000-0000-000000002506")).andExpect(status().isOk()).andExpect(jsonPath("$.content.state").value("retryable"));
        owner.perform(post("/web/itineraries/100/travelogues/generate").contentType(MediaType.APPLICATION_JSON).content(failure.replace("湖边散步", "其他内容"))).andExpect(status().isBadRequest());
        owner.perform(post("/web/itineraries/100/travelogues/generate").contentType(MediaType.APPLICATION_JSON).content(failure)).andExpect(status().isOk());
        String abandoned=gen.replace("000000002501", "000000002507");
        entered=new java.util.concurrent.CountDownLatch(1); release=new java.util.concurrent.CountDownLatch(1);
        var heldRelease=release; var stalePool=java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var old=stalePool.submit(()->mvc(42).perform(post("/web/itineraries/100/travelogues/generate").contentType(MediaType.APPLICATION_JSON).content(abandoned)).andReturn().getResponse().getStatus());
            assertTrue(entered.await(4,java.util.concurrent.TimeUnit.SECONDS)); entered=null;
            jdbc.update("UPDATE itinerary_travelogue_command SET lease_until=DATE_SUB(CURRENT_TIMESTAMP(3), INTERVAL 1 SECOND) WHERE command_id='00000000-0000-0000-0000-000000002507'");
            owner.perform(post("/web/itineraries/100/travelogues/generate").contentType(MediaType.APPLICATION_JSON).content(abandoned)).andExpect(status().isOk());
            heldRelease.countDown(); assertEquals(409,old.get(5,java.util.concurrent.TimeUnit.SECONDS));
        } finally { heldRelease.countDown(); stalePool.shutdownNow(); entered=null; release=null; }
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM itinerary_travelogue_command WHERE command_id='00000000-0000-0000-0000-000000002507' AND draft_id IS NOT NULL",Integer.class));
    }
    MockMvc mvc(long actor) { return MockMvcBuilders.standaloneSetup(new TravelogueController(application,()->actor)).setControllerAdvice(new TravelogueExceptionHandler()).setMessageConverters(new MappingJackson2HttpMessageConverter(json)).build(); }
    @Configuration @EnableTransactionManagement(proxyTargetClass=true)
    @MapperScan("com.jiawa.lyw.mapper")
    @Import({ItineraryConfiguration.class,ItineraryCollaborationConfiguration.class,ItineraryExpenseConfiguration.class,ItineraryExecutionConfiguration.class,TravelogueConfiguration.class,com.jiawa.lyw.service.TraveloguePublishingConfiguration.class,PublicPostLookup.class})
    static class Config {
        @Bean static org.springframework.core.convert.ConversionService conversionService(){ return org.springframework.boot.convert.ApplicationConversionService.getSharedInstance(); }
        @Bean DataSource dataSource(){return new DriverManagerDataSource(DB.jdbcUrl(),DB.username(),DB.password());}
        @Bean SqlSessionFactoryBean sqlSessionFactory(DataSource ds) throws Exception { var f=new SqlSessionFactoryBean(); f.setDataSource(ds); f.setMapperLocations(new PathMatchingResourcePatternResolver().getResources("classpath*:mapper/**/*.xml")); var c=new org.apache.ibatis.session.Configuration(); c.setMapUnderscoreToCamelCase(true); f.setConfiguration(c); return f; }
        @Bean DataSourceTransactionManager transactionManager(DataSource ds){return new DataSourceTransactionManager(ds);}
        @Bean ObjectMapper objectMapper(){return new ObjectMapper().findAndRegisterModules();}
        @Bean Clock clock(){return Clock.systemUTC();}
        @Bean PostCategoryService categories(){return new PostCategoryService();}
        @Bean @Primary TravelogueGateway fakeGateway(ObjectMapper json) { return (actor,input)->{ try { sent=json.writeValueAsString(input); } catch(Exception e){throw new IllegalStateException(e);} CALLS.incrementAndGet(); if (FAIL.getAndSet(false)) throw new IllegalStateException("test failure"); if (entered != null) { entered.countDown(); try { release.await(10,java.util.concurrent.TimeUnit.SECONDS); } catch(InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); } } return new TravelogueGateway.Generated("测试数据：草稿","测试数据：AI 正文","run-test","model-test"); }; }
        @Bean MemberDirectoryApplicationService directory(){return new MemberDirectoryApplicationService(){ public Optional<MemberEntry> findVerifiedByEmail(String email){return Optional.empty();} public List<MemberEntry> findByIds(List<Long> ids){return ids.stream().map(id->new MemberEntry(id,"IT-TEST-#25")).toList();} };}
    }
}
