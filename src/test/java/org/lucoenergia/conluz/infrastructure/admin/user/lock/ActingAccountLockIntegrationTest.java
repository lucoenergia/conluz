package org.lucoenergia.conluz.infrastructure.admin.user.lock;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.membership.DeleteMembershipRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.MemberRecord;
import org.lucoenergia.conluz.domain.admin.community.membership.register.RegisterMemberService;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.disable.DisableSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.status.CorrectSupplyStatusDateService;
import org.lucoenergia.conluz.domain.admin.supply.transfer.TransferSupplyOwnershipService;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.auth.TokenRejectionReason;
import org.lucoenergia.conluz.domain.admin.user.delete.DeleteUserRepository;
import org.lucoenergia.conluz.domain.admin.user.lock.LockUserRepository;
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.domain.production.plant.PlantMother;
import org.lucoenergia.conluz.domain.production.plant.create.CreatePlantRepository;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.create.CreateSharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.create.CreateSharingAgreementService;
import org.lucoenergia.conluz.domain.production.sharingagreement.sharingagreementfile.StoreDistributorFileService;
import org.lucoenergia.conluz.domain.production.sharingagreement.update.UpdateSharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.update.UpdateSharingAgreementService;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.UserPersonalId;
import org.lucoenergia.conluz.infrastructure.admin.supply.create.BaseSupplyCreationRaceTest;
import org.lucoenergia.conluz.infrastructure.shared.CommunityTestDataCleanup;
import org.lucoenergia.conluz.infrastructure.shared.security.auth.InvalidTokenException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Races a request that writes an audit attribution against the deletion of the account it names, as deleting the
 * account's last membership does (MEM-040). The request locks its account before it writes anything (ACC-023): a
 * deletion that committed first leaves the request answered as one whose token names no account, with nothing
 * written; a deletion that comes second waits for the request, and then empties the reference and keeps the copy.
 * Commits, since the race is between two transactions.
 */
class ActingAccountLockIntegrationTest extends BaseSupplyCreationRaceTest {

    @Autowired
    private ActingAccountLock actingAccountLock;
    @Autowired
    private LockUserRepository lockUserRepository;
    @Autowired
    private DeleteMembershipRepository deleteMembershipRepository;
    @Autowired
    private DeleteUserRepository deleteUserRepository;
    @Autowired
    private TransferSupplyOwnershipService transferSupplyOwnershipService;
    @Autowired
    private DisableSupplyService disableSupplyService;
    @Autowired
    private CorrectSupplyStatusDateService correctSupplyStatusDateService;
    @Autowired
    private CreatePlantRepository createPlantRepository;
    @Autowired
    private CreateSharingAgreementService createSharingAgreementService;
    @Autowired
    private UpdateSharingAgreementService updateSharingAgreementService;
    @Autowired
    private StoreDistributorFileService storeDistributorFileService;
    @Autowired
    private RegisterMemberService registerMemberService;
    @Autowired
    private CommunityTestDataCleanup communityTestDataCleanup;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private EntityManager entityManager;

    private final List<UUID> communities = new CopyOnWriteArrayList<>();

    /**
     * Runs before the base class deletes the supplies, the memberships and the users.
     */
    @AfterEach
    void deleteWhatTheCommunitiesHold() {
        communityTestDataCleanup.deleteWhatTheyHold(communities);
    }

    @Test
    @DisplayName("ACC-023 locking the acting account waits for its deletion, and then finds it gone")
    void theLockWaitsForADeletionAndFindsTheAccountGone() throws Exception {
        Community community = community();
        User actor = newMemberOf(community);

        Throwable lock = runWhileHeld(deleteAccount(actor, community),
                inTransaction(() -> actingAccountLock.lock(UserId.of(actor.getId()))));

        assertGone(lock, actor);
    }

