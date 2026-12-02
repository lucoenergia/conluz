package org.lucoenergia.conluz.infrastructure.production.sharingagreement.activation;

import java.util.concurrent.CopyOnWriteArrayList;
import org.lucoenergia.conluz.infrastructure.shared.CommunityTestDataCleanup;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.GetSupplyPartitionCoefficientRepository;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.SaveSupplyPartitionCoefficientRepository;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.SupplyPartitionCoefficient;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.domain.production.plant.PlantMother;
import org.lucoenergia.conluz.domain.production.plant.create.CreatePlantRepository;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreementStatus;
import org.lucoenergia.conluz.domain.production.sharingagreement.activation.CoefficientActivationService;
import org.lucoenergia.conluz.domain.production.sharingagreement.create.CreateSharingAgreementRepository;
import org.lucoenergia.conluz.domain.production.sharingagreement.dates.CoefficientDate;
import org.lucoenergia.conluz.domain.production.sharingagreement.dates.CoefficientDatesRequest;
import org.lucoenergia.conluz.domain.production.sharingagreement.dates.SetCoefficientDatesService;
import org.lucoenergia.conluz.domain.production.sharingagreement.publish.PublishSharingAgreementRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.lucoenergia.conluz.infrastructure.shared.BaseIntegrationTest;
import org.lucoenergia.conluz.infrastructure.shared.db.LockWaitTestSupport;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Two date writes on the same plant, ordered with the lock wait of {@link LockWaitTestSupport}: the first holds its
 * transaction open until the second is blocked. Not transactional itself, so that each write commits as a request's
 * own transaction does.
 */
class CoefficientDateWriteConcurrencyTest extends BaseIntegrationTest {

    private static final LocalDate FIRST_START = LocalDate.of(2023, 1, 1);
    private static final LocalDate EARLIER_ACTIVATION = LocalDate.of(2024, 1, 1);
    private static final LocalDate LATER_ACTIVATION = LocalDate.of(2024, 6, 1);

    @Autowired
    private CommunityTestDataCleanup cleanup;

    private final List<UUID> communities = new CopyOnWriteArrayList<>();

    @AfterEach
    void deleteWhatTheCommunitiesHold() {
        cleanup.deleteWhatTheyHold(communities);
        communities.clear();
    }

    @Autowired
    private CoefficientActivationService service;
    @Autowired
    private SetCoefficientDatesService setDatesService;
    @Autowired
    private GetSupplyPartitionCoefficientRepository getCoefficientRepository;
    @Autowired
    private SaveSupplyPartitionCoefficientRepository saveCoefficientRepository;
    @Autowired
    private CreateSharingAgreementRepository createSharingAgreementRepository;
    @Autowired
    private PublishSharingAgreementRepository publishSharingAgreementRepository;
    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateCommunityRepository createCommunityRepository;
    @Autowired
    private CreateSupplyRepository createSupplyRepository;
    @Autowired
    private CreatePlantRepository createPlantRepository;
    @Autowired
    private ZoneResolver zoneResolver;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * Without the lock, the second activation would read the first row as still open, and close it again at its own
     * date once the first activation committed: the first activation's cascade would be lost, and its coefficient
     * would overlap the second one, which the exclusion constraint refuses at commit.
     */
    @Test
    @DisplayName("SHA-007 two activations of the same supply at the same time both succeed, and neither loses the other's cascade")
    void twoActivationsAtTheSameTime_bothSucceed_andKeepBothCascades() throws Exception {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        communities.add(community.getId());
        Plant plant = createPlant(community);
        Supply supply = createSupply(community);
        SharingAgreement firstAgreement = publishedAgreement(plant);
        SupplyPartitionCoefficient first = pending(supply, plant, firstAgreement);
        service.setValidFrom(plant.getId(), firstAgreement.getId(), FIRST_START, List.of(first.getId()));
        SharingAgreement earlierAgreement = publishedAgreement(plant);
        SupplyPartitionCoefficient earlier = pending(supply, plant, earlierAgreement);
        SharingAgreement laterAgreement = publishedAgreement(plant);
        SupplyPartitionCoefficient later = pending(supply, plant, laterAgreement);

        Throwable secondOutcome = LockWaitTestSupport.runWhileHeld(transactionManager, jdbcTemplate,
                () -> service.setValidFrom(plant.getId(), earlierAgreement.getId(), EARLIER_ACTIVATION,
                        List.of(earlier.getId())),
                () -> service.setValidFrom(plant.getId(), laterAgreement.getId(), LATER_ACTIVATION,
                        List.of(later.getId())));

        assertThat(secondOutcome).isNull();
        assertThat(timeline(plant, supply)).containsExactly(
                new Period(first.getId(), at(FIRST_START), at(EARLIER_ACTIVATION)),
                new Period(earlier.getId(), at(EARLIER_ACTIVATION), at(LATER_ACTIVATION)),
                new Period(later.getId(), at(LATER_ACTIVATION), null));
    }

