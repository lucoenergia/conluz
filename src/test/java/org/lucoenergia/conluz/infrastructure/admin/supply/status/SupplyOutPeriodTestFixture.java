package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.disable.DisableSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.enable.EnableSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.SaveSupplyPartitionCoefficientRepository;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.SupplyPartitionCoefficient;
import org.lucoenergia.conluz.domain.admin.supply.status.CreateSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusChange;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.domain.production.plant.PlantMother;
import org.lucoenergia.conluz.domain.production.plant.create.CreatePlantRepository;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreementStatus;
import org.lucoenergia.conluz.domain.production.sharingagreement.create.CreateSharingAgreementRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Builds supplies with dated status changes, plants, agreements and dated partition coefficients through the domain
 * repositories, for the tests of the rules between a supply's out periods and its coefficients (SUP-019..SUP-021,
 * SHA-021, PLT-006). The repositories write what they are given: no status action or coefficient date write runs, so
 * a test can build a timeline those actions would refuse, such as one that already breaks the rules.
 */
@Profile("test")
@Component
public class SupplyOutPeriodTestFixture {

    public static final BigDecimal QUARTER = new BigDecimal("0.250000");

    private final CreateCommunityRepository createCommunityRepository;
    private final CreateUserRepository createUserRepository;
    private final CreateSupplyRepository createSupplyRepository;
    private final DisableSupplyRepository disableSupplyRepository;
    private final EnableSupplyRepository enableSupplyRepository;
    private final CreateSupplyStatusChangeRepository createStatusChangeRepository;
    private final CreatePlantRepository createPlantRepository;
    private final CreateSharingAgreementRepository createSharingAgreementRepository;
    private final SaveSupplyPartitionCoefficientRepository saveCoefficientRepository;
    private final ZoneResolver zoneResolver;

    public SupplyOutPeriodTestFixture(CreateCommunityRepository createCommunityRepository,
                                      CreateUserRepository createUserRepository,
                                      CreateSupplyRepository createSupplyRepository,
                                      DisableSupplyRepository disableSupplyRepository,
                                      EnableSupplyRepository enableSupplyRepository,
                                      CreateSupplyStatusChangeRepository createStatusChangeRepository,
                                      CreatePlantRepository createPlantRepository,
                                      CreateSharingAgreementRepository createSharingAgreementRepository,
                                      SaveSupplyPartitionCoefficientRepository saveCoefficientRepository,
                                      ZoneResolver zoneResolver) {
        this.createCommunityRepository = createCommunityRepository;
        this.createUserRepository = createUserRepository;
        this.createSupplyRepository = createSupplyRepository;
        this.disableSupplyRepository = disableSupplyRepository;
        this.enableSupplyRepository = enableSupplyRepository;
        this.createStatusChangeRepository = createStatusChangeRepository;
        this.createPlantRepository = createPlantRepository;
        this.createSharingAgreementRepository = createSharingAgreementRepository;
        this.saveCoefficientRepository = saveCoefficientRepository;
        this.zoneResolver = zoneResolver;
    }

    public Community community() {
        return createCommunityRepository.create(CommunityMother.random().build());
    }

    /**
     * An enabled supply with no status change.
     */
    public Supply supply(Community community) {
        return supply(community, true);
    }

    /**
     * A supply disabled before status changes were dated: it has no change, and is out for its whole history
     * (SUP-016).
     */
    public Supply legacyDisabledSupply(Community community) {
        return supply(community, false);
    }

    /**
     * Records that the supply left its community at {@code date}, and disables it, as a status action would.
     */
    public void disable(Supply supply, LocalDate date) {
        disableSupplyRepository.disable(SupplyId.of(supply.getId()));
        record(supply, false, date);
    }

    /**
     * Records that the supply rejoined its community at {@code date}, and enables it, as a status action would.
     */
    public void enable(Supply supply, LocalDate date) {
        enableSupplyRepository.enable(SupplyId.of(supply.getId()));
        record(supply, true, date);
    }

    /**
     * A plant on a new supply of the community.
     */
    public Plant plant(Community community) {
        return plantOn(supply(community));
    }

    public Plant plantOn(Supply supply) {
        return createPlantRepository.create(PlantMother.random(supply).build(), SupplyId.of(supply.getId()));
    }

    public SharingAgreement agreement(Plant plant, SharingAgreementStatus status) {
        return createSharingAgreementRepository.create(new SharingAgreement.Builder()
                .withId(UUID.randomUUID())
                .withPlantId(plant.getId())
                .withName("Agreement " + UUID.randomUUID())
                .withStatus(status)
                .withCreatedAt(Instant.now())
                .build());
    }

    /**
     * A coefficient of the supply in the agreement, valid during {@code [validFrom, validTo)}, each date starting at
     * midnight in the zone the coefficient date writes use; a null {@code validFrom} leaves it pending, a null
     * {@code validTo} open.
     */
    public SupplyPartitionCoefficient coefficient(SharingAgreement agreement, Supply supply, BigDecimal value,
                                                  LocalDate validFrom, LocalDate validTo) {
        return saveCoefficientRepository.save(new SupplyPartitionCoefficient.Builder()
                .withId(UUID.randomUUID())
                .withSupplyId(supply.getId())
                .withPlantId(agreement.getPlantId())
                .withSharingAgreementId(agreement.getId())
                .withCoefficient(value)
                .withValidFrom(instant(validFrom))
                .withValidTo(instant(validTo))
                .withCreatedAt(Instant.now())
                .build());
    }

    public Instant instant(LocalDate date) {
        return date == null ? null : date.atStartOfDay(zoneResolver.resolveApplicationZoneId()).toInstant();
    }

    private Supply supply(Community community, boolean enabled) {
        User owner = UserMother.randomUser();
        createUserRepository.create(owner);
        return createSupplyRepository.create(SupplyMother.random().withEnabled(enabled).build(),
                UserId.of(owner.getId()), community.getId());
    }

    private void record(Supply supply, boolean enabled, LocalDate date) {
        createStatusChangeRepository.create(new SupplyStatusChange.Builder()
                .withId(UUID.randomUUID())
                .withSupplyId(SupplyId.of(supply.getId()))
                .withEnabled(enabled)
                .withEffectiveDate(date)
                .withChangedAt(Instant.now())
                .build());
    }
}