    @Test
    @DisplayName("ACC-023 SUP-011 a transfer by an account deleted meanwhile is refused, and nothing is recorded")
    void aTransferByADeletedAccountRecordsNothing() throws Exception {
        Community community = community();
        User actor = newMemberOf(community);
        User next = newMemberOf(community);
        Supply supply = createSupply(newMemberOf(community), community, SupplyMother.randomCups());

        Throwable transfer = runWhileHeld(deleteAccount(actor, community),
                () -> transferSupplyOwnershipService.transfer(SupplyId.of(supply.getId()),
                        UserPersonalId.of(next.getPersonalId()), LocalDate.of(2025, 6, 1), UserId.of(actor.getId())));

        assertGone(transfer, actor);
        assertThat(count("SELECT count(*) FROM supply_ownership_transfers WHERE supply_id = ?", supply.getId()))
                .isZero();
    }

    @Test
    @DisplayName("ACC-023 an agreement created by an account deleted meanwhile is refused, and nothing is written")
    void anAgreementCreatedByADeletedAccountIsNotWritten() throws Exception {
        Community community = community();
        User actor = newMemberOf(community);
        Plant plant = plant(community);

        Throwable creation = runWhileHeld(deleteAccount(actor, community),
                () -> createSharingAgreementService.create(plant.getId(), agreementBy(actor)));

        assertGone(creation, actor);
        assertThat(count("SELECT count(*) FROM sharing_agreement WHERE plant_id = ?", plant.getId())).isZero();
    }

    @Test
    @DisplayName("ACC-023 an edit of an agreement by an account deleted meanwhile is refused, and nothing changes")
    void anEditByADeletedAccountChangesNothing() throws Exception {
        Community community = community();
        User actor = newMemberOf(community);
        Plant plant = plant(community);
        SharingAgreement agreement = createSharingAgreementService.create(plant.getId(),
                agreementBy(newMemberOf(community)));

        Throwable edit = runWhileHeld(deleteAccount(actor, community),
                () -> updateSharingAgreementService.update(plant.getId(), agreement.getId(),
                        new UpdateSharingAgreement.Builder()
                                .withName("Edited")
                                .withNominalPowerKW(BigDecimal.ONE)
                                .withUpdatedBy(actor.getId())
                                .build()));

        assertGone(edit, actor);
        assertThat(count("SELECT count(*) FROM sharing_agreement WHERE id = ? AND updated_by IS NULL "
                + "AND name <> 'Edited'", agreement.getId())).isOne();
    }

    @Test
    @DisplayName("ACC-023 a distributor file uploaded by an account deleted meanwhile is refused, and not stored")
    void aFileUploadedByADeletedAccountIsNotStored() throws Exception {
        Community community = community();
        User actor = newMemberOf(community);
        Plant plant = plant(community);
        SharingAgreement agreement = createSharingAgreementService.create(plant.getId(),
                agreementBy(newMemberOf(community)));

        Throwable upload = runWhileHeld(deleteAccount(actor, community),
                () -> storeDistributorFileService.store(plant.getId(), agreement.getId(), "distributor.txt",
                        new byte[]{1}, actor.getId()));

        assertGone(upload, actor);
        assertThat(count("SELECT count(*) FROM sharing_agreement_file WHERE sharing_agreement_id = ?",
                agreement.getId())).isZero();
    }

    @Test
    @DisplayName("ACC-023 SUP-013 a status change by an account deleted meanwhile is refused, and nothing changes")
    void aStatusChangeByADeletedAccountChangesNothing() throws Exception {
        Community community = community();
        User actor = newMemberOf(community);
        Supply supply = createSupply(newMemberOf(community), community, SupplyMother.randomCups());

        Throwable change = runWhileHeld(deleteAccount(actor, community),
                () -> disableSupplyService.disable(SupplyId.of(supply.getId()), LocalDate.of(2025, 7, 1),
                        UserId.of(actor.getId())));

        assertGone(change, actor);
        assertThat(count("SELECT count(*) FROM supply_status_changes WHERE supply_id = ?", supply.getId()))
                .isZero();
        assertThat(count("SELECT count(*) FROM supplies WHERE id = ? AND enabled", supply.getId())).isOne();
    }

