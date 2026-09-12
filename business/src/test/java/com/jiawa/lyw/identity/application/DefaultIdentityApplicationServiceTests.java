package com.jiawa.lyw.identity.application;

import com.jiawa.lyw.identity.domain.MemberProfile;
import com.jiawa.lyw.identity.infrastructure.IdentityMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DefaultIdentityApplicationServiceTests {
    @Test
    void exposesOnlyTheVerifiedInviteeDisplayProfileForNormalizedEmail() {
        IdentityMapper mapper = mock(IdentityMapper.class);
        when(mapper.findVerifiedProfileByEmail("invitee@example.com"))
                .thenReturn(new MemberProfile(88L, "旅伴"));
        MemberDirectoryApplicationService directory = service(mapper);

        assertEquals(
                new MemberDirectoryApplicationService.MemberEntry(88L, "旅伴"),
                directory.findVerifiedByEmail(" Invitee@Example.COM ").orElseThrow()
        );
        verify(mapper).findVerifiedProfileByEmail("invitee@example.com");
    }

    @Test
    void doesNotQueryTheDirectoryForABlankInviteeEmail() {
        IdentityMapper mapper = mock(IdentityMapper.class);

        assertTrue(service(mapper).findVerifiedByEmail(" ").isEmpty());

        verifyNoInteractions(mapper);
    }

    private static MemberDirectoryApplicationService service(IdentityMapper mapper) {
        return new DefaultIdentityApplicationService(mapper, null, null, null, null, null, null);
    }
}
