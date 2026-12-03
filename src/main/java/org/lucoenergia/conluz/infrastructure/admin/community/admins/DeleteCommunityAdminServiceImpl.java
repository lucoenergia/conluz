package org.lucoenergia.conluz.infrastructure.admin.community.admins;

import org.lucoenergia.conluz.domain.admin.community.CommunityMembership;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.MembershipNotFoundException;
import org.lucoenergia.conluz.domain.admin.community.MembershipOwnsSuppliesException;
import org.lucoenergia.conluz.domain.admin.community.admins.DeleteCommunityAdminService;
import org.lucoenergia.conluz.domain.admin.community.admins.notification.AdminChangeActor;
import org.lucoenergia.conluz.domain.admin.community.admins.notification.CommunityAdminChange;
import org.lucoenergia.conluz.domain.admin.community.admins.notification.CommunityAdminChangeNotifier;
import org.lucoenergia.conluz.domain.admin.community.lock.LockCommunityRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.DeleteMembershipRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.GetMembershipsRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.lock.LockMembershipRepository;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.admin.user.lock.LockUserRepository;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.user.delete.AccountWithoutMembershipCleanup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@Transactional
public class DeleteCommunityAdminServiceImpl implements DeleteCommunityAdminService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DeleteCommunityAdminServiceImpl.class);

    private final LockCommunityRepository lockCommunityRepository;
    private final LockUserRepository lockUserRepository;
    private final LockMembershipRepository lockMembershipRepository;
    private final GetMembershipsRepository getMembershipsRepository;
    private final GetSupplyRepository getSupplyRepository;
    private final DeleteMembershipRepository deleteMembershipRepository;
    private final CommunityAdminChangeNotifier notifier;
    private final AccountWithoutMembershipCleanup accountCleanup;

    public DeleteCommunityAdminServiceImpl(LockCommunityRepository lockCommunityRepository,
                                           LockUserRepository lockUserRepository,
                                           LockMembershipRepository lockMembershipRepository,
                                           GetMembershipsRepository getMembershipsRepository,
                                           GetSupplyRepository getSupplyRepository,
                                           DeleteMembershipRepository deleteMembershipRepository,
                                           CommunityAdminChangeNotifier notifier,
                                           AccountWithoutMembershipCleanup accountCleanup) {
        this.lockCommunityRepository = lockCommunityRepository;
        this.lockUserRepository = lockUserRepository;
        this.lockMembershipRepository = lockMembershipRepository;
        this.getMembershipsRepository = getMembershipsRepository;
        this.getSupplyRepository = getSupplyRepository;
        this.deleteMembershipRepository = deleteMembershipRepository;
        this.notifier = notifier;
        this.accountCleanup = accountCleanup;
    }

    /**
     * Lock order: community row, then user row, then membership row, as every membership deletion takes them. The
     * last-active-admin rule (MEM-033) does not apply: like the platform admin's suspension, this is a security tool.
     * Supply creation locks the user row before checking the owner's membership, so a supply created concurrently is
     * either seen here, and refuses the deletion, or finds the membership gone. The change is notified before the
     * account is deleted with its last membership (MEM-040), so the notification reads its recipients first.
     */
    @Override
    public void delete(UUID communityId, UserId userId, UserId deletedBy) {
        if (!lockCommunityRepository.lock(communityId) || !lockUserRepository.lock(userId)
                || !lockMembershipRepository.lock(userId, communityId)) {
            throw new MembershipNotFoundException(communityId, userId.getId());
        }
        CommunityMembership membership = getMembershipsRepository
                .findByUserIdAndCommunityId(userId.getId(), communityId)
                .filter(found -> found.getRole() == CommunityRole.COMMUNITY_ADMIN)
                .orElseThrow(() -> new MembershipNotFoundException(communityId, userId.getId()));
        if (getSupplyRepository.existsByOwnerAndCommunity(userId, communityId)) {
            throw new MembershipOwnsSuppliesException(communityId, userId.getId());
        }
        deleteMembershipRepository.delete(communityId, userId.getId());
        // The membership read under the locks, before the deletion, still names the person and how to reach them
        notifier.notify(CommunityAdminChange.REMOVED, membership, null, AdminChangeActor.platformOperator(deletedBy));
        accountCleanup.deleteIfLeftWithoutMembership(userId);

        LOGGER.info("Community admin deleted: userId={}, communityId={}", userId.getId(), communityId);
    }
}
