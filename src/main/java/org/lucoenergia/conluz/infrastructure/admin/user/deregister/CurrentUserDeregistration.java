package org.lucoenergia.conluz.infrastructure.admin.user.deregister;

import org.lucoenergia.conluz.domain.admin.community.CommunityMembership;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.MembershipLastActiveAdminException;
import org.lucoenergia.conluz.domain.admin.community.admins.notification.AdminChangeActor;
import org.lucoenergia.conluz.domain.admin.community.admins.notification.CommunityAdminChange;
import org.lucoenergia.conluz.domain.admin.community.admins.notification.CommunityAdminChangeNotifier;
import org.lucoenergia.conluz.domain.admin.community.lock.LockCommunityRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.GetMembershipsRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.LastActiveCommunityAdminRule;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserNotFoundException;
import org.lucoenergia.conluz.domain.admin.user.deregister.ClearCredentialsRepository;
import org.lucoenergia.conluz.domain.admin.user.get.GetUserRepository;
import org.lucoenergia.conluz.domain.admin.user.lock.LockUserRepository;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.GetPlatformAdminsRepository;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.LastPlatformAdminException;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.LastPlatformAdminRule;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.LockPlatformAdminsRepository;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.ManagePlatformAdminRepository;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.invitation.DeletePlatformAdminInvitationRepository;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.invitation.LockPlatformAdminInvitationRepository;
import org.lucoenergia.conluz.domain.admin.user.token.DeleteOneTimeTokenRepository;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.user.delete.AccountWithoutMembershipCleanup;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * The deregistration itself, once the caller's password has been checked (ACC-025): one transaction that refuses, or
 * closes the account's access and keeps every membership and member record.
 */
@Component
@Transactional
public class CurrentUserDeregistration {

    private final LockPlatformAdminsRepository lockPlatformAdminsRepository;
    private final LockCommunityRepository lockCommunityRepository;
    private final LockUserRepository lockUserRepository;
    private final LockPlatformAdminInvitationRepository lockPlatformAdminInvitationRepository;
    private final GetUserRepository getUserRepository;
    private final GetMembershipsRepository getMembershipsRepository;
    private final GetPlatformAdminsRepository getPlatformAdminsRepository;
    private final ManagePlatformAdminRepository managePlatformAdminRepository;
    private final DeletePlatformAdminInvitationRepository deletePlatformAdminInvitationRepository;
    private final ClearCredentialsRepository clearCredentialsRepository;
    private final DeleteOneTimeTokenRepository deleteOneTimeTokenRepository;
    private final CommunityAdminChangeNotifier notifier;
    private final AccountWithoutMembershipCleanup accountCleanup;
    private final Clock clock;

    public CurrentUserDeregistration(LockPlatformAdminsRepository lockPlatformAdminsRepository,
                                     LockCommunityRepository lockCommunityRepository,
                                     LockUserRepository lockUserRepository,
                                     LockPlatformAdminInvitationRepository lockPlatformAdminInvitationRepository,
                                     GetUserRepository getUserRepository,
                                     GetMembershipsRepository getMembershipsRepository,
                                     GetPlatformAdminsRepository getPlatformAdminsRepository,
                                     ManagePlatformAdminRepository managePlatformAdminRepository,
                                     DeletePlatformAdminInvitationRepository deletePlatformAdminInvitationRepository,
                                     ClearCredentialsRepository clearCredentialsRepository,
                                     DeleteOneTimeTokenRepository deleteOneTimeTokenRepository,
                                     CommunityAdminChangeNotifier notifier,
                                     AccountWithoutMembershipCleanup accountCleanup,
                                     Clock clock) {
        this.lockPlatformAdminsRepository = lockPlatformAdminsRepository;
        this.lockCommunityRepository = lockCommunityRepository;
        this.lockUserRepository = lockUserRepository;
        this.lockPlatformAdminInvitationRepository = lockPlatformAdminInvitationRepository;
        this.getUserRepository = getUserRepository;
        this.getMembershipsRepository = getMembershipsRepository;
        this.getPlatformAdminsRepository = getPlatformAdminsRepository;
        this.managePlatformAdminRepository = managePlatformAdminRepository;
        this.deletePlatformAdminInvitationRepository = deletePlatformAdminInvitationRepository;
        this.clearCredentialsRepository = clearCredentialsRepository;
        this.deleteOneTimeTokenRepository = deleteOneTimeTokenRepository;
        this.notifier = notifier;
        this.accountCleanup = accountCleanup;
        this.clock = clock;
    }

    /**
     * @return how many memberships the person keeps
     */
    public int deregister(UserId userId) {
        // Lock order (ADR-0003 §11): the platform-admin set first, so the last enabled platform admin is counted once
        // the others' revocations and deregistrations have committed
        lockPlatformAdminsRepository.lock();
        // Then the row of every community the person belongs to, in ascending order of the ids as text: a role change
        // in any of them waits, so their admin memberships cannot change once read. Read as ids only, so no
        // membership is read before its community is locked
        for (UUID communityId : getMembershipsRepository.findCommunityIdsByUserId(userId.getId())) {
            lockCommunityRepository.lock(communityId);
        }
        if (!lockUserRepository.lock(userId)) {
            throw new UserNotFoundException(userId);
        }
        User user = getUserRepository.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
        List<CommunityMembership> memberships = getMembershipsRepository.findByUserId(userId.getId());
        List<CommunityMembership> adminMemberships = memberships.stream()
                .filter(membership -> membership.getRole() == CommunityRole.COMMUNITY_ADMIN)
                // The communities in the order they were locked, so the first refused is reported
                .sorted(Comparator.comparing(membership -> membership.getCommunity().getId().toString()))
                .toList();

        // ACC-013 decides whether the role can go
        if (LastPlatformAdminRule.blocksRevocation(user, getPlatformAdminsRepository::countPlatformAdmins)) {
            throw new LastPlatformAdminException();
        }
        // An admin who leaves stops counting as active (MEM-033), so each community must keep another one
        for (CommunityMembership membership : adminMemberships) {
            UUID communityId = membership.getCommunity().getId();
            if (LastActiveCommunityAdminRule.blocksRemoval(membership,
                    () -> getMembershipsRepository.countActiveAdmins(communityId))) {
                throw new MembershipLastActiveAdminException(communityId, userId.getId());
            }
        }

        // The role and an invitation to it need someone who can log in
        if (user.isPlatformAdmin()) {
            managePlatformAdminRepository.revoke(userId);
        }
        // Lock order: user row, then invitation row, then token rows (OTT-004)
        if (lockPlatformAdminInvitationRepository.lockPending(userId)) {
            deletePlatformAdminInvitationRepository.deletePending(userId);
        }
        clearCredentialsRepository.clear(userId, clock.instant());
        deleteOneTimeTokenRepository.deleteAllOfUser(userId);

        // The memberships read before the credentials were cleared: the notifier tells the other admins only about
        // an admin who could act (MEM-035)
        for (CommunityMembership membership : adminMemberships) {
            notifier.notify(CommunityAdminChange.DEREGISTERED, membership, membership, AdminChangeActor.person(userId));
        }
        accountCleanup.deleteIfLeftWithoutMembership(userId);
        return memberships.size();
    }
}
