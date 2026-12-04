package org.lucoenergia.conluz.infrastructure.admin.community;

import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.membership.CreateMembershipRepository;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreatePasswordlessUserRepository;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.UserPersonalId;

import java.util.UUID;

/**
 * Creates an access-closed membership (MEM-044): accepted, held by an account without a password. Both come from the
 * domain repositories, so the account and the member record are those production writes: the account is created
 * without a password as registration creates it, and the membership accepted as the test fixtures create it.
 */
public final class AccessClosedTestSupport {

    private AccessClosedTestSupport() {
    }

    /**
     * As {@link #createAccessClosedMembership(CreatePasswordlessUserRepository, CreateMembershipRepository, UUID,
     * CommunityRole, String, String, String)}, with a random personal ID.
     */
    public static UserId createAccessClosedMembership(CreatePasswordlessUserRepository createPasswordlessUserRepository,
                                                      CreateMembershipRepository createMembershipRepository,
                                                      UUID communityId, CommunityRole role, String fullName,
                                                      String email) {
        return createAccessClosedMembership(createPasswordlessUserRepository, createMembershipRepository,
                communityId, role, UserMother.randomPersonalId(), fullName, email);
    }

    /**
     * @param email the account email, copied to the member record as its contact email; {@code null} for none
     * @return the account holding the membership
     */
    public static UserId createAccessClosedMembership(CreatePasswordlessUserRepository createPasswordlessUserRepository,
                                                      CreateMembershipRepository createMembershipRepository,
                                                      UUID communityId, CommunityRole role, String personalId,
                                                      String fullName, String email) {
        UserId userId = createPasswordlessUserRepository.createIfAbsent(UserPersonalId.of(personalId), fullName,
                email);
        createMembershipRepository.create(communityId, userId.getId(), role);
        return userId;
    }
}
