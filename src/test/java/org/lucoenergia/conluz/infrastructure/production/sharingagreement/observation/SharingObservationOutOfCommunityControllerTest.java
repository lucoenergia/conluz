package org.lucoenergia.conluz.infrastructure.production.sharingagreement.observation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.SaveSupplyPartitionCoefficientRepository;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.domain.production.plant.create.CreatePlantRepository;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreementStatus;
import org.lucoenergia.conluz.domain.production.sharingagreement.create.CreateSharingAgreementRepository;
import org.lucoenergia.conluz.infrastructure.admin.supply.status.SupplyOutPeriodTestFixture;
import org.lucoenergia.conluz.infrastructure.datadis.DatadisConsumptionInfluxFixture;
import org.lucoenergia.conluz.infrastructure.production.datadis.DatadisProductionInfluxFixture;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ResponseContractAssertions.assertMatchesContract;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The observed sharing reads every supply of the plant's agreements whatever its status, out periods included
 * (OBS-019, #654): a supply that left its community and still receives β is the anomaly it exists to detect
 * (ADR-0007 §4–§5).
 *
 * <p>The plant's supplies move from agreement A to agreement B on 1 November 2025, and B no longer includes the
 * leaving supply. The distributor applies B, so the staying supply receives the whole production from that day, but
 * the leaving supply still receives 30 % of it, a share no agreement registers. The application clock starts on
 * 2026-01-01, so the analysis ends with December 2025.
 *
 * <p>{@code @Transactional}, so nothing it creates in PostgreSQL outlives it; the lazy loads of the same operation
 * outside a transaction are covered by {@link SharingObservationControllerTest}.
 */
@Transactional
class SharingObservationOutOfCommunityControllerTest extends BaseControllerTest {

    private static final LocalDate FIRST_DAY = LocalDate.parse("2025-09-01");
    private static final LocalDate CHANGE = LocalDate.parse("2025-11-01");
    private static final LocalDate LAST_DAY = LocalDate.parse("2025-12-31");
    private static final float HOURLY_PRODUCTION_KWH = 5f;

    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateCommunityRepository createCommunityRepository;
    @Autowired
    private CreateSupplyRepository createSupplyRepository;
    @Autowired
    private CreatePlantRepository createPlantRepository;
    @Autowired
    private CreateSharingAgreementRepository createSharingAgreementRepository;
    @Autowired
    private SaveSupplyPartitionCoefficientRepository saveSupplyPartitionCoefficientRepository;
    @Autowired
    private DatadisConsumptionInfluxFixture consumptionFixture;
    @Autowired
    private DatadisProductionInfluxFixture productionFixture;
    @Autowired
    private SupplyOutPeriodTestFixture outPeriods;
    @Autowired
    private ObjectMapper objectMapper;

    private ObservedSharingTestData data;
    private Community community;
    private Plant plant;
    private Supply leaving;
    private SharingAgreement a;

    @BeforeEach
    void givenASupplyThatStillReceivesItsShareAfterLeavingTheAgreement() {
        data = new ObservedSharingTestData(createUserRepository, createCommunityRepository, createSupplyRepository,
                createPlantRepository, createSharingAgreementRepository,
                saveSupplyPartitionCoefficientRepository, consumptionFixture, productionFixture);
        community = data.community();
        plant = data.plant(community, 100);
        Supply staying = data.supply(community);
        leaving = data.supply(community);

        a = data.agreement(plant, "A", SharingAgreementStatus.SUPERSEDED,
                LocalDate.parse("2025-08-10"));
        SharingAgreement b = data.agreement(plant, "B", SharingAgreementStatus.PUBLISHED,
                LocalDate.parse("2025-10-10"));
        data.coefficient(staying, plant, a, "0.6", LocalDate.parse("2025-08-25"), CHANGE);
        data.coefficient(leaving, plant, a, "0.4", LocalDate.parse("2025-08-25"), CHANGE);
        data.coefficient(staying, plant, b, "1", CHANGE, null);

        data.plantProduces(plant, FIRST_DAY, LAST_DAY, HOURLY_PRODUCTION_KWH);
        data.supplyReceives(staying, FIRST_DAY, CHANGE.minusDays(1), 0.6f * HOURLY_PRODUCTION_KWH);
        data.supplyReceives(staying, CHANGE, LAST_DAY, HOURLY_PRODUCTION_KWH);
        data.supplyReceives(leaving, FIRST_DAY, CHANGE.minusDays(1), 0.4f * HOURLY_PRODUCTION_KWH);
        // The anomaly: the leaving supply still receives a share after B left it out, which no agreement registers.
        data.supplyReceives(leaving, CHANGE, LAST_DAY, 0.3f * HOURLY_PRODUCTION_KWH);
    }

    @AfterEach
    void clearWrittenSeries() {
        data.clear();
    }

    @Test
    @DisplayName("OBS-019 AC11 a supply that left its community and still receives β is reported with its anomaly, "
            + "exactly as an enabled supply is")
    void aSupplyThatLeftItsCommunityIsReportedAsAnEnabledOne() throws Exception {
        String admin = loginAsCommunityAdmin(community.getId());
        String whileEnabled = plantObservation(admin);

        // The supply leaves its community on the day it left the agreement, and is disabled today.
        outPeriods.disable(leaving, CHANGE);
        String afterItsExit = plantObservation(admin);

        assertEquals(objectMapper.readTree(whileEnabled), objectMapper.readTree(afterItsExit));
        String anomaly = "$.sharingAgreements[?(@.sharingAgreement.id == '" + a.getId() + "')]"
                + ".anomalies[?(@.supply.id == '" + leaving.getId() + "')]";
        assertEquals(List.of("UNKNOWN_COEFFICIENT"), JsonPath.read(afterItsExit, anomaly + ".type"));
        assertEquals(List.of("2025-11-01"), JsonPath.read(afterItsExit, anomaly + ".start.from"));
        assertEquals(List.of(0.3), JsonPath.read(afterItsExit, anomaly + ".observedBeta"));
        List<String> analysed = JsonPath.read(afterItsExit, "$.analysis.suppliesWithValidDays[*].id");
        assertTrue(analysed.contains(leaving.getId().toString()), () -> "not analysed: " + analysed);
        assertMatchesContract(mockMvc, objectMapper, "PlantSharingObservationResponse", afterItsExit);
    }

    private String plantObservation(String admin) throws Exception {
        return mockMvc.perform(get("/api/v1/plants/{plantId}/sharing-agreements/observation", plant.getId())
                        .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }
}
