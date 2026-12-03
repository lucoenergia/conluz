package org.lucoenergia.conluz.domain.admin.community.admins;

import org.lucoenergia.conluz.domain.shared.UserId;

import java.util.UUID;

/**
 * Deletes a community admin's membership as the platform admin (MEM-041), pending or accepted, with its member record
 * and tokens, and the account when it is left with no membership (MEM-040). Leaving the community without an active
 * admin is allowed: the platform admin then invites a new one.
 */
public interface DeleteCommunityAdminService {

    /**
     * @param deletedBy the platform admin deleting it
     * @throws org.lucoenergia.conluz.domain.admin.community.MembershipNotFoundException if the community or the user
     *         does not exist, or the user has no membership in the community with the community admin role
     * @throws org.lucoenergia.conluz.domain.admin.community.MembershipOwnsSuppliesException if the user owns a supply
     *         in the community, enabled or not (MEM-029)
     */
    void delete(UUID communityId, UserId userId, UserId deletedBy);
}
