package org.lucoenergia.conluz.infrastructure.admin.user.delete;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.CreateMembershipRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.DeleteMembershipService;
import org.lucoenergia.conluz.domain.admin.community.membership.MemberRecord;
import org.lucoenergia.conluz.domain.admin.community.membership.register.RegisterMemberService;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.disable.DisableSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.status.CorrectSupplyStatusDateService;
import org.lucoenergia.conluz.domain.admin.supply.transfer.TransferSupplyOwnershipService;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.ManagePlatformAdminRepository;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.invitation.CreatePlatformAdminInvitationRepository;
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.domain.production.plant.PlantMother;
import org.lucoenergia.conluz.domain.production.plant.create.CreatePlantRepository;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.create.CreateSharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.create.CreateSharingAgreementService;
import org.lucoenergia.conluz.domain.production.sharingagreement.sharingagreementfile.SaveSharingAgreementFileRepository;
import org.lucoenergia.conluz.domain.production.sharingagreement.sharingagreementfile.SharingAgreementFile;
import org.lucoenergia.conluz.domain.production.sharingagreement.update.UpdateSharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.update.UpdateSharingAgreementService;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.UserPersonalId;
import org.lucoenergia.conluz.infrastructure.shared.BaseIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An account named in every audit attribution, deleted with its last membership (MEM-040): every record is kept, each
 * reference is emptied and each copy still names the person (ACC-023).
 */
