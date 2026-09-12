package com.jiawa.lyw.itinerary.application;

import com.jiawa.lyw.itinerary.domain.ItineraryError;
import com.jiawa.lyw.itinerary.domain.ItineraryException;
import org.junit.jupiter.api.Test;

import static com.jiawa.lyw.itinerary.application.ItineraryMemberAccessResolver.Access.EDITOR;
import static com.jiawa.lyw.itinerary.application.ItineraryMemberAccessResolver.Access.NONE;
import static com.jiawa.lyw.itinerary.application.ItineraryMemberAccessResolver.Access.READER;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CollaborativeItineraryAccessPolicyTests {
    private static final long ITINERARY_ID = 701L;
    private static final long OWNER_ID = 42L;

    @Test
    void ownerKeepsReadAndEditAccessWhenNoMembershipRecordExists() {
        ItineraryAccessPolicy policy = policy((itineraryId, memberId) -> NONE);

        assertDoesNotThrow(() -> policy.assertCanRead(OWNER_ID, ITINERARY_ID, OWNER_ID));
        assertDoesNotThrow(() -> policy.assertCanEdit(OWNER_ID, ITINERARY_ID, OWNER_ID));
    }

    @Test
    void readerCanReadButCannotEditTheItinerary() {
        ItineraryAccessPolicy policy = policy((itineraryId, memberId) -> READER);

        assertDoesNotThrow(() -> policy.assertCanRead(7L, ITINERARY_ID, OWNER_ID));
        assertNotFound(() -> policy.assertCanEdit(7L, ITINERARY_ID, OWNER_ID));
    }

    @Test
    void editorCanReadAndEditTheItinerary() {
        ItineraryAccessPolicy policy = policy((itineraryId, memberId) -> EDITOR);

        assertDoesNotThrow(() -> policy.assertCanRead(8L, ITINERARY_ID, OWNER_ID));
        assertDoesNotThrow(() -> policy.assertCanEdit(8L, ITINERARY_ID, OWNER_ID));
    }

    @Test
    void inactiveMemberGetsTheSameNotFoundResponseAsAnUnknownItinerary() {
        ItineraryAccessPolicy policy = policy((itineraryId, memberId) -> NONE);

        assertNotFound(() -> policy.assertCanRead(9L, ITINERARY_ID, OWNER_ID));
        assertNotFound(() -> policy.assertCanEdit(9L, ITINERARY_ID, OWNER_ID));
    }

    private static ItineraryAccessPolicy policy(ItineraryMemberAccessResolver resolver) {
        return new CollaborativeItineraryAccessPolicy(resolver);
    }

    private static void assertNotFound(org.junit.jupiter.api.function.Executable action) {
        ItineraryException exception = assertThrows(ItineraryException.class, action);
        assertEquals(ItineraryError.ITINERARY_NOT_FOUND, exception.error());
    }
}
