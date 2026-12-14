package com.jiawa.lyw.itinerary.infrastructure;

import com.jiawa.lyw.itinerary.application.CollaborativeItineraryAccessPolicy;
import com.jiawa.lyw.itinerary.application.ItineraryMemberAccessResolver;
import com.jiawa.lyw.itinerary.application.OwnerOnlyItineraryAccessPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ItineraryConfigurationTests {
    @Test
    void productionConfigurationUsesTheCollaborationResolverWhenItIsAvailable() {
        ItineraryMemberAccessResolver resolver = mock(ItineraryMemberAccessResolver.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<ItineraryMemberAccessResolver> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(resolver);

        assertInstanceOf(CollaborativeItineraryAccessPolicy.class,
                new ItineraryConfiguration().itineraryAccessPolicy(provider));
    }

    @Test
    void isolatedItineraryTestsRetainOwnerOnlyFallbackWithoutTheCollaborationModule() {
        @SuppressWarnings("unchecked")
        ObjectProvider<ItineraryMemberAccessResolver> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);

        assertInstanceOf(OwnerOnlyItineraryAccessPolicy.class,
                new ItineraryConfiguration().itineraryAccessPolicy(provider));
    }
}
