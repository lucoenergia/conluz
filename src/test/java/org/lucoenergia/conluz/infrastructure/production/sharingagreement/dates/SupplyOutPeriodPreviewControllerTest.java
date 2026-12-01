package org.lucoenergia.conluz.infrastructure.production.sharingagreement.dates;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.SupplyPartitionCoefficient;
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreementStatus;
import org.lucoenergia.conluz.infrastructure.admin.supply.status.SupplyOutPeriodTestFixture;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lucoenergia.conluz.infrastructure.admin.supply.status.SupplyOutPeriodTestFixture.QUARTER;
import static org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ErrorContractAssertions.assertMatchesErrorContract;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The preview refuses a body exactly as the write refuses it when the write would reach a supply's out period
 * (SHA-014, SHA-021): the same per-item errors, and nothing written by either.
 */
@Transactional
class SupplyOutPeriodPreviewControllerTest extends BaseControllerTest {

    /** 11:00 in Madrid on 2026-12-01. */
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final LocalDate JANUARY_2025 = LocalDate.of(2025, 1, 1);
    private static final LocalDate MAY_1 = LocalDate.of(2026, 5, 1);
    private static final LocalDate JUNE_1 = LocalDate.of(2026, 6, 1);
    private static final LocalDate JULY_1 = LocalDate.of(2026, 7, 1);
    private static final LocalDate AUGUST_1 = LocalDate.of(2026, 8, 1);

    @Autowired
    private SupplyOutPeriodTestFixture fixture;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EntityManager entityManager;

    private String adminToken;
    private Plant plant;
    private SharingAgreement agreement;
    private SharingAgreement next;
    private Supply out;
    private Supply in;

    @BeforeEach
    void givenAPlantWithTwoAgreementsAndASupplyOutSinceJuly() throws Exception {
        travelTo(NOW);
        Community community = fixture.community();
        adminToken = loginAsCommunityAdmin(community.getId());
        plant = fixture.plant(community);
        agreement = fixture.agreement(plant, SharingAgreementStatus.PUBLISHED);
        next = fixture.agreement(plant, SharingAgreementStatus.PUBLISHED);
        out = fixture.supply(community);
        fixture.disable(out, JULY_1);
        in = fixture.supply(community);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "AC9 a placement into the out period",
            "AC10 a placement left open into the out period",
            "AC12 a correction whose join extends an unnamed predecessor",
            "AC13 a requested leaving closure that extends a coefficient"})
    @DisplayName("SHA-021 SHA-014 AC14 the preview answers the write's per-item errors for the same body, and neither "
            + "writes anything")
    void thePreviewAnswersTheWritesErrors(String scenario) throws Exception {
        Request request = request(scenario);
        List<Map<String, Object>> before = coefficients();

        String preview = refused("preview-dates", request);
        String write = refused("set-dates", request);

        assertMatchesErrorContract(mockMvc, objectMapper, "previewPartitionCoefficientDates", 409, preview);
        JsonNode previewErrors = objectMapper.readTree(preview).path("errors");
        assertThat(previewErrors).isNotEmpty();
        assertThat(previewErrors).allSatisfy(error ->
                assertThat(error.path("code").asText()).isEqualTo("SUPPLY_OUT_OF_COMMUNITY"));
        assertThat(previewErrors).isEqualTo(objectMapper.readTree(write).path("errors"));
        assertThat(coefficients()).isEqualTo(before);
    }

    private record Request(SharingAgreement target, String body) {
    }

    private Request request(String scenario) throws Exception {
        switch (scenario.substring(0, scenario.indexOf(' '))) {
            case "AC9" -> {
                SupplyPartitionCoefficient pending = fixture.coefficient(agreement, out, QUARTER, null, null);
                SupplyPartitionCoefficient other = fixture.coefficient(agreement, in, QUARTER, null, null);
                return new Request(agreement, body(Map.of(pending, AUGUST_1, other, AUGUST_1), Map.of()));
            }
            case "AC10" -> {
                SupplyPartitionCoefficient pending = fixture.coefficient(agreement, out, QUARTER, null, null);
                return new Request(agreement, body(Map.of(pending, LocalDate.of(2026, 3, 1)), Map.of()));
            }
            case "AC12" -> {
                fixture.coefficient(agreement, out, QUARTER, JANUARY_2025, JUNE_1);
                SupplyPartitionCoefficient zero = fixture.coefficient(next, out, BigDecimal.ZERO, JUNE_1, null);
                return new Request(next, body(Map.of(zero, AUGUST_1), Map.of()));
            }
            case "AC13" -> {
                fixture.coefficient(agreement, out, QUARTER, JANUARY_2025, JUNE_1);
                SupplyPartitionCoefficient staying = fixture.coefficient(next, in, QUARTER, null, null);
                return new Request(next, body(Map.of(staying, MAY_1), Map.of(out, AUGUST_1)));
            }
            default -> throw new IllegalArgumentException(scenario);
        }
    }

    private String body(Map<SupplyPartitionCoefficient, LocalDate> coefficients,
                        Map<Supply, LocalDate> leavingClosures) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "coefficients", coefficients.entrySet().stream().map(entry -> Map.of(
                        "coefficientId", entry.getKey().getId().toString(),
                        "validFrom", entry.getValue().toString())).toList(),
                "leavingClosures", leavingClosures.entrySet().stream().map(entry -> Map.of(
                        "supplyId", entry.getKey().getId().toString(),
                        "closedOn", entry.getValue().toString())).toList()));
    }

    private String refused(String action, Request request) throws Exception {
        return mockMvc.perform(post("/api/v1/plants/" + plant.getId() + "/sharing-agreements/"
                        + request.target().getId() + "/partition-coefficients/" + action)
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "en")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request.body()))
                .andExpect(status().isConflict())
                .andReturn().getResponse().getContentAsString();
    }

    private List<Map<String, Object>> coefficients() {
        entityManager.flush();
        entityManager.clear();
        return jdbcTemplate.queryForList("SELECT id, valid_from, valid_to FROM supply_partition_coefficient "
                + "WHERE plant_id = ? ORDER BY id", plant.getId());
    }
}
