package org.lucoenergia.conluz.infrastructure.admin.community.membership;

import org.lucoenergia.conluz.domain.admin.community.CommunityNotFoundException;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.MembershipNotFoundException;
import org.lucoenergia.conluz.domain.admin.community.get.GetCommunityRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.DisableMembershipService;
import org.lucoenergia.conluz.domain.admin.community.membership.GetMembershipsRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.SetMembershipEnabledRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.lock.LockMembershipRepository;
import org.lucoenergia.conluz.domain.admin.user.lock.LockUserRepository;
import org.lucoenergia.conluz.domain.admin.user.token.OneTimeTokenPurpose;
import org.lucoenergia.conluz.domain.admin.user.token.RevokeOneTimeTokenService;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@Transactional
public class DisableMembershipServiceImpl implements DisableMembershipService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DisableMembershipServiceImpl.class);

    private final GetCommunityRepository getCommunityRepository;
    private final LockUserRepository lockUserRepository;
    private final LockMembershipRepository lockMembershipRepository;
    private final SetMembershipEnabledRepository setMembershipEnabledRepository;
    private final GetMembershipsRepository getMembershipsRepository;
    private final RevokeOneTimeTokenService revokeOneTimeTokenService;

    public DisableMembershipServiceImpl(GetCommunityRepository getCommunityRepository,
                                        LockUserRepository lockUserRepository,
                                        LockMembershipRepository lockMembershipRepository,
                                        SetMembershipEnabledRepository setMembershipEnabledRepository,
                                        GetMembershipsRepository getMembershipsRepository,
                                        RevokeOneTimeTokenService revokeOneTimeTokenService) {
        this.getCommunityRepository = getCommunityRepository;
        this.lockUserRepository = lockUserRepository;
        this.lockMembershipRepository = lockMembershipRepository;
        this.setMembershipEnabledRepository = setMembershipEnabledRepository;
        this.getMembershipsRepository = getMembershipsRepository;
        this.revokeOneTimeTokenService = revokeOneTimeTokenService;
    }

    @Override
    public void disable(UUID communityId, UserId userId) {
        getCommunityRepository.findById(communityId)
                .orElseThrow(() -> new CommunityNotFoundException(communityId));

        // Lock order: user row, then membership row, as sending an invitation takes them, so a send never sees the
        // state half-way through a change. The role is checked again under the lock: it may have changed since the
        // request was authorized
        if (!lockUserRepository.lock(userId) || !lockMembershipRepository.lock(userId, communityId)
                || !setMembershipEnabledRepository.setEnabled(communityId, userId, CommunityRole.COMMUNITY_MEMBER,
                false)) {
            throw new MembershipNotFoundException(communityId, userId.getId());
        }
        // A disabled membership keeps no usable link (MEM-043): its token rows are taken after the membership lock
        boolean invitationRevoked = getMembershipsRepository.findByUserIdAndCommunityId(userId.getId(), communityId)
                .orElseThrow(() -> new MembershipNotFoundException(communityId, userId.getId()))
                .acceptsInvitations()
                && revokeOneTimeTokenService.revokeForMembership(userId, communityId, OneTimeTokenPurpose.INVITATION);

        LOGGER.info("Membership disabled: userId={}, communityId={}, invitationRevoked={}", userId.getId(), communityId,
                invitationRevoked);
    }
}
