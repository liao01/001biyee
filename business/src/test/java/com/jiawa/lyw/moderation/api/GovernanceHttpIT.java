package com.jiawa.lyw.moderation.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.context.LoginMemberContext;
import com.jiawa.lyw.context.LoginUserContext;
import com.jiawa.lyw.identity.application.MemberPublicationAuthorization;
import com.jiawa.lyw.moderation.application.*;
import com.jiawa.lyw.moderation.infrastructure.*;
import com.jiawa.lyw.resp.MemberLoginResp;
import com.jiawa.lyw.resp.UserLoginResp;
import com.jiawa.lyw.service.CommunityReportSource;
import com.jiawa.lyw.support.MySqlIntegrationDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import javax.sql.DataSource;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = GovernanceHttpIT.Config.class)
class GovernanceHttpIT {
    static final MySqlIntegrationDatabase DATABASE = new MySqlIntegrationDatabase();
    @Autowired GovernanceController controller;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired ModerationVisibility visibility;
    @Autowired ModerationReviewService review;
    @Autowired GovernanceService governance;
    MockMvc mvc;
    static Instant now = Instant.parse("2026-12-12T04:00:00Z");

    @Configuration
    @EnableTransactionManagement(proxyTargetClass = true)
    @Import({ModerationConfiguration.class, GovernanceController.class, GovernanceService.class,
            GovernanceStore.class, CommunityReportSource.class})
    static class Config {
        @Bean DataSource dataSource() { return new DriverManagerDataSource(DATABASE.jdbcUrl(), DATABASE.username(), DATABASE.password()); }
        @Bean JdbcTemplate jdbcTemplate(DataSource source) { return new JdbcTemplate(source); }
        @Bean DataSourceTransactionManager transactionManager(DataSource source) { return new DataSourceTransactionManager(source); }
        @Bean ObjectMapper objectMapper() { return new ObjectMapper().findAndRegisterModules(); }
        @Bean MemberPublicationAuthorization authorization() { return ignored -> { }; }
        @Bean com.jiawa.lyw.travelogue.application.PublishedTravelogueCommand links() { return id -> Optional.empty(); }
        @Bean Clock clock() { return new Clock() {
            public ZoneId getZone() { return ZoneOffset.UTC; }
            public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
            public Instant instant() { return now; }
        }; }
    }

    @AfterAll static void cleanup() { DATABASE.close(); }
    @AfterEach void clear() { LoginMemberContext.removeMember(); LoginUserContext.removeUser(); }
    void member(long id) {
        clear();
        var user = new MemberLoginResp(); user.setId(id); LoginMemberContext.setMember(user);
    }
    void admin(long id) {
        clear();
        var user = new UserLoginResp(); user.setId(id); LoginUserContext.setUser(user);
    }
    void send(String path, Map<String, ?> payload, int code) throws Exception {
        mvc.perform(post(path).contentType("application/json").content(json.writeValueAsBytes(payload)))
                .andExpect(status().is(code));
    }

