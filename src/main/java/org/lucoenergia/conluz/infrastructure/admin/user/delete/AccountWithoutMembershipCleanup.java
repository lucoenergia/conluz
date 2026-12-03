package org.lucoenergia.conluz.infrastructure.admin.user.delete;

import org.lucoenergia.conluz.domain.admin.community.membership.GetMembershipsRepository;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.delete.DeleteUserRepository;
import org.lucoenergia.conluz.domain.admin.user.get.GetUserRepository;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deletes an account left with no membership (MEM-040), once a membership of it has been deleted. Every flow that
 * deletes a membership calls it, in the same transaction and under the user lock it already holds, after the
 * membership is deleted and the change is notified.
 *
 * <p>The account is deleted only when it has no membership left, in any community and state, is not a platform admin,
 * and owns no supply; otherwise it is kept unchanged. Deleting it deletes its tokens and its platform-admin
 * invitations, through their foreign keys' {@code ON DELETE CASCADE}, and empties the references of its audit
 * attributions, whose copies stay (ACC-023). Nothing is logged and nothing is returned: the caller's answer, log lines
 * and notifications must be the same whether or not the account was deleted, so that whoever deletes a membership
 * cannot learn whether the person belongs to another community (ADR-0003 §3).</p>
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class AccountWithoutMembershipCleanup {

    private final GetMembershipsRepository getMembershipsRepository;
    private final GetUserRepository getUserRepository;
    private final GetSupplyRepository getSupplyRepository;
    private final DeleteUserRepository deleteUserRepository;

    public AccountWithoutMembershipCleanup(GetMembershipsRepository getMembershipsRepository,
                                           GetUserRepository getUserRepository,
                                           GetSupplyRepository getSupplyRepository,
                                           DeleteUserRepository deleteUserRepository) {
        this.getMembershipsRepository = getMembershipsRepository;
        this.getUserRepository = getUserRepository;
        this.getSupplyRepository = getSupplyRepository;
        this.deleteUserRepository = deleteUserRepository;
    }

    /**
     * Must be called with the user row locked: supply creation and member registration lock it too, so a supply or a
     * membership created at the same time is either seen here, and keeps the account, or finds it gone.
     */
    public void deleteIfLeftWithoutMembership(UserId userId) {
        if (getMembershipsRepository.existsByUserId(userId)) {
            return;
        }
        // A community never takes the platform-admin role away: only another platform admin, or the person, does
        boolean platformAdmin = getUserRepository.findById(userId).map(User::isPlatformAdmin).orElse(true);
        if (platformAdmin || getSupplyRepository.existsByOwner(userId)) {
            return;
        }
        deleteUserRepository.delete(userId);
    }
}
