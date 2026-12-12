package com.jiawa.lyw.recommendation.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.itinerary.application.DefaultItineraryApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryCommandHasher;
import com.jiawa.lyw.itinerary.application.OwnerOnlyItineraryAccessPolicy;
import com.jiawa.lyw.itinerary.infrastructure.ItineraryMapper;
import com.jiawa.lyw.itinerary.infrastructure.MyBatisItineraryRepository;
import com.jiawa.lyw.recommendation.application.PreferenceService;
import com.jiawa.lyw.recommendation.application.RecommendationService;
import com.jiawa.lyw.recommendation.domain.TravelPreferences;
import com.jiawa.lyw.recommendation.infrastructure.JdbcPreferenceRepository;
import com.jiawa.lyw.recommendation.infrastructure.PublicRecommendationSource;
import com.jiawa.lyw.service.PublicRecommendationPostLookup;
import com.jiawa.lyw.service.PublicPostSignals;
import com.jiawa.lyw.support.MySqlIntegrationDatabase;
import com.jiawa.lyw.travelogue.application.PublishedTravelogueIds;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RecommendationHttpIT {
    @Test
    void preferencesChangeOrderingOfRealPublicMysqlCandidates() throws Exception {
        try (var database = new MySqlIntegrationDatabase()) {
            var source = new DriverManagerDataSource(database.jdbcUrl(), database.username(), database.password());
            var jdbc = new JdbcTemplate(source);
            jdbc.update("INSERT INTO member (id,name) VALUES (27,'测试数据-推荐会员')");
            for (int i=1; i<=2; i++) {
                String city = i==1 ? "北京" : "杭州";
                jdbc.update("INSERT INTO itinerary (id,owner_member_id,title,start_date,end_date,time_zone,base_currency,status,version) "
                        + "VALUES (?,27,?,'2026-12-01','2026-12-02','Asia/Shanghai','CNY','PLANNED',1)", i, "测试数据-"+city);
                String plan = """
                        {"title":"测试数据-%s","startDate":"2026-12-01","endDate":"2026-12-02",
                         "timeZone":"Asia/Shanghai","baseCurrency":"CNY",
                         "destinations":[{"name":"%s","countryCode":"CN","timeZone":"Asia/Shanghai"}],"days":[]}
                        """.formatted(city, city);
                jdbc.update("INSERT INTO itinerary_publication (itinerary_id,public_id,published_at,public_plan) VALUES (?,?,CURRENT_TIMESTAMP(3),?)",
                        i, "00000000-0000-0000-0000-00000000000"+i, plan);
            }
            var factoryBean = new SqlSessionFactoryBean(); factoryBean.setDataSource(source);
            factoryBean.setMapperLocations(new PathMatchingResourcePatternResolver().getResources("classpath:mapper/itinerary/*.xml"));
            var configuration = new org.apache.ibatis.session.Configuration(); configuration.setMapUnderscoreToCamelCase(true);
            factoryBean.setConfiguration(configuration);
            try (var session = factoryBean.getObject().openSession()) {
                var repository = new MyBatisItineraryRepository(session.getMapper(ItineraryMapper.class));
                var publications = new DefaultItineraryApplicationService(repository, new OwnerOnlyItineraryAccessPolicy(),
                        () -> 99L, new ItineraryCommandHasher(), Clock.systemUTC());
                PublishedTravelogueIds links = new PublishedTravelogueIds() {
                    public List<Long> after(long id, int limit) { return List.of(); }
                    public List<Long> linked(List<Long> ids) { return List.of(); }
                };
                var preferences = new PreferenceService(new JdbcPreferenceRepository(jdbc, new ObjectMapper()));
                var candidates = new PublicRecommendationSource(publications, links, new PublicRecommendationPostLookup(jdbc), new PublicPostSignals(jdbc));
                var mvc = MockMvcBuilders.standaloneSetup(new RecommendationController(new RecommendationService(preferences, candidates), () -> 27L))
                        .setControllerAdvice(new PreferenceExceptionHandler()).build();
                preferences.save(27, new TravelPreferences(Set.of("杭州"), null, null, null, Set.of()));
                mvc.perform(get("/web/recommendations")) .andExpect(status().isOk())
                        .andExpect(header().string("Cache-Control", "no-store"))
                        .andExpect(jsonPath("$.content.items[0].title").value("杭州"))
                        .andExpect(jsonPath("$.content.items[0].reasons[0]").value("符合你的目的地偏好"));
                preferences.save(27, new TravelPreferences(Set.of("北京"), null, null, null, Set.of()));
                mvc.perform(get("/web/recommendations")) .andExpect(status().isOk())
                        .andExpect(jsonPath("$.content.items[0].title").value("北京"));
                for (int i=3; i<=102; i++) {
                    String city = i == 102 ? "福州" : "测试城市"+i;
                    jdbc.update("INSERT INTO itinerary (id,owner_member_id,title,start_date,end_date,time_zone,base_currency,status,version) "
                            + "VALUES (?,27,?,'2026-12-01','2026-12-02','Asia/Shanghai','CNY','PLANNED',1)", i, "测试数据-"+city);
                    String plan = """
                            {"title":"测试数据-%s","startDate":"2026-12-01","endDate":"2026-12-02",
                             "timeZone":"Asia/Shanghai","baseCurrency":"CNY",
                             "destinations":[{"name":"%s","countryCode":"CN","timeZone":"Asia/Shanghai"}],"days":[]}
                            """.formatted(city, city);
                    jdbc.update("INSERT INTO itinerary_publication (itinerary_id,public_id,published_at,public_plan) VALUES (?,?,CURRENT_TIMESTAMP(3),?)",
                            i, "00000000-0000-0000-0000-"+String.format("%012d",i), plan);
                }
                session.clearCache();
                preferences.save(27, new TravelPreferences(Set.of("福州"), null, null, null, Set.of()));
                mvc.perform(get("/web/recommendations")) .andExpect(status().isOk())
                        .andExpect(jsonPath("$.content.items[0].title").value("福州"));
                jdbc.update("DELETE FROM itinerary_publication WHERE itinerary_id=102");
                session.clearCache();
                String response = mvc.perform(get("/web/recommendations")).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
                org.junit.jupiter.api.Assertions.assertFalse(response.contains("福州"));
            }
        }
    }

    @Test
    void popularityUsesThresholdedDistinctActorsWithoutReturningIdentity() throws Exception {
        try (var database = new MySqlIntegrationDatabase()) {
            var jdbc = new JdbcTemplate(new DriverManagerDataSource(database.jdbcUrl(), database.username(), database.password()));
            for (int i=1; i<=6; i++) jdbc.update("INSERT INTO member (id,name) VALUES (?,?)", i, "测试数据-热度-"+i);
            jdbc.update("INSERT INTO post (id,user_id,title,status) VALUES (27,1,'测试数据-公开游记','1')");
            for (int i=1; i<=4; i++) jdbc.update("INSERT INTO user_action (user_id,post_id,action_type) VALUES (?,27,'like')", i);
            var signals = new PublicPostSignals(jdbc);
            org.junit.jupiter.api.Assertions.assertTrue(signals.popularity(List.of(27L)).isEmpty());
            jdbc.update("INSERT INTO user_action (user_id,post_id,action_type) VALUES (5,27,'favorite')");
            org.junit.jupiter.api.Assertions.assertEquals(25, signals.popularity(List.of(27L)).get(27L));
        }
    }

    @Test
    void communityPublicProjectionTruncatesTextAndExcludesPrivatePosts() throws Exception {
        try (var database = new MySqlIntegrationDatabase()) {
            var jdbc = new JdbcTemplate(new DriverManagerDataSource(database.jdbcUrl(), database.username(), database.password()));
            jdbc.update("INSERT INTO member (id,name) VALUES (27,'测试数据-作者')");
            jdbc.update("INSERT INTO post (id,user_id,title,content,status) VALUES (27,27,'测试数据-公开',REPEAT('测',5000),'1'), (28,27,'测试数据-私密','隐藏内容','0')");
            var posts = new com.jiawa.lyw.service.PublicRecommendationPostLookup(jdbc).find(List.of(27L, 28L));
            org.junit.jupiter.api.Assertions.assertEquals(1, posts.size());
            org.junit.jupiter.api.Assertions.assertEquals(27L, posts.get(0).id());
            org.junit.jupiter.api.Assertions.assertEquals(2000, posts.get(0).content().length());
        }
    }
}
