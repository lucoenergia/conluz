package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.disable.DisableSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.disable.SupplyWithPlantCannotBeDisabledException;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.SupplyPartitionCoefficient;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyOutPeriodOverlapsPartitionCoefficientException;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.domain.production.plant.PlantMother;
import org.lucoenergia.conluz.domain.production.plant.SupplyDisabledException;
import org.lucoenergia.conluz.domain.production.plant.create.CreatePlantService;
import org.lucoenergia.conluz.domain.production.plant.delete.DeletePlantRepository;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreementStatus;
import org.lucoenergia.conluz.domain.production.sharingagreement.activation.CoefficientActivationException;
import org.lucoenergia.conluz.domain.production.sharingagreement.activation.CoefficientActivationErrorCode;
import org.lucoenergia.conluz.domain.production.sharingagreement.activation.CoefficientActivationService;
import org.lucoenergia.conluz.domain.production.sharingagreement.delete.DeleteSharingAgreementRepository;
import org.lucoenergia.conluz.domain.shared.PlantId;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.supply.create.BaseSupplyCreationRaceTest;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lucoenergia.conluz.infrastructure.admin.supply.status.SupplyOutPeriodTestFixture.QUARTER;

/**
 * A status action and a coefficient date write or a plant write on the same supply run one after the other (SUP-021):
 * the second reads what the first left, so exactly one succeeds and the other is refused with its own 409, whichever
 * starts first, with no deadlock. Commits, since the race is between two transactions; what it commits is deleted
 * afterwards. The test clock's today is 2026-01-01.
 */
class SupplyOutPeriodRaceIntegrationTest extends BaseSupplyCreationRaceTest {

    private static final LocalDate JANUARY_2025 = LocalDate.of(2025, 1, 1);
    private static final LocalDate JULY_1 = LocalDate.of(2025, 7, 1);
    private static final LocalDate AUGUST_1 = LocalDate.of(2025, 8, 1);

    @Autowired
    private SupplyOutPeriodTestFixture fixture;
    @Autowired
    private DisableSupplyService disableSupplyService;
    @Autowired
    private CoefficientActivationService coefficientActivationService;
    @Autowired
    private CreatePlantService createPlantService;
    @Autowired
    private DeleteSharingAgreementRepository deleteSharingAgreementRepository;
    @Autowired
    private DeletePlantRepository deletePlantRepository;

    private final List<UUID> plants = new CopyOnWriteArrayList<>();
    private final List<SharingAgreement> agreements = new CopyOnWriteArrayList<>();

    /**
     * Runs before the base class deletes the supplies, users and communities: coefficients, then agreements, then
     * plants, in foreign-key order.
     */
    @AfterEach
    void deleteTheCoefficientsAgreementsAndPlants() {
        for (SharingAgreement agreement : agreements) {
            // No port deletes a dated agreement's coefficients: only a DRAFT's are ever replaced
            jdbcTemplate.update("DELETE FROM supply_partition_coefficient WHERE sharing_agreement_id = ?",
                    agreement.getId());
            deleteSharingAgreementRepository.delete(agreement.getPlantId(), agreement.getId());
        }
        for (UUID plant : plants) {
            deletePlantRepository.delete(PlantId.of(plant));
        }
    }

    @Test
    @DisplayName("SUP-021 SHA-007 AC18 an activation of a coefficient of 25 % made while the supply is being disabled waits, "
            + "reads the exit, and is refused; the coefficient stays pending")
    void anActivationDuringADisableIsRefused() throws Exception {
        Race race = new Race();

        Throwable activation = runWhileHeld(race::disable, race::activate);

        assertRefusedAsOutOfCommunity(activation);
        assertThat(race.exitRecorded()).isTrue();
        assertThat(race.validFrom()).isZero();
    }

    @Test
    @DisplayName("SUP-021 AC18 a disable made while a coefficient of 25 % is being activated waits, reads the "
            + "coefficient, and is refused; no exit is recorded")
    void aDisableDuringAnActivationIsRefused() throws Exception {
        Race race = new Race();

        Throwable disable = runWhileHeld(race::activate, race::disable);

        assertThat(disable).isInstanceOf(SupplyOutPeriodOverlapsPartitionCoefficientException.class);
        assertThat(race.exitRecorded()).isFalse();
        assertThat(race.validFrom()).isOne();
    }

    @Test
    @DisplayName("SUP-021 AC18 a plant created on a supply while it is being disabled waits, reads the exit, and is "
            + "refused with SUPPLY_DISABLED")
    void aPlantCreatedDuringADisableIsRefused() throws Exception {
        Race race = new Race();

        Throwable creation = runWhileHeld(race::disable, race::createPlant);

        assertThat(creation).isInstanceOf(SupplyDisabledException.class);
        assertThat(race.exitRecorded()).isTrue();
        assertThat(race.plants()).isZero();
    }

