package org.lucoenergia.conluz.domain.admin.community.access.policy;

import org.lucoenergia.conluz.domain.admin.user.User;

import java.util.UUID;

/**
 * Access rules for a community itself. Pure: the caller is already resolved and the community is
 * identified by id, so nothing is loaded and nothing is thrown.
 */
public class CommunityAccessPolicy {

    /**
     * Reading a community is open to anyone who can see it — every platform admin, and every
     * active member.
     */
    public AccessDecision canRead(User caller, UUID communityId) {
        if (!CallerMemberships.canSeeCommunity(caller, communityId)) {
            return AccessDecision.NOT_VISIBLE;
        }
        return AccessDecision.ALLOWED;
    }

    /**
     * Reading a community's contact channels (CTC-001): whoever {@linkplain #canRead can read the community}, and
     * also the holder of a suspended membership of it, so that a suspended person learns whom to contact (MEM-043).
     * That standing opens the contact and nothing else: no other rule reads it.
     */
    public AccessDecision canReadContact(User caller, UUID communityId) {
        if (canRead(caller, communityId).isAllowed()
                || CallerMemberships.holdsSuspendedMembershipIn(caller, communityId)) {
            return AccessDecision.ALLOWED;
        }
        return AccessDecision.NOT_VISIBLE;
    }

    /**
     * Stricter than {@link #canRead}: a platform admin who is not a member can see the community but
     * is not one of its members, so they are forbidden rather than not-found. Used for communal data
     * only members may read.
     */
    public AccessDecision isMember(User caller, UUID communityId) {
        if (!CallerMemberships.canSeeCommunity(caller, communityId)) {
            return AccessDecision.NOT_VISIBLE;
        }
        return CallerMemberships.hasMembershipInCommunity(caller, communityId)
                ? AccessDecision.ALLOWED
                : AccessDecision.FORBIDDEN;
    }

    /**
     * Managing a community belongs to its active community admins. A platform admin who is not one
     * can see the community, so they are forbidden rather than not-found.
     */
    public AccessDecision canManage(User caller, UUID communityId) {
        if (!CallerMemberships.canSeeCommunity(caller, communityId)) {
            return AccessDecision.NOT_VISIBLE;
        }
        return CallerMemberships.hasCommunityAdminRoleIn(caller, communityId)
                ? AccessDecision.ALLOWED
                : AccessDecision.FORBIDDEN;
    }

    /**
     * Writing a community's contact channels belongs to its active community admins (CTC-002). Unlike
     * {@link #canManage}, a caller who is not a member of the community is not-found rather than forbidden, a platform
     * admin included: contact details are the community's responsibility, not the platform's, so administering the
     * platform gives no standing to publish them.
     */
    public AccessDecision canManageContact(User caller, UUID communityId) {
        if (caller == null || !CallerMemberships.hasMembershipInCommunity(caller, communityId)) {
            return AccessDecision.NOT_VISIBLE;
        }
        return CallerMemberships.hasCommunityAdminRoleIn(caller, communityId)
                ? AccessDecision.ALLOWED
                : AccessDecision.FORBIDDEN;
    }
}
