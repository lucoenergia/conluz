package org.lucoenergia.conluz.domain.admin.community.admins;

import org.lucoenergia.conluz.domain.admin.community.CommunityMembership;

import java.time.Instant;

/**
 * A membership with the community admin role, as the platform admin sees it (ADR-0003 §3): the community's member
 * record, the personal id the person is identified by, and the state of the membership and of its invitation.
 *
 * @param personalId          the person's DNI/NIE/NIF, normalised
 * @param invitationExpiresAt when the membership's invitation link expires, null when it has none
 * @param ownsSupplies        whether the admin owns a supply in the community, enabled or not, so deleting the
 *                            membership would be refused (MEM-029, MEM-042). State, not authorization
 */
public record CommunityAdmin(String personalId, CommunityMembership membership, Instant invitationExpiresAt,
                             boolean ownsSupplies) {
}