    @Test
    @DisplayName("SUP-021 AC18 a disable made while a plant is being created on the supply waits, reads the plant, "
            + "and is refused with SUPPLY_HAS_PLANTS")
    void aDisableDuringAPlantCreationIsRefused() throws Exception {
        Race race = new Race();

        Throwable disable = runWhileHeld(race::createPlant, race::disable);

        assertThat(disable).isInstanceOf(SupplyWithPlantCannotBeDisabledException.class);
        assertThat(race.exitRecorded()).isFalse();
        assertThat(race.plants()).isOne();
    }

    @Test
    @DisplayName("SUP-021 AC18 a reopen of the supply's closed coefficient made while the supply is being disabled "
            + "waits, reads the exit, and is refused; the coefficient stays closed")
    void aReopenDuringADisableIsRefused() throws Exception {
        Race race = new Race();
        race.closeAtExit();

        Throwable reopen = runWhileHeld(race::disable, race::reopen);

        assertRefusedAsOutOfCommunity(reopen);
        assertThat(race.exitRecorded()).isTrue();
        assertThat(race.open()).isZero();
    }

    @Test
    @DisplayName("SUP-021 AC18 a disable made while the supply's closed coefficient is being reopened waits, reads "
            + "the open coefficient, and is refused")
    void aDisableDuringAReopenIsRefused() throws Exception {
        Race race = new Race();
        race.closeAtExit();

        Throwable disable = runWhileHeld(race::reopen, race::disable);

        assertThat(disable).isInstanceOf(SupplyOutPeriodOverlapsPartitionCoefficientException.class);
        assertThat(race.exitRecorded()).isFalse();
        assertThat(race.open()).isOne();
    }

    private static void assertRefusedAsOutOfCommunity(Throwable refusal) {
        assertThat(refusal).isInstanceOf(CoefficientActivationException.class);
        assertThat(((CoefficientActivationException) refusal).getErrors())
                .extracting(error -> error.getCode())
                .containsExactly(CoefficientActivationErrorCode.SUPPLY_OUT_OF_COMMUNITY);
    }

    /**
     * A supply of a community with a plant on another supply, and a coefficient of 25 % of the supply in a published
     * agreement of that plant, pending.
     */
    private class Race {

        private final User admin;
        private final Supply supply;
        private final Plant plant;
        private final SharingAgreement agreement;
        private final SupplyPartitionCoefficient coefficient;

        Race() {
            Community community = newCommunity();
            admin = newMemberOf(community);
            supply = createSupply(newMemberOf(community), community, SupplyMother.randomCups());
            plant = fixture.plantOn(createSupply(newMemberOf(community), community, SupplyMother.randomCups()));
            plants.add(plant.getId());
            agreement = fixture.agreement(plant, SharingAgreementStatus.PUBLISHED);
            agreements.add(agreement);
            coefficient = fixture.coefficient(agreement, supply, QUARTER, null, null);
        }

        void closeAtExit() {
            coefficientActivationService.setValidFrom(plant.getId(), agreement.getId(), JANUARY_2025,
                    List.of(coefficient.getId()));
            coefficientActivationService.setValidTo(plant.getId(), agreement.getId(), JULY_1,
                    List.of(coefficient.getId()));
        }

        void disable() {
            disableSupplyService.disable(SupplyId.of(supply.getId()), JULY_1, UserId.of(admin.getId()));
        }

        void activate() {
            coefficientActivationService.setValidFrom(plant.getId(), agreement.getId(), AUGUST_1,
                    List.of(coefficient.getId()));
        }

        void reopen() {
            coefficientActivationService.setValidTo(plant.getId(), agreement.getId(), null,
                    List.of(coefficient.getId()));
        }

        void createPlant() {
            Plant created = createPlantService.create(PlantMother.random(supply).build(),
                    SupplyId.of(supply.getId()));
            plants.add(created.getId());
        }

        boolean exitRecorded() {
            return count("SELECT count(*) FROM supply_status_changes WHERE supply_id = ? AND enabled = false",
                    supply.getId()) == 1
                    && count("SELECT count(*) FROM supplies WHERE id = ? AND enabled = false", supply.getId()) == 1;
        }

        int validFrom() {
            return count("SELECT count(*) FROM supply_partition_coefficient WHERE id = ? AND valid_from IS NOT NULL",
                    coefficient.getId());
        }

        int open() {
            return count("SELECT count(*) FROM supply_partition_coefficient WHERE id = ? AND valid_from IS NOT NULL "
                    + "AND valid_to IS NULL", coefficient.getId());
        }

        int plants() {
            return count("SELECT count(*) FROM plants WHERE supply_id = ?", supply.getId());
        }
    }
}
