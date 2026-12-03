package org.lucoenergia.conluz.domain.admin.community.membership;

import org.lucoenergia.conluz.domain.admin.community.CommunityMembership;

import java.time.Instant;

/**
 * A membership as a community admin manages it: with when its invitation link expires, and whether it is the
 * community's last active admin.
 *
 * @param membership          the membership
 * @param invitationExpiresAt the expiry of the membership's valid {@code INVITATION} token, or null when it has none:
 *                            never sent, used, revoked or expired
 * @param lastActiveAdmin     whether demoting or deleting the membership would be refused right now
 *                            ({@link LastActiveCommunityAdminRule}). State, not authorization
 * @param ownsSupplies        whether its member owns a supply in the community, enabled or not, so deleting the
 *                            membership would be refused (MEM-029, MEM-042). State, not authorization
 */
public record MembershipInRoster(CommunityMembership membership, Instant invitationExpiresAt,
                                 boolean lastActiveAdmin, boolean ownsSupplies) {
}
