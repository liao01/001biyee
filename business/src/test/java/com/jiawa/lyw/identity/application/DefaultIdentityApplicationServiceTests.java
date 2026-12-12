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
    void publicationRequiresLockedActiveVerifiedAccount() {
        IdentityMapper mapper = mock(IdentityMapper.class);
        var service = new DefaultIdentityApplicationService(mapper, null, null, null, null, null, null);
        when(mapper.findAccountByIdForUpdate(7L)).thenReturn(
                new com.jiawa.lyw.identity.domain.MemberAccount(7, "x", java.time.Instant.now(), null, null, "", com.jiawa.lyw.identity.domain.MemberAccount.AccountStatus.ACTIVE),
                new com.jiawa.lyw.identity.domain.MemberAccount(7, "x", java.time.Instant.now(), null, null, "", com.jiawa.lyw.identity.domain.MemberAccount.AccountStatus.DISABLED),
                new com.jiawa.lyw.identity.domain.MemberAccount(7, "x", null, null, null, "", com.jiawa.lyw.identity.domain.MemberAccount.AccountStatus.ACTIVE));
        service.requireActiveForPublication(7);
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> service.requireActiveForPublication(7));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> service.requireActiveForPublication(7));
    }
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

    @Test
    void resolvesOnlyRequestedMemberIdsAndDisplayNamesForAnAuthorizedProjection() {
        IdentityMapper mapper = mock(IdentityMapper.class);
        when(mapper.findProfilesByIds(java.util.List.of(42L, 88L))).thenReturn(java.util.List.of(
                new MemberProfile(42L, "负责人"), new MemberProfile(88L, "旅伴")
        ));

        assertEquals(java.util.List.of(
                        new MemberDirectoryApplicationService.MemberEntry(42L, "负责人"),
                        new MemberDirectoryApplicationService.MemberEntry(88L, "旅伴")
                ),
                service(mapper).findByIds(java.util.Arrays.asList(42L, null, 88L, 42L)));
        verify(mapper).findProfilesByIds(java.util.List.of(42L, 88L));
    }

    private static MemberDirectoryApplicationService service(IdentityMapper mapper) {
        return new DefaultIdentityApplicationService(mapper, null, null, null, null, null, null);
    }
}