    @Test void oneReportPerPublicRevisionAndOnlyAdminsSeeEvidence() throws Exception {
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
        jdbc.update("INSERT INTO member(id,name) VALUES(30,'测试数据-作者'),(31,'测试数据-举报人'),(32,'测试数据-旁观者')");
        jdbc.update("INSERT INTO `user`(id,login_name,password) VALUES(7,'IT-TEST-30-admin','test'),(8,'IT-TEST-30-other','test')");
        jdbc.update("INSERT INTO post(id,user_id,title,content,status) VALUES(300,30,'测试数据-帖子','测试数据-正文','1')");
        jdbc.update("INSERT INTO comment(id,post_id,user_id,content) VALUES(301,300,30,'测试数据-原始内容')");
        var report = UUID.randomUUID();
        String reports = "/web/governance/reports";
        var payload = Map.of("commandId", report, "commentId", "301", "reason", "测试数据-举报详情");
        send(reports, payload, 401);
        member(31);
        send(reports, payload, 204);
        send(reports, payload, 204);
        send(reports, Map.of("commandId", UUID.randomUUID(), "commentId", "301", "reason", "重复举报"), 409);
        send(reports, Map.of("commandId", UUID.randomUUID(), "commentId", "301", "reason", " "), 400);
        String queue = "/admin/governance/requests";
        mvc.perform(get(queue)).andExpect(status().isUnauthorized());
        admin(7);
        mvc.perform(get(queue)).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(report.toString()));
        mvc.perform(get(queue + "/" + report)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.content").value("测试数据-原始内容"))
                .andExpect(jsonPath("$.content.risk").value("风险未知"))
                .andExpect(jsonPath("$.content.timeline[1].reason").value("测试数据-举报详情"));
        var decision = UUID.randomUUID();
        var restrict = Map.of("commandId",decision,"outcome","RESTRICT","reason","测试数据-限制");
        send(queue+"/"+report+"/resolution",restrict,204);
        send(queue+"/"+report+"/resolution",restrict,204);
        var revision = Map.of("301",new ModerationVisibility.CommentVersion("测试数据-原始内容",0));
        assertTrue(visibility.hiddenComments(revision).contains("301"));
        member(31);
        var inbox = "/web/governance/notices";
        mvc.perform(get(inbox)).andExpect(jsonPath("$.content[0].outcome").value("限制"));
        var appeal=UUID.randomUUID();
        var appealBody=Map.of("commandId",appeal,"reason","测试数据-申诉");
        var appeals="/web/governance/decisions/"+decision+"/appeals";
        send(appeals,appealBody,409);
        member(30);
        mvc.perform(get(inbox)).andExpect(jsonPath("$.content[0].canAppeal").value(true));
        send(appeals,appealBody,204);
        send(appeals,appealBody,204);
        send(appeals,Map.of("commandId",UUID.randomUUID(),"reason","重复申诉"),409);
        admin(7);
        var caseId=governance.evidence(appeal,7).caseId();
        assertThrows(IllegalStateException.class,()->review.decide(7,UUID.randomUUID(),caseId,
                ModerationReviewService.Action.APPROVE,"不能从一般审核直接干预正在复核的申诉"));
        var restore=Map.of("commandId",UUID.randomUUID(),"outcome","OVERTURN","reason","测试数据-撤销");
        send(queue+"/"+appeal+"/resolution",restore,409);
        admin(8);
        send(queue+"/"+appeal+"/resolution",restore,204);
        assertTrue(visibility.hiddenComments(revision).isEmpty());
        mvc.perform(get(queue+"/"+report)).andExpect(jsonPath("$.content.timeline.length()").value(7))
                .andExpect(jsonPath("$.content.timeline[1].commandId").value(report.toString()))
                .andExpect(jsonPath("$.content.timeline[2].commandId").value(decision.toString()))
                .andExpect(jsonPath("$.content.timeline[4].commandId").value(appeal.toString()));

        member(32);
        UUID postReport=UUID.randomUUID();
        send(reports, Map.of("commandId",postReport,"postId","300","reason","测试数据-帖子举报"),204);
        admin(7);
        var deletion=UUID.randomUUID();
        send(queue+"/"+postReport+"/resolution",Map.of("commandId",deletion,"outcome","DELETE","reason","测试数据-删除"),204);
        var removedAppeal=UUID.randomUUID();
        member(30);
        send("/web/governance/decisions/"+deletion+"/appeals",Map.of("commandId",removedAppeal,"reason","测试数据-申诉删除"),204);
        admin(8);
        send(queue+"/"+removedAppeal+"/resolution",Map.of("commandId",UUID.randomUUID(),"outcome","OVERTURN","reason","测试数据-允许重新提交"),204);
        member(32);
        send(reports, Map.of("commandId",UUID.randomUUID(),"postId","300","reason","删除后不能举报"),409);
        jdbc.update("INSERT INTO post(id,user_id,title,content,status) VALUES(302,30,'测试数据-过期','测试数据-正文','1')");
        UUID expiryReport=UUID.randomUUID();
        send(reports, Map.of("commandId",expiryReport,"postId","302","reason","测试数据-期限"),204);
        admin(7);
        var expiry=UUID.randomUUID();
        send(queue+"/"+expiryReport+"/resolution",Map.of("commandId",expiry,"outcome","RESTRICT","reason","测试数据-限制"),204);
        member(30);
        now=now.plus(Duration.ofDays(7));
        send("/web/governance/decisions/"+expiry+"/appeals",Map.of("commandId",UUID.randomUUID(),"reason","逾期"),409);
        mvc.perform(get(inbox)).andExpect(jsonPath("$.content[?(@.canAppeal==true)]").isEmpty());
    }
}
