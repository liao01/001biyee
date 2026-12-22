package com.jiawa.lyw;

import com.jiawa.lyw.itinerary.api.ItineraryController;
import com.jiawa.lyw.itinerarycollaboration.api.ItineraryCollaborationController;
import com.jiawa.lyw.travelogue.api.TravelogueController;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class MobileUpdateMappingTests {
    @ParameterizedTest
    @ValueSource(strings = {
        "/web/itineraries/1", "/web/itineraries/1/items/2",
        "/web/itineraries/1/members/2", "/web/itinerary-collaboration-notifications/3/read",
        "/web/itineraries/1/travelogues/4"
    })
    void mobilePostAndPatchUseSameHandler(String path) throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(mock(ItineraryController.class),
                mock(ItineraryCollaborationController.class), mock(TravelogueController.class)).build();
        var routes = mvc.getDispatcherServlet().getWebApplicationContext().getBean(RequestMappingHandlerMapping.class);
        var original = routes.getHandler(new MockHttpServletRequest("PATCH", path));
        var mobile = routes.getHandler(new MockHttpServletRequest("POST", path));
        assertNotNull(original);
        assertNotNull(mobile);
        assertEquals(original.getHandler(), mobile.getHandler());
    }
}
