package com.jiawa.lyw.itinerarycollaboration.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CollaborationModelsTests {
    @Test
    void invitedMemberBecomesActiveOnlyAfterAcceptingTheInvitation() {
        assertEquals(
                CollaborationModels.MemberState.ACTIVE,
                CollaborationModels.MemberState.INVITED.accept()
        );
    }

    @Test
    void removedMemberCannotAcceptAnOldInvitationAgain() {
        CollaborationException exception = assertThrows(
                CollaborationException.class,
                () -> CollaborationModels.MemberState.REMOVED.accept()
        );

        assertEquals(CollaborationError.INVALID_MEMBER_STATE, exception.error());
    }
}