    /**
     * Without the lock, the placement between the two would read the first row as still open and give the new
     * coefficient no end, overlapping the one appended at the same time.
     */
    @Test
    @DisplayName("SHA-007 a coefficient placed between two while the later one is appended at the same time ends where the appended one starts")
    void placementBetweenWhileAppending_seesTheAppendedCoefficient() throws Exception {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        communities.add(community.getId());
        Plant plant = createPlant(community);
        Supply supply = createSupply(community);
        SharingAgreement firstAgreement = publishedAgreement(plant);
        SupplyPartitionCoefficient first = pending(supply, plant, firstAgreement);
        service.setValidFrom(plant.getId(), firstAgreement.getId(), FIRST_START, List.of(first.getId()));
        SharingAgreement appendedAgreement = publishedAgreement(plant);
        SupplyPartitionCoefficient appended = pending(supply, plant, appendedAgreement);
        SharingAgreement betweenAgreement = publishedAgreement(plant);
        SupplyPartitionCoefficient between = pending(supply, plant, betweenAgreement);

        Throwable secondOutcome = LockWaitTestSupport.runWhileHeld(transactionManager, jdbcTemplate,
                () -> service.setValidFrom(plant.getId(), appendedAgreement.getId(), LATER_ACTIVATION,
                        List.of(appended.getId())),
                () -> service.setValidFrom(plant.getId(), betweenAgreement.getId(), EARLIER_ACTIVATION,
                        List.of(between.getId())));

        assertThat(secondOutcome).isNull();
        assertThat(timeline(plant, supply)).containsExactly(
                new Period(first.getId(), at(FIRST_START), at(EARLIER_ACTIVATION)),
                new Period(between.getId(), at(EARLIER_ACTIVATION), at(LATER_ACTIVATION)),
                new Period(appended.getId(), at(LATER_ACTIVATION), null));
    }

    /**
     * Without the lock, setting the dates would read the first row as still open, end the new coefficient nowhere and
     * overlap the one activated at the same time, which the exclusion constraint refuses at commit.
     */
    @Test
    @DisplayName("SHA-007 setting dates while an activation of the same supply runs waits for it, and places the coefficient on the timeline it left")
    void setDatesWhileActivating_waitsForThePlantLock() throws Exception {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        communities.add(community.getId());
        Plant plant = createPlant(community);
        Supply supply = createSupply(community);
        SharingAgreement firstAgreement = publishedAgreement(plant);
        SupplyPartitionCoefficient first = pending(supply, plant, firstAgreement);
        service.setValidFrom(plant.getId(), firstAgreement.getId(), FIRST_START, List.of(first.getId()));
        SharingAgreement laterAgreement = publishedAgreement(plant);
        SupplyPartitionCoefficient later = pending(supply, plant, laterAgreement);
        SharingAgreement datedAgreement = publishedAgreement(plant);
        SupplyPartitionCoefficient dated = pending(supply, plant, datedAgreement);

        Throwable secondOutcome = LockWaitTestSupport.runWhileHeld(transactionManager, jdbcTemplate,
                () -> service.setValidFrom(plant.getId(), laterAgreement.getId(), LATER_ACTIVATION,
                        List.of(later.getId())),
                () -> setDatesService.setDates(plant.getId(), datedAgreement.getId(), new CoefficientDatesRequest(
                        List.of(new CoefficientDate(dated.getId(), EARLIER_ACTIVATION)), List.of())));

        assertThat(secondOutcome).isNull();
        assertThat(timeline(plant, supply)).containsExactly(
                new Period(first.getId(), at(FIRST_START), at(EARLIER_ACTIVATION)),
                new Period(dated.getId(), at(EARLIER_ACTIVATION), at(LATER_ACTIVATION)),
                new Period(later.getId(), at(LATER_ACTIVATION), null));
    }

    private record Period(UUID id, Instant validFrom, Instant validTo) {
    }

    private List<Period> timeline(Plant plant, Supply supply) {
        return getCoefficientRepository.findAllByPlantIdAndSupplyIdIn(plant.getId(), List.of(supply.getId())).stream()
                .filter(coefficient -> coefficient.getValidFrom() != null)
                .sorted(Comparator.comparing(SupplyPartitionCoefficient::getValidFrom))
                .map(coefficient -> new Period(coefficient.getId(), coefficient.getValidFrom(), coefficient.getValidTo()))
                .toList();
    }

    private Instant at(LocalDate date) {
        return date.atStartOfDay(zoneResolver.resolveApplicationZoneId()).toInstant();
    }

    private Plant createPlant(Community community) {
        Supply ownSupply = createSupply(community);
        return createPlantRepository.create(PlantMother.random(ownSupply).build(), SupplyId.of(ownSupply.getId()));
    }

    private Supply createSupply(Community community) {
        User owner = UserMother.randomUser();
        createUserRepository.create(owner);
        return createSupplyRepository.create(SupplyMother.random(owner).build(), UserId.of(owner.getId()),
                community.getId());
    }

    private SharingAgreement publishedAgreement(Plant plant) {
        SharingAgreement draft = createSharingAgreementRepository.create(new SharingAgreement.Builder()
                .withId(UUID.randomUUID())
                .withPlantId(plant.getId())
                .withName("Agreement " + UUID.randomUUID())
                .withStatus(SharingAgreementStatus.DRAFT)
                .withNominalPowerKW(BigDecimal.TEN)
                .withCreatedAt(Instant.now())
                .build());
        return publishSharingAgreementRepository.publish(plant.getId(), draft.getId());
    }

    /**
     * A pending row, exactly as materialisation writes one: no validFrom, no validTo.
     */
    private SupplyPartitionCoefficient pending(Supply supply, Plant plant, SharingAgreement agreement) {
        return saveCoefficientRepository.save(new SupplyPartitionCoefficient.Builder()
                .withId(UUID.randomUUID())
                .withSupplyId(supply.getId())
                .withPlantId(plant.getId())
                .withSharingAgreementId(agreement.getId())
                .withCoefficient(BigDecimal.ONE)
                .withValidFrom(null)
                .withValidTo(null)
                .withCreatedAt(Instant.now())
                .build());
    }
}
