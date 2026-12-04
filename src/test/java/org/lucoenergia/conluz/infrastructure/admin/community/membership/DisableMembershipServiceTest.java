package org.lucoenergia.conluz.infrastructure.admin.community.membership;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMembership;
import org.lucoenergia.conluz.domain.admin.community.CommunityNotFoundException;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.MembershipNotFoundException;
import org.lucoenergia.conluz.domain.admin.community.membership.DisableMembershipService;
import org.lucoenergia.conluz.domain.admin.community.get.GetCommunityRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.GetMembershipsRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.SetMembershipEnabledRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.lock.LockMembershipRepository;
import org.lucoenergia.conluz.domain.admin.user.lock.LockUserRepository;
import org.lucoenergia.conluz.domain.admin.user.token.OneTimeTokenPurpose;
import org.lucoenergia.conluz.domain.admin.user.token.RevokeOneTimeTokenService;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DisableMembershipServiceTest {

    private static final UUID COMMUNITY_ID = UUID.randomUUID();
    private static final UserId USER_ID = UserId.of(UUID.randomUUID());

    @Mock
    private GetCommunityRepository getCommunityRepository;
    @Mock
    private LockUserRepository lockUserRepository;
    @Mock
    private LockMembershipRepository lockMembershipRepository;
    @Mock
    private SetMembershipEnabledRepository setMembershipEnabledRepository;
    @Mock
    private GetMembershipsRepository getMembershipsRepository;
    @Mock
    private RevokeOneTimeTokenService revokeOneTimeTokenService;

    private DisableMembershipService service() {
        return new DisableMembershipServiceImpl(getCommunityRepository, lockUserRepository,
                lockMembershipRepository, setMembershipEnabledRepository, getMembershipsRepository,
                revokeOneTimeTokenService);
    }

    @Test
    @DisplayName("MEM-027 the member's membership is disabled once the user and the membership are locked, in that order")
    void theMembersMembershipIsDisabled_underTheLocks() {
        communityExists();
        when(lockUserRepository.lock(USER_ID)).thenReturn(true);
        when(lockMembershipRepository.lock(USER_ID, COMMUNITY_ID)).thenReturn(true);
        when(setMembershipEnabledRepository.setEnabled(COMMUNITY_ID, USER_ID, CommunityRole.COMMUNITY_MEMBER, false))
                .thenReturn(true);
        membershipExists(new CommunityMembership.Builder().withAcceptedAt(Instant.EPOCH).build());

        service().disable(COMMUNITY_ID, USER_ID);

        InOrder order = inOrder(lockUserRepository, lockMembershipRepository, setMembershipEnabledRepository);
        order.verify(lockUserRepository).lock(USER_ID);
        order.verify(lockMembershipRepository).lock(USER_ID, COMMUNITY_ID);
        order.verify(setMembershipEnabledRepository).setEnabled(COMMUNITY_ID, USER_ID, CommunityRole.COMMUNITY_MEMBER,
                false);
    }

    @Test
    @DisplayName("MEM-043 a pending membership's link is revoked after the membership is locked and disabled")
    void aPendingMembershipsLink_isRevokedUnderTheLocks() {
        communityExists();
        when(lockUserRepository.lock(USER_ID)).thenReturn(true);
        when(lockMembershipRepository.lock(USER_ID, COMMUNITY_ID)).thenReturn(true);
        when(setMembershipEnabledRepository.setEnabled(COMMUNITY_ID, USER_ID, CommunityRole.COMMUNITY_MEMBER, false))
                .thenReturn(true);
        membershipExists(new CommunityMembership.Builder().build());

        service().disable(COMMUNITY_ID, USER_ID);

        InOrder order = inOrder(lockUserRepository, lockMembershipRepository, setMembershipEnabledRepository,
                revokeOneTimeTokenService);
        order.verify(lockUserRepository).lock(USER_ID);
        order.verify(lockMembershipRepository).lock(USER_ID, COMMUNITY_ID);
        order.verify(setMembershipEnabledRepository).setEnabled(COMMUNITY_ID, USER_ID, CommunityRole.COMMUNITY_MEMBER,
                false);
        order.verify(revokeOneTimeTokenService).revokeForMembership(USER_ID, COMMUNITY_ID,
                OneTimeTokenPurpose.INVITATION);
    }

    @Test
    @DisplayName("MEM-043 an accepted membership has no link to revoke")
    void anAcceptedMembership_hasNoLinkToRevoke() {
        communityExists();
        when(lockUserRepository.lock(USER_ID)).thenReturn(true);
        when(lockMembershipRepository.lock(USER_ID, COMMUNITY_ID)).thenReturn(true);
        when(setMembershipEnabledRepository.setEnabled(COMMUNITY_ID, USER_ID, CommunityRole.COMMUNITY_MEMBER, false))
                .thenReturn(true);
        membershipExists(new CommunityMembership.Builder().withAcceptedAt(Instant.EPOCH).build());

        service().disable(COMMUNITY_ID, USER_ID);

        verifyNoInteractions(revokeOneTimeTokenService);
    }

    @Test
    @DisplayName("MEM-027 a membership that is not a member's is not found")
    void aMembershipOfAnotherRole_isNotFound() {
        communityExists();
        when(lockUserRepository.lock(USER_ID)).thenReturn(true);
        when(lockMembershipRepository.lock(USER_ID, COMMUNITY_ID)).thenReturn(true);
        when(setMembershipEnabledRepository.setEnabled(COMMUNITY_ID, USER_ID, CommunityRole.COMMUNITY_MEMBER, false))
                .thenReturn(false);

        assertThrows(MembershipNotFoundException.class, () -> service().disable(COMMUNITY_ID, USER_ID));
    }

    @Test
    void aUserWithoutAMembershipThere_isNotFound_andNothingIsWritten() {
        communityExists();
        when(lockUserRepository.lock(USER_ID)).thenReturn(true);
        when(lockMembershipRepository.lock(USER_ID, COMMUNITY_ID)).thenReturn(false);

        assertThrows(MembershipNotFoundException.class, () -> service().disable(COMMUNITY_ID, USER_ID));

        verifyNoInteractions(setMembershipEnabledRepository);
    }

    @Test
    void anUnknownCommunity_isNotFound_andNothingIsLocked() {
        when(getCommunityRepository.findById(COMMUNITY_ID)).thenReturn(Optional.empty());

        assertThrows(CommunityNotFoundException.class, () -> service().disable(COMMUNITY_ID, USER_ID));

        verifyNoInteractions(lockUserRepository, lockMembershipRepository, setMembershipEnabledRepository);
    }

    private void membershipExists(CommunityMembership membership) {
        when(getMembershipsRepository.findByUserIdAndCommunityId(USER_ID.getId(), COMMUNITY_ID))
                .thenReturn(Optional.of(membership));
    }

    private void communityExists() {
        when(getCommunityRepository.findById(COMMUNITY_ID))
                .thenReturn(Optional.of(new Community.Builder().withId(COMMUNITY_ID).build()));
    }
}
