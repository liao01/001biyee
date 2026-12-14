package com.jiawa.lyw.travelogue.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.identity.application.CurrentMemberProvider;
import com.jiawa.lyw.travelogue.application.TravelogueApplication;
import com.jiawa.lyw.travelogue.domain.TravelogueDraft;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TravelogueControllerTests {
    @Test
    void generationReturnsPrivateDraftWithoutPublishing() throws Exception {
        var service = mock(TravelogueApplication.class);
        when(service.generate(eq(42L), eq(100L), any(), any()))
                .thenReturn(new TravelogueDraft(101, 100, 42, "标题", "正文", "run", "model", 1, null));
        CurrentMemberProvider current = () -> 42L;
        var mvc = MockMvcBuilders.standaloneSetup(new TravelogueController(service, current, ids -> java.util.Set.of()))
                .setMessageConverters(new org.springframework.http.converter.json.MappingJackson2HttpMessageConverter(
                        new ObjectMapper().findAndRegisterModules())).build();

        mvc.perform(post("/web/itineraries/100/travelogues/generate").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"commandId":"00000000-0000-0000-0000-000000000001",
                                 "selected":[{"visitId":"77","publicDescription":"漫步公园"}]}
                                """))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content.id").value("101"))
                .andExpect(jsonPath("$.content.publiclyVisible").value(false))
                .andExpect(jsonPath("$.content.postId").doesNotExist());
    }
}
