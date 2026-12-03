package org.lucoenergia.conluz.infrastructure.admin.user.get;

import io.swagger.v3.oas.annotations.media.Schema;
import org.lucoenergia.conluz.domain.admin.community.CommunityMembership;
import org.lucoenergia.conluz.infrastructure.shared.web.reference.CommunityReferenceResponse;

/**
 * One of the caller's suspended memberships, accepted and disabled (MEM-006): only which community it is, so the
 * caller learns they are suspended there and can read its contact. It carries nothing that grants or implies access.
 */
@Schema(description = "A membership of the caller that is accepted and disabled: the community has suspended their "
        + "access to it. Only the community's contact may be read (getCommunityContact).",
        requiredProperties = {"community"})
public class SuspendedMembershipResponse {

    @Schema(description = "The community the membership belongs to.")
    private final CommunityReferenceResponse community;

    public SuspendedMembershipResponse(CommunityMembership membership) {
        this.community = new CommunityReferenceResponse(membership.getCommunity().getId(),
                membership.getCommunity().getName());
    }

    public CommunityReferenceResponse getCommunity() {
        return community;
    }
}
