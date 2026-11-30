package org.lucoenergia.conluz.domain.admin.community.access.policy;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.get.SupplyOwnerScope;
import org.lucoenergia.conluz.domain.admin.user.User;

import java.util.UUID;

/**
 * Access rules for a supply. The supply is passed already resolved, and {@code null} stands for
 * "the lookup found nothing" — which the rules treat exactly like a supply the caller may not see,
 * so that a missing supply and an invisible one are indistinguishable from outside.
 *
 * <p>There is no platform-admin bypass here: a platform admin who neither administers the supply's
 * community nor owns it cannot see it.</p>
 */
public class SupplyAccessPolicy {

    /**
     * Reading a supply is open to its owner while they hold an active membership in its community, and
     * to the active community admins of that community — the same access editing requires, so a caller
     * who may not read it is never told it exists.
     */
    public AccessDecision canRead(User caller, Supply supply) {
        return isVisible(caller, supply) ? AccessDecision.ALLOWED : AccessDecision.NOT_VISIBLE;
    }

    /**
     * Editing is narrower than reading: an owner can see their supply but only a community admin may
     * change it, so an owner is forbidden rather than not-found.
     */
    public AccessDecision canEdit(User caller, Supply supply) {
        if (!isVisible(caller, supply)) {
            return AccessDecision.NOT_VISIBLE;
        }
        return isCommunityAdminOf(caller, supply) ? AccessDecision.ALLOWED : AccessDecision.FORBIDDEN;
    }

    /**
     * Transferring a supply to another owner is a community-management act, like editing it (SUP-008): only a
     * community admin of the supply's community may do it, and its owner is forbidden rather than not-found.
     *
     * <p>The same outcomes as {@link #canEdit} today, kept as its own rule so that the capability reporting it has
     * a name of its own and the two can diverge without touching any call site.</p>
     */
    public AccessDecision canTransferOwnership(User caller, Supply supply) {
        return canEdit(caller, supply);
    }

    /**
     * Importing a distributor's hourly curve file into a supply's consumption is a community-management act, like
     * editing the supply (HCU-001): only a community admin of the supply's community may do it, and its owner is
     * forbidden rather than not-found.
     *
     * <p>The same outcomes as {@link #canEdit} today, kept as its own rule so that the capability reporting it has
     * a name of its own and the two can diverge without touching any call site.</p>
     */
    public AccessDecision canImportHourlyCurve(User caller, Supply supply) {
        return canEdit(caller, supply);
    }

    /**
     * Whether the caller administers the supply's community. Never {@link AccessDecision#NOT_VISIBLE}:
     * this answers a question asked <em>after</em> a gate has passed, to shape a response the caller
     * is already entitled to, so an unknown supply is merely forbidden.
     */
    public AccessDecision isCommunityAdminOfSupply(User caller, Supply supply) {
        return supply != null && isCommunityAdminOf(caller, supply)
                ? AccessDecision.ALLOWED
                : AccessDecision.FORBIDDEN;
    }

    /**
     * Reading the partition coefficients of a single supply: the same access reading the supply
     * itself requires, so its owner may read them as well as the community admins.
     *
     * <p>Coefficients say what share of a plant's production is assigned to this supply — the
     * owner's own share — so they are not admin-only data, and the history endpoint has always let
     * the owner read them. What the owner must not see is <em>pending</em> periods, authored inside
     * a draft agreement; that is handled where it belongs, by the read itself (history passes
     * {@code includePending = isCommunityAdminOfSupply}, while the active and at-timestamp reads
     * exclude pending unconditionally for everyone), not by refusing the request.</p>
     *
     * <p>Byte-for-byte {@link #canRead} today, and deliberately kept as its own rule so a
     * coefficient read and a plain supply read can diverge later without touching any call site.
     * Do not merge it away as duplication.</p>
     */
    public AccessDecision canReadPartitionCoefficients(User caller, Supply supply) {
        return canRead(caller, supply);
    }

    /**
     * The single spelling of "can this caller see this supply at all": it exists, and they either
     * administer its community or own it while their membership in its community is active. Owning
     * a supply is not access (MEM-004): an owner whose membership is pending or disabled is answered
     * as anyone outside the community (SUP-003).
     */
    public boolean isVisible(User caller, Supply supply) {
        return supply != null && (isCommunityAdminOf(caller, supply) || isActiveOwner(caller, supply));
    }

    /**
     * {@link #isVisible(User, Supply)} in set form, for the supplies of one owner: which of them the
     * caller may see, expressed so a listing can apply it in a single query instead of evaluating
     * each row. The owner sees theirs in the communities where their membership is active; anyone
     * else sees those in the communities they administer — never more than they could read one by
     * one.
     */
    public SupplyOwnerScope visibleSuppliesOwnedBy(User caller, UUID ownerId) {
        if (CallerMemberships.isCurrentUser(caller, ownerId)) {
            // Every community the caller administers is one of their active memberships too.
            return SupplyOwnerScope.inCommunities(CallerMemberships.activeMembershipCommunityIds(caller));
        }
        return SupplyOwnerScope.inCommunities(CallerMemberships.adminCommunityIds(caller));
    }

    /**
     * The single spelling of "Community Admin of this supply's community".
     */
    public boolean isCommunityAdminOf(User caller, Supply supply) {
        UUID communityId = supply.getCommunity() != null ? supply.getCommunity().getId() : null;
        return CallerMemberships.hasCommunityAdminRoleIn(caller, communityId);
    }

    /**
     * The single spelling of "owns this supply", shared with {@link PlantAccessPolicy} — creating a
     * plant asks the same question of the same supply.
     */
    public boolean isOwner(User caller, Supply supply) {
        return supply.getUser() != null && supply.getUser().getId() != null
                && supply.getUser().getId().equals(caller.getId());
    }

    /**
     * Owns the supply and holds an active membership in its community.
     */
    private boolean isActiveOwner(User caller, Supply supply) {
        UUID communityId = supply.getCommunity() != null ? supply.getCommunity().getId() : null;
        return isOwner(caller, supply) && CallerMemberships.hasMembershipInCommunity(caller, communityId);
    }
}
