package org.lucoenergia.conluz.infrastructure.admin.user.audit;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.CreateMembershipRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.MemberRecord;
import org.lucoenergia.conluz.domain.admin.community.membership.UpdateMembershipRoleService;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every write of an audit attribution stores the copy of the account it names (ACC-023). The copies are not exposed by
 * any response, so they are read from the database.
 */
@Transactional
class AuditAttributionCopiesIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateCommunityRepository createCommunityRepository;
    @Autowired
    private CreateMembershipRepository createMembershipRepository;
    @Autowired
    private ManagePlatformAdminRepository managePlatformAdminRepository;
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
    private UpdateMembershipRoleService updateMembershipRoleService;
    @Autowired
    private CreatePlatformAdminInvitationRepository createPlatformAdminInvitationRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EntityManager entityManager;

    @Test
    @DisplayName("ACC-023 SUP-011 a transfer copies its previous owner, its new owner and who made it")
    void aTransferCopiesEveryPersonItNames() {
        Community community = newCommunity();
        User admin = newMemberOf(community, CommunityRole.COMMUNITY_ADMIN);
        User previous = newMemberOf(community, CommunityRole.COMMUNITY_MEMBER);
        User next = newMemberOf(community, CommunityRole.COMMUNITY_MEMBER);
        Supply supply = newSupply(previous, community);

        transferSupplyOwnershipService.transfer(SupplyId.of(supply.getId()), UserPersonalId.of(next.getPersonalId()),
                LocalDate.of(2025, 6, 1), UserId.of(admin.getId()));

        UUID transfer = transferOf(supply);
        assertThat(copy("supply_ownership_transfers", "previous_user", transfer)).isEqualTo(identityOf(previous));
        assertThat(copy("supply_ownership_transfers", "new_user", transfer)).isEqualTo(identityOf(next));
        assertThat(copy("supply_ownership_transfers", "transferred_by", transfer)).isEqualTo(identityOf(admin));
    }

    @Test
    @DisplayName("ACC-023 SUP-011 a transfer of a supply without an owner leaves the previous owner's copy empty")
    void aTransferOfASupplyWithoutAnOwnerHasNoPreviousOwnerCopy() {
        Community community = newCommunity();
        User admin = newMemberOf(community, CommunityRole.COMMUNITY_ADMIN);
        User next = newMemberOf(community, CommunityRole.COMMUNITY_MEMBER);
        Supply supply = newSupply(newMemberOf(community, CommunityRole.COMMUNITY_MEMBER), community);
        // No operation leaves a supply without an owner any more; only deletions before #412 did
        entityManager.flush();
        jdbcTemplate.update("UPDATE supplies SET user_id = NULL WHERE id = ?", supply.getId());
        entityManager.clear();

        transferSupplyOwnershipService.transfer(SupplyId.of(supply.getId()), UserPersonalId.of(next.getPersonalId()),
                LocalDate.of(2025, 6, 1), UserId.of(admin.getId()));

        UUID transfer = transferOf(supply);
        assertThat(copy("supply_ownership_transfers", "previous_user", transfer)).containsOnlyNulls();
        assertThat(copy("supply_ownership_transfers", "new_user", transfer)).isEqualTo(identityOf(next));
        assertThat(copy("supply_ownership_transfers", "transferred_by", transfer)).isEqualTo(identityOf(admin));
    }

    @Test
    @DisplayName("ACC-023 an agreement copies its creator, and each edit copies its editor without touching the "
            + "creator's copy")
    void anAgreementCopiesItsCreatorAndItsLastEditor() {
        Community community = newCommunity();
        User creator = newMemberOf(community, CommunityRole.COMMUNITY_ADMIN);
        User firstEditor = newMemberOf(community, CommunityRole.COMMUNITY_ADMIN);
        User secondEditor = newMemberOf(community, CommunityRole.COMMUNITY_ADMIN);
        Plant plant = newPlant(newSupply(creator, community));

        SharingAgreement agreement = createSharingAgreementService.create(plant.getId(),
                new CreateSharingAgreement.Builder()
                        .withName("Agreement " + UUID.randomUUID())
                        .withNominalPowerKW(BigDecimal.TEN)
                        .withCreatedBy(creator.getId())
                        .build());
        assertThat(copy("sharing_agreement", "created_by", agreement.getId())).isEqualTo(identityOf(creator));
        assertThat(copy("sharing_agreement", "updated_by", agreement.getId())).containsOnlyNulls();

        edit(plant, agreement, firstEditor);
        assertThat(copy("sharing_agreement", "updated_by", agreement.getId())).isEqualTo(identityOf(firstEditor));
        edit(plant, agreement, secondEditor);

        assertThat(copy("sharing_agreement", "updated_by", agreement.getId())).isEqualTo(identityOf(secondEditor));
        assertThat(copy("sharing_agreement", "created_by", agreement.getId())).isEqualTo(identityOf(creator));
    }

    @Test
    @DisplayName("ACC-023 a distributor file copies who uploaded it")
    void aFileCopiesItsUploader() {
        Community community = newCommunity();
        User admin = newMemberOf(community, CommunityRole.COMMUNITY_ADMIN);
        Plant plant = newPlant(newSupply(admin, community));
        SharingAgreement agreement = createSharingAgreementService.create(plant.getId(),
                new CreateSharingAgreement.Builder()
                        .withName("Agreement " + UUID.randomUUID())
                        .withNominalPowerKW(BigDecimal.TEN)
                        .withCreatedBy(admin.getId())
                        .build());

        SharingAgreementFile file = saveSharingAgreementFileRepository.save(new SharingAgreementFile.Builder()
                .withId(UUID.randomUUID())
                .withSharingAgreementId(agreement.getId())
                .withFilename("distributor.txt")
                .withContent(new byte[]{1})
                .withContentHash("hash")
                .withUploadedAt(Instant.now())
                .withUploadedBy(admin.getId())
                .build(), plant.getId());

        assertThat(copy("sharing_agreement_file", "uploaded_by", file.getId())).isEqualTo(identityOf(admin));
    }

    @Test
    @DisplayName("ACC-023 MEM-003 a registered membership copies who invited it, and a later change of the "
            + "membership keeps the copy")
    void aMembershipCopiesItsInviter() {
        Community community = newCommunity();
        User admin = newMemberOf(community, CommunityRole.COMMUNITY_ADMIN);
        User member = newUser();

        registerMemberService.register(community.getId(), UserId.of(admin.getId()),
                UserPersonalId.of(member.getPersonalId()),
                new MemberRecord("Member " + UUID.randomUUID(), null, "member-" + UUID.randomUUID() + "@example.org",
                        null, null));
        UUID membership = membershipOf(member, community);
        assertThat(copy("community_memberships", "invited_by", membership)).isEqualTo(identityOf(admin));

        updateMembershipRoleService.updateRole(community.getId(), member.getId(), CommunityRole.COMMUNITY_ADMIN,
                UserId.of(admin.getId()));

        assertThat(copy("community_memberships", "invited_by", membership)).isEqualTo(identityOf(admin));
    }

    @Test
    @DisplayName("ACC-023 a platform-admin invitation copies the platform admin who sent it")
    void aPlatformAdminInvitationCopiesItsInviter() {
        User platformAdmin = newUser();
        managePlatformAdminRepository.grant(UserId.of(platformAdmin.getId()));
        User invited = newUser();

        UUID invitation = UUID.randomUUID();

        createPlatformAdminInvitationRepository.create(invitation, UserId.of(invited.getId()),
                "invited-" + UUID.randomUUID() + "@example.org", "Invited " + UUID.randomUUID(),
                UserId.of(platformAdmin.getId()), Instant.now(), "f".repeat(64));

        assertThat(copy("platform_admin_invitation", "invited_by", invitation)).isEqualTo(identityOf(platformAdmin));
    }

    @Test
    @DisplayName("ACC-023 SUP-013 SUP-015 a status change copies who made it, and a correction who corrected it")
    void aStatusChangeAndItsCorrectionCopyTheirAuthors() {
        Community community = newCommunity();
        User changer = newMemberOf(community, CommunityRole.COMMUNITY_ADMIN);
        User corrector = newMemberOf(community, CommunityRole.COMMUNITY_ADMIN);
        Supply supply = newSupply(newMemberOf(community, CommunityRole.COMMUNITY_MEMBER), community);

        disableSupplyService.disable(SupplyId.of(supply.getId()), LocalDate.of(2025, 7, 1),
                UserId.of(changer.getId()));
        correctSupplyStatusDateService.correct(SupplyId.of(supply.getId()), LocalDate.of(2025, 6, 1),
                UserId.of(corrector.getId()));

        entityManager.flush();
        UUID change = jdbcTemplate.queryForObject("SELECT id FROM supply_status_changes WHERE supply_id = ?",
                UUID.class, supply.getId());
        UUID correction = jdbcTemplate.queryForObject("SELECT id FROM supply_status_change_corrections "
                + "WHERE status_change_id = ?", UUID.class, change);
        assertThat(copy("supply_status_changes", "changed_by", change)).isEqualTo(identityOf(changer));
        assertThat(copy("supply_status_change_corrections", "corrected_by", correction))
                .isEqualTo(identityOf(corrector));
    }

    private void edit(Plant plant, SharingAgreement agreement, User editor) {
        updateSharingAgreementService.update(plant.getId(), agreement.getId(), new UpdateSharingAgreement.Builder()
                .withName(agreement.getName())
                .withNominalPowerKW(BigDecimal.ONE)
                .withUpdatedBy(editor.getId())
                .build());
    }

    private Community newCommunity() {
        return createCommunityRepository.create(CommunityMother.random().build());
    }

    private User newUser() {
        User user = UserMother.randomUser();
        user.setEnabled(true);
        createUserRepository.create(user);
        return user;
    }

    private User newMemberOf(Community community, CommunityRole role) {
        User user = newUser();
        createMembershipRepository.create(community.getId(), user.getId(), role);
        return user;
    }

    private Supply newSupply(User owner, Community community) {
        return createSupplyService.create(SupplyMother.random(owner).withCode(SupplyMother.randomCups()).build(),
                UserPersonalId.of(owner.getPersonalId()), community.getId());
    }

    private Plant newPlant(Supply supply) {
        return createPlantRepository.create(PlantMother.random(supply).build(), SupplyId.of(supply.getId()));
    }

    private UUID transferOf(Supply supply) {
        entityManager.flush();
        return jdbcTemplate.queryForObject("SELECT id FROM supply_ownership_transfers WHERE supply_id = ?",
                UUID.class, supply.getId());
    }

    private UUID membershipOf(User user, Community community) {
        entityManager.flush();
        return jdbcTemplate.queryForObject("SELECT id FROM community_memberships WHERE user_id = ? "
                + "AND community_id = ?", UUID.class, user.getId(), community.getId());
    }

    /**
     * The full name and personal ID the account holds, as the copy must hold them.
     */
    private List<String> identityOf(User user) {
        entityManager.flush();
        return jdbcTemplate.queryForObject("SELECT full_name, personal_id FROM users WHERE id = ?",
                (row, number) -> Arrays.asList(row.getString(1), row.getString(2)), user.getId());
    }

    private List<String> copy(String table, String prefix, UUID rowId) {
        entityManager.flush();
        return jdbcTemplate.queryForObject("SELECT " + prefix + "_full_name, " + prefix + "_personal_id FROM " + table
                + " WHERE id = ?", (row, number) -> Arrays.asList(row.getString(1), row.getString(2)), rowId);
    }
}
