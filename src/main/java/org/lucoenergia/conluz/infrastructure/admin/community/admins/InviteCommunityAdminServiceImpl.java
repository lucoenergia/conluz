package org.lucoenergia.conluz.infrastructure.admin.community.admins;

import org.lucoenergia.conluz.domain.admin.community.CommunityMembership;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.admins.CommunityAdmin;
import org.lucoenergia.conluz.domain.admin.community.admins.InviteCommunityAdminService;
import org.lucoenergia.conluz.domain.admin.community.admins.notification.AdminChangeActor;
import org.lucoenergia.conluz.domain.admin.community.admins.notification.CommunityAdminChange;
import org.lucoenergia.conluz.domain.admin.community.admins.notification.CommunityAdminChangeNotifier;
import org.lucoenergia.conluz.domain.admin.community.membership.MemberRecord;
import org.lucoenergia.conluz.domain.admin.community.membership.register.RegisteredMember;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.UserPersonalId;
import org.lucoenergia.conluz.infrastructure.admin.community.membership.invitation.InvitationSending;
import org.lucoenergia.conluz.infrastructure.admin.community.membership.register.MembershipRegistration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.UUID;

@Service
@Transactional
public class InviteCommunityAdminServiceImpl implements InviteCommunityAdminService {

    private static final Logger LOGGER = LoggerFactory.getLogger(InviteCommunityAdminServiceImpl.class);

    private final MembershipRegistration registration;
    private final InvitationSending sending;
    private final CommunityAdminChangeNotifier notifier;
    private final GetSupplyRepository getSupplyRepository;

    public InviteCommunityAdminServiceImpl(MembershipRegistration registration, InvitationSending sending,
                                           CommunityAdminChangeNotifier notifier,
                                           GetSupplyRepository getSupplyRepository) {
        this.registration = registration;
        this.sending = sending;
        this.notifier = notifier;
        this.getSupplyRepository = getSupplyRepository;
    }

    @Override
    public CommunityAdmin invite(UUID communityId, UserId invitedBy, UserPersonalId personalId, MemberRecord record) {
        // Before anything is created: an admin who is registered but cannot be sent the invitation would be left
        // pending with no way in
        sending.requireAvailable();

        RegisteredMember registered = registration.register(communityId, invitedBy, personalId, record,
                CommunityRole.COMMUNITY_ADMIN);
        UserId userId = UserId.of(registered.membership().getUser().getId());

        // The registration holds the user row already; the membership row is locked next, as the first send does
        CommunityMembership membership = sending.lockAndRead(communityId, userId);
        CommunityMembership invited = sending.issueAndSend(membership);
        notifier.notify(CommunityAdminChange.INVITED, null, invited, AdminChangeActor.platformOperator(invitedBy));

        LOGGER.info("Community admin invited: userId={}, communityId={}", userId.getId(), communityId);
        return new CommunityAdmin(registered.personalId(), invited,
                sending.withInvitation(invited).invitationExpiresAt(),
                getSupplyRepository.existsByOwnerAndCommunity(UserId.of(invited.getUser().getId()), communityId));
    }
}