    @Test
    @DisplayName("ACC-023 SUP-015 a correction by an account deleted meanwhile is refused, and nothing changes")
    void aCorrectionByADeletedAccountChangesNothing() throws Exception {
        Community community = community();
        User actor = newMemberOf(community);
        User admin = newMemberOf(community);
        Supply supply = createSupply(newMemberOf(community), community, SupplyMother.randomCups());
        disableSupplyService.disable(SupplyId.of(supply.getId()), LocalDate.of(2025, 7, 1), UserId.of(admin.getId()));

        Throwable correction = runWhileHeld(deleteAccount(actor, community),
                () -> correctSupplyStatusDateService.correct(SupplyId.of(supply.getId()), LocalDate.of(2025, 6, 1),
                        UserId.of(actor.getId())));

        assertGone(correction, actor);
        assertThat(count("SELECT count(*) FROM supply_status_change_corrections c JOIN supply_status_changes s "
                + "ON s.id = c.status_change_id WHERE s.supply_id = ?", supply.getId())).isZero();
        assertThat(count("SELECT count(*) FROM supply_status_changes WHERE supply_id = ? "
                + "AND effective_date = DATE '2025-07-01'", supply.getId())).isOne();
    }

    @Test
    @DisplayName("ACC-023 MEM-003 a member registered by an account deleted meanwhile is refused, and not registered")
    void aMemberRegisteredByADeletedAccountIsNotRegistered() throws Exception {
        Community community = community();
        User actor = newMemberOf(community);
        User person = UserMother.randomUser();

        Throwable registration = runWhileHeld(deleteAccount(actor, community),
                () -> registerMemberService.register(community.getId(), UserId.of(actor.getId()),
                        UserPersonalId.of(person.getPersonalId()),
                        new MemberRecord(person.getFullName(), null, null, null, null)));

        assertGone(registration, actor);
        assertThat(count("SELECT count(*) FROM community_memberships m JOIN users u ON u.id = m.user_id "
                + "WHERE u.personal_id = ?", person.getPersonalId())).isZero();
    }

    @Test
    @DisplayName("ACC-023 SUP-013 a deletion of the account during its status change waits, and keeps the copy")
    void aDeletionDuringAStatusChangeWaitsAndKeepsTheCopy() throws Exception {
        Community community = community();
        User actor = newMemberOf(community);
        Supply supply = createSupply(newMemberOf(community), community, SupplyMother.randomCups());

        Throwable deletion = runWhileHeld(
                () -> disableSupplyService.disable(SupplyId.of(supply.getId()), LocalDate.of(2025, 7, 1),
                        UserId.of(actor.getId())),
                inTransaction(deleteAccount(actor, community)));

        assertThat(deletion).isNull();
        assertThat(count("SELECT count(*) FROM users WHERE id = ?", actor.getId())).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT changed_by_personal_id FROM supply_status_changes "
                + "WHERE supply_id = ? AND changed_by IS NULL", String.class, supply.getId()))
                .isEqualTo(actor.getPersonalId());
    }

    private Community community() {
        Community community = newCommunity();
        communities.add(community.getId());
        return community;
    }

    private Plant plant(Community community) {
        Supply supply = createSupply(newMemberOf(community), community, SupplyMother.randomCups());
        return createPlantRepository.create(PlantMother.random(supply).build(), SupplyId.of(supply.getId()));
    }

    private static CreateSharingAgreement agreementBy(User creator) {
        return new CreateSharingAgreement.Builder()
                .withName("Agreement " + UUID.randomUUID())
                .withNominalPowerKW(BigDecimal.TEN)
                .withCreatedBy(creator.getId())
                .build();
    }

    /**
     * What deleting the account's last membership does to the account (MEM-040): the user row is locked, the
     * membership deleted, then the account, flushed so that its row is locked for deletion before this returns.
     */
    private Runnable deleteAccount(User user, Community community) {
        return () -> {
            lockUserRepository.lock(UserId.of(user.getId()));
            deleteMembershipRepository.delete(community.getId(), user.getId());
            deleteUserRepository.delete(UserId.of(user.getId()));
            entityManager.flush();
        };
    }

    private Runnable inTransaction(Runnable work) {
        return () -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> work.run());
    }

    private static void assertGone(Throwable outcome, User actor) {
        assertThat(outcome).isInstanceOf(InvalidTokenException.class);
        InvalidTokenException refusal = (InvalidTokenException) outcome;
        assertThat(refusal.getReason()).isEqualTo(TokenRejectionReason.USER_NOT_FOUND);
        assertThat(refusal.getUserId()).contains(actor.getId());
    }
}
