package org.lucoenergia.conluz.domain.admin.community.access;

import java.util.UUID;

public interface MembershipAccessGuard {

    /**
     * Whether the current user may administer the roster of this community: list, create, delete and re-role its
     * memberships. Only an active {@code COMMUNITY_ADMIN} of {@code communityId} qualifies; a platform admin is not
     * let through (#446).
     *
     * <ul>
     *     <li>anonymous → {@code false} (→ 401),</li>
     *     <li>a caller who cannot see the community → throws {@code CommunityNotFoundException} (→ 404),</li>
     *     <li>a caller who can see it but is not one of its active community admins, a platform admin
     *         included → {@code false} (→ 403).</li>
     * </ul>
     */
    boolean canManageMemberships(UUID communityId);

    /**
     * Whether the current user may delete the membership of {@code userId} in this community. The same callers as
     * {@link #canManageMemberships(UUID)}, with the same outcomes, except on their own membership (MEM-034). Whether
     * the membership exists is not decided here: the service performs that lookup and answers 404 on its own.
     *
     * <ul>
     *     <li>anonymous → {@code false} (→ 401),</li>
     *     <li>a caller who cannot see the community → throws {@code CommunityNotFoundException} (→ 404),</li>
     *     <li>a caller who can see it but is not one of its active community admins, a platform admin
     *         included → {@code false} (→ 403),</li>
     *     <li>one of its admins, on their own membership → {@code false} (→ 403).</li>
     * </ul>
     */
    boolean canDeleteMembership(UUID communityId, UUID userId);

    /**
     * Whether the current user may register a member in this community. Only an active
     * {@code COMMUNITY_ADMIN} of {@code communityId} qualifies, as for {@link #canManageMemberships(UUID)};
     * a platform admin is not let through.
     *
     * <ul>
     *     <li>anonymous → {@code false} (→ 401),</li>
     *     <li>a caller who cannot see the community → throws {@code CommunityNotFoundException} (→ 404),</li>
     *     <li>a caller who can see it but is not one of its active community admins, a platform admin
     *         included → {@code false} (→ 403).</li>
     * </ul>
     */
    boolean canRegisterMembers(UUID communityId);

    /**
     * Whether the current user may invite a registered member of this community to accept their membership. The
     * same callers as {@link #canRegisterMembers(UUID)}, with the same outcomes. Whether the membership exists is
     * not decided here: the service performs that lookup and answers 404 on its own.
     */
    boolean canInviteMembers(UUID communityId);

    /**
     * Whether the current user may enable or disable the membership of {@code userId} in this community. Only an
     * active {@code COMMUNITY_ADMIN} of {@code communityId} qualifies, as for {@link #canRegisterMembers(UUID)}, and
     * only on a membership with the {@code COMMUNITY_MEMBER} role.
     *
     * <ul>
     *     <li>anonymous → {@code false} (→ 401),</li>
     *     <li>a caller who cannot see the community → throws {@code CommunityNotFoundException} (→ 404),</li>
     *     <li>a caller who can see it but is not one of its active community admins, a platform admin
     *         included → {@code false} (→ 403),</li>
     *     <li>one of its admins, when the user has no membership there or it has another role → throws
     *         {@code MembershipNotFoundException} (→ 404).</li>
     * </ul>
     */
    boolean canChangeMemberState(UUID communityId, UUID userId);

    /**
     * Whether the current user may edit the member records of this community. The same callers as
     * {@link #canRegisterMembers(UUID)}, with the same outcomes, on any membership of the community whatever its
     * role and state. Whether the membership exists is not decided here: the service performs that lookup and
     * answers 404 on its own.
     */
    boolean canEditMemberRecord(UUID communityId);

    /**
     * Whether the current user may set or clear the investment recorded on a membership of this
     * community. An investment is the member's own money, and administering the platform is not the
     * same as administering this community's finances. Only an enabled {@code COMMUNITY_ADMIN} of
     * {@code communityId} qualifies.
     *
     * <p>Maps denials by visibility, never by role:
     * <ul>
     *     <li>anonymous → {@code false} (→ 401),</li>
     *     <li>anyone who is not a community admin here, including a platform admin who is not →
     *         throws {@code CommunityNotFoundException} (→ 404).</li>
     * </ul>
     * There is no 403 outcome. A caller who cannot administer this community has no business
     * learning that an investment is recorded on one of its memberships, and a 403 would tell
     * them the membership exists.
     *
     * <p>Whether the membership itself exists is not decided here: the service performs that
     * lookup and answers 404 on its own. This method answers only "may this caller write an
     * investment in this community".
     */
    boolean canManageMembershipInvestment(UUID communityId);

    /**
     * Whether the current user may read the private figures of this membership -- its payback
     * progress and the energy metrics of its supplies: either they are {@code userId} themselves
     * and hold an active membership in {@code communityId}, or they are an active
     * {@code COMMUNITY_ADMIN} of it.
     *
     * <p>Deliberately not expressed through {@code canReadCommunity}, which grants every platform
     * admin access to every community. These figures describe a member's own energy use and
     * financial position, so administering the platform does not confer them; a platform admin
     * reaches their own figures here through the self branch, like anyone else.
     *
     * <p>Maps denials by visibility, never by role:
     * <ul>
     *     <li>anonymous → {@code false} (→ 401),</li>
     *     <li>everyone else who qualifies for neither branch → throws
     *         {@code CommunityNotFoundException} (→ 404).</li>
     * </ul>
     * There is no 403 outcome, following {@code canReadSupply}: a 403 would tell a caller who may
     * not read this membership that it nevertheless exists.
     *
     * <p>Authorization only. Whether the membership exists is the service's lookup, so the two
     * concerns do not have to be kept in step in two places.
     */
    boolean canReadMembershipPrivateData(UUID communityId, UUID userId);
}