@Transactional
class AccountDeletionAuditAttributionsIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateCommunityRepository createCommunityRepository;
    @Autowired
    private CreateMembershipRepository createMembershipRepository;
    @Autowired
    private ManagePlatformAdminRepository managePlatformAdminRepository;
    @Autowired
    private CreatePlatformAdminInvitationRepository createPlatformAdminInvitationRepository;
    @Autowired
    private CreateSupplyService createSupplyService;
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
    private SaveSharingAgreementFileRepository saveSharingAgreementFileRepository;
    @Autowired
    private RegisterMemberService registerMemberService;
    @Autowired
    private DeleteMembershipService deleteMembershipService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EntityManager entityManager;

    @Test
    @DisplayName("ACC-023 MEM-040 MEM-003 SUP-011 SUP-013 SUP-015 deleting an account named in every audit attribution "
            + "keeps every record, empties each reference, keeps each copy and leaves the ownership periods as they were")
    void deletingAnAccountNamedInEveryAttributionKeepsTheRecords() {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        User admin = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        User person = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        UserId personId = UserId.of(person.getId());
        User other = memberOf(community, CommunityRole.COMMUNITY_MEMBER);
        List<String> identity = identityOf(person);

        // Previous owner and author of one transfer, new owner and then previous owner of another
        Supply given = supplyOf(person, community);
        transferSupplyOwnershipService.transfer(SupplyId.of(given.getId()), UserPersonalId.of(other.getPersonalId()),
                LocalDate.of(2025, 3, 1), personId);
        Supply passed = supplyOf(other, community);
        transferSupplyOwnershipService.transfer(SupplyId.of(passed.getId()),
                UserPersonalId.of(person.getPersonalId()), LocalDate.of(2025, 4, 1), UserId.of(admin.getId()));
        transferSupplyOwnershipService.transfer(SupplyId.of(passed.getId()), UserPersonalId.of(other.getPersonalId()),
                LocalDate.of(2025, 5, 1), UserId.of(admin.getId()));
        // Author of a status change and of its correction
        disableSupplyService.disable(SupplyId.of(passed.getId()), LocalDate.of(2025, 7, 1), personId);
        correctSupplyStatusDateService.correct(SupplyId.of(passed.getId()), LocalDate.of(2025, 6, 1), personId);
        // Creator and editor of an agreement, uploader of its file
        Supply plantSupply = supplyOf(other, community);
        Plant plant = createPlantRepository.create(PlantMother.random(plantSupply).build(),
                SupplyId.of(plantSupply.getId()));
        SharingAgreement agreement = createSharingAgreementService.create(plant.getId(),
                new CreateSharingAgreement.Builder()
                        .withName("Agreement " + UUID.randomUUID())
                        .withNominalPowerKW(BigDecimal.TEN)
                        .withCreatedBy(person.getId())
                        .build());
        updateSharingAgreementService.update(plant.getId(), agreement.getId(), new UpdateSharingAgreement.Builder()
                .withName(agreement.getName())
                .withNominalPowerKW(BigDecimal.ONE)
                .withUpdatedBy(person.getId())
                .build());
        SharingAgreementFile file = saveSharingAgreementFileRepository.save(new SharingAgreementFile.Builder()
                .withId(UUID.randomUUID())
                .withSharingAgreementId(agreement.getId())
                .withFilename("distributor.txt")
                .withContent(new byte[]{1})
                .withContentHash("hash")
                .withUploadedAt(Instant.now())
                .withUploadedBy(person.getId())
                .build(), plant.getId());
        // Inviter of a membership
        User invited = newUser();
        registerMemberService.register(community.getId(), personId, UserPersonalId.of(invited.getPersonalId()),
                new MemberRecord("Invited " + UUID.randomUUID(), null, null, null, null));
        // Inviter of a platform admin, while a platform admin, whose role was then revoked
        managePlatformAdminRepository.grant(personId);
        UUID invitation = UUID.randomUUID();
        createPlatformAdminInvitationRepository.create(invitation, UserId.of(newUser().getId()),
                "invited-" + UUID.randomUUID() + "@example.org", "Invited", personId, Instant.now(), "f".repeat(64));
        managePlatformAdminRepository.revoke(personId);
        List<Map<String, Object>> periods = ownershipPeriods(community);
        Object invitedAt = invitedAt(invited, community);

        deleteMembershipService.delete(community.getId(), person.getId(), UserId.of(admin.getId()));

        assertThat(count("SELECT count(*) FROM users WHERE id = ?", person.getId())).isZero();
        assertThat(ownershipPeriods(community)).isEqualTo(periods);
        assertThat(count("SELECT count(*) FROM supply_ownership_transfers t JOIN supplies s ON s.id = t.supply_id "
                + "WHERE s.community_id = ?", community.getId())).isEqualTo(3);
        UUID givenTransfer = transferOf(given, LocalDate.of(2025, 3, 1));
        assertThat(attribution("supply_ownership_transfers", "previous_user_id", "previous_user", givenTransfer))
                .isEqualTo(identity);
        assertThat(attribution("supply_ownership_transfers", "transferred_by", "transferred_by", givenTransfer))
                .isEqualTo(identity);
        assertThat(attribution("supply_ownership_transfers", "new_user_id", "new_user",
                transferOf(passed, LocalDate.of(2025, 4, 1)))).isEqualTo(identity);
        assertThat(attribution("supply_ownership_transfers", "previous_user_id", "previous_user",
                transferOf(passed, LocalDate.of(2025, 5, 1)))).isEqualTo(identity);
        assertThat(attribution("sharing_agreement", "created_by", "created_by", agreement.getId()))
                .isEqualTo(identity);
        assertThat(attribution("sharing_agreement", "updated_by", "updated_by", agreement.getId()))
                .isEqualTo(identity);
        assertThat(attribution("sharing_agreement_file", "uploaded_by", "uploaded_by", file.getId()))
                .isEqualTo(identity);
        assertThat(attribution("community_memberships", "invited_by", "invited_by", membershipOf(invited, community)))
                .isEqualTo(identity);
        assertThat(invitedAt(invited, community)).isEqualTo(invitedAt);
        assertThat(attribution("platform_admin_invitation", "invited_by", "invited_by", invitation))
                .isEqualTo(identity);
        UUID change = jdbcTemplate.queryForObject("SELECT id FROM supply_status_changes WHERE supply_id = ?",
                UUID.class, passed.getId());
        assertThat(attribution("supply_status_changes", "changed_by", "changed_by", change)).isEqualTo(identity);
        UUID correction = jdbcTemplate.queryForObject("SELECT id FROM supply_status_change_corrections "
                + "WHERE status_change_id = ?", UUID.class, change);
        assertThat(attribution("supply_status_change_corrections", "corrected_by", "corrected_by", correction))
                .isEqualTo(identity);
    }

    private User newUser() {
        User user = UserMother.randomUser();
        user.setEnabled(true);
        createUserRepository.create(user);
        return user;
    }

    private User memberOf(Community community, CommunityRole role) {
        User user = newUser();
        createMembershipRepository.create(community.getId(), user.getId(), role);
        return user;
    }

    private Supply supplyOf(User owner, Community community) {
        return createSupplyService.create(SupplyMother.random(owner).withCode(SupplyMother.randomCups()).build(),
                UserPersonalId.of(owner.getPersonalId()), community.getId());
    }

    /**
     * Who owns each supply of the community, and from which date each transfer of it applies.
     */
    private List<Map<String, Object>> ownershipPeriods(Community community) {
        entityManager.flush();
        return jdbcTemplate.queryForList("SELECT s.id, s.user_id, t.effective_date, t.history_included "
                + "FROM supplies s LEFT JOIN supply_ownership_transfers t ON t.supply_id = s.id "
                + "WHERE s.community_id = ? ORDER BY s.id, t.effective_date", community.getId());
    }

    private UUID transferOf(Supply supply, LocalDate effectiveDate) {
        return jdbcTemplate.queryForObject("SELECT id FROM supply_ownership_transfers WHERE supply_id = ? "
                + "AND effective_date = ?", UUID.class, supply.getId(), effectiveDate);
    }

    private UUID membershipOf(User user, Community community) {
        return jdbcTemplate.queryForObject("SELECT id FROM community_memberships WHERE user_id = ? "
                + "AND community_id = ?", UUID.class, user.getId(), community.getId());
    }

    private Object invitedAt(User user, Community community) {
        entityManager.flush();
        return jdbcTemplate.queryForObject("SELECT invited_at FROM community_memberships WHERE user_id = ? "
                + "AND community_id = ?", Object.class, user.getId(), community.getId());
    }

    private List<String> identityOf(User user) {
        entityManager.flush();
        return jdbcTemplate.queryForObject("SELECT full_name, personal_id FROM users WHERE id = ?",
                (row, number) -> Arrays.asList(row.getString(1), row.getString(2)), user.getId());
    }

    /**
     * The copy of an attribution whose reference is empty; fails when the reference is not.
     */
    private List<String> attribution(String table, String reference, String prefix, UUID rowId) {
        entityManager.flush();
        return jdbcTemplate.queryForObject("SELECT " + prefix + "_full_name, " + prefix + "_personal_id FROM " + table
                        + " WHERE id = ? AND " + reference + " IS NULL",
                (row, number) -> Arrays.asList(row.getString(1), row.getString(2)), rowId);
    }

    private int count(String sql, Object... parameters) {
        entityManager.flush();
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, parameters);
        return count == null ? 0 : count;
    }
}
