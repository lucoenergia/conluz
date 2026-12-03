package org.lucoenergia.conluz.infrastructure.admin.community.membership;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.MembershipOwnsSuppliesException;
import org.lucoenergia.conluz.domain.admin.community.membership.DeleteMembershipService;
import org.lucoenergia.conluz.domain.admin.community.membership.MemberRecord;
import org.lucoenergia.conluz.domain.admin.community.membership.register.RegisterMemberService;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.SupplyOwnerNotFoundException;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.UserPersonalId;
import org.lucoenergia.conluz.infrastructure.admin.supply.create.BaseSupplyCreationRaceTest;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Deleting a membership while a supply is being created for its user in that community (MEM-029). Both lock the
 * user row, so one waits for the other, and either order leaves a consistent state: no supply whose owner is not a
 * member of its community, and no unhandled error.
 */
class DeleteMembershipServiceIntegrationTest extends BaseSupplyCreationRaceTest {

    /** The community admin deleting the membership: a member's, so it notifies nobody. */
    private static final UserId DELETED_BY = UserId.of(UUID.randomUUID());

    @Autowired
    private DeleteMembershipService deleteMembershipService;
    @Autowired
    private RegisterMemberService registerMemberService;

    private final List<UUID> accounts = new CopyOnWriteArrayList<>();

    @Test
    @DisplayName("MEM-029 MEM-040 AC14 a membership deleted while a supply is being created for its user in the "
            + "community is refused once the supply exists, and the account is kept")
    void deletionAfterAConcurrentSupplyCreationIsRefused() throws Exception {
        Community community = newCommunity();
        User owner = newMemberOf(community);
        String code = SupplyMother.randomCups();

        Throwable deletion = runWhileHeld(
                () -> createSupply(owner, community, code),
                () -> deleteMembershipService.delete(community.getId(), owner.getId(), DELETED_BY));

        assertThat(deletion).isInstanceOf(MembershipOwnsSuppliesException.class);
        assertThat(count("SELECT count(*) FROM community_memberships WHERE user_id = ? AND community_id = ?",
                owner.getId(), community.getId())).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM supplies WHERE code = ? AND user_id = ?", code, owner.getId()))
                .isEqualTo(1);
        assertThat(count("SELECT count(*) FROM users WHERE id = ?", owner.getId())).isOne();
    }

    @Test
    @DisplayName("MEM-029 MEM-040 AC14 a supply created for a user while their last membership is being deleted finds "
            + "the account gone, and is not created")
    void supplyCreationAfterAConcurrentDeletionFindsTheMembershipGone() throws Exception {
        Community community = newCommunity();
        User owner = newMemberOf(community);
        String code = SupplyMother.randomCups();

        Throwable creation = runWhileHeld(
                () -> deleteMembershipService.delete(community.getId(), owner.getId(), DELETED_BY),
                () -> createSupply(owner, community, code));

        assertThat(creation).isInstanceOf(SupplyOwnerNotFoundException.class);
        assertThat(count("SELECT count(*) FROM community_memberships WHERE user_id = ? AND community_id = ?",
                owner.getId(), community.getId())).isZero();
        assertThat(count("SELECT count(*) FROM supplies WHERE code = ?", code)).isZero();
        assertThat(count("SELECT count(*) FROM users WHERE id = ?", owner.getId())).isZero();
        assertThat(count("SELECT count(*) FROM supplies s WHERE NOT EXISTS (SELECT 1 FROM community_memberships m "
                + "WHERE m.user_id = s.user_id AND m.community_id = s.community_id)")).isZero();
    }

    @Test
    @DisplayName("MEM-040 a person registered in another community while their last membership is being deleted is "
            + "registered with a new account, and nothing fails")
    void aRegistrationDuringTheDeletionOfTheLastMembershipCreatesTheAccountAgain() throws Exception {
        Community community = newCommunity();
        Community other = newCommunity();
        User person = newMemberOf(community);
        User registeredBy = newMemberOf(other);

        Throwable registration = runWhileHeld(
                () -> deleteMembershipService.delete(community.getId(), person.getId(), DELETED_BY),
                () -> registerMemberService.register(other.getId(), UserId.of(registeredBy.getId()),
                        UserPersonalId.of(person.getPersonalId()),
                        new MemberRecord(person.getFullName(), null, null, null, null)));

        assertThat(registration).isNull();
        assertThat(count("SELECT count(*) FROM users WHERE id = ?", person.getId())).isZero();
        UUID account = jdbcTemplate.queryForObject("SELECT id FROM users WHERE personal_id = ?", UUID.class,
                person.getPersonalId());
        accounts.add(account);
        assertThat(count("SELECT count(*) FROM community_memberships WHERE user_id = ? AND community_id = ?",
                account, other.getId())).isOne();
    }

    /**
     * Runs before the base class deletes its own users: accounts the test created through a registration.
     */
    @AfterEach
    void deleteTheRegisteredAccounts() {
        for (UUID account : accounts) {
            jdbcTemplate.update("DELETE FROM community_memberships WHERE user_id = ?", account);
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", account);
        }
    }
}
