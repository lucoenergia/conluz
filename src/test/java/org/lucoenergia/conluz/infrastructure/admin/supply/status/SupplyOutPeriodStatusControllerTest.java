package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreementStatus;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lucoenergia.conluz.infrastructure.admin.supply.status.SupplyOutPeriodTestFixture.QUARTER;
import static org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ErrorContractAssertions.assertMatchesErrorContract;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The status actions of a supply against its partition coefficients and its plant: a status write is refused when the
 * out periods it leaves overlap an activated coefficient above 0 of the supply, in any plant (SUP-019), and a supply a
 * plant is attached to is never disabled (SUP-020).
 */
@Transactional
class SupplyOutPeriodStatusControllerTest extends BaseControllerTest {

    /** 11:00 in Madrid on 2026-12-01. */
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final LocalDate JULY_1 = LocalDate.of(2026, 7, 1);
    private static final LocalDate SEPTEMBER_1 = LocalDate.of(2026, 9, 1);
    private static final LocalDate NOVEMBER_1 = LocalDate.of(2026, 11, 1);
    private static final String OVERLAP = "SUPPLY_OUT_PERIOD_OVERLAPS_PARTITION_COEFFICIENT";

    @Autowired
    private SupplyOutPeriodTestFixture fixture;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EntityManager entityManager;

    private Community community;
    private String adminToken;
    private SharingAgreement agreement;

    @BeforeEach
    void givenACommunityWithAPlantAndAnAgreement() throws Exception {
        travelTo(NOW);
        community = fixture.community();
        adminToken = loginAsCommunityAdmin(community.getId());
        agreement = fixture.agreement(fixture.plant(community), SharingAgreementStatus.PUBLISHED);
    }

    @Test
    @DisplayName("SUP-019 AC1 disabling a supply before its coefficient above 0 ends is refused with 409, naming the "
            + "coefficient's agreement and period, and nothing changes; disabling it on the day the coefficient ends "
            + "succeeds")
    void disablingBeforeACoefficientEndsIsRefused() throws Exception {
        Supply supply = fixture.supply(community);
        fixture.coefficient(agreement, supply, QUARTER, LocalDate.of(2025, 1, 1), SEPTEMBER_1);

        String body = refused(change(supply, "disable", JULY_1), OVERLAP);

        assertMatchesErrorContract(mockMvc, objectMapper, "disableSupply", 409, body);
        assertParams(body, Map.of("sharingAgreementId", agreement.getId().toString(), "validFrom", "2025-01-01",
                "validTo", "2026-09-01"));
        assertNothingChanged(supply, true);

        change(supply, "disable", SEPTEMBER_1).andExpect(status().isOk());
        assertThat(changesOf(supply)).hasSize(1);
    }

    @Test
    @DisplayName("SUP-019 AC2 a supply with an open coefficient above 0 cannot be disabled at any date after its start")
    void aSupplyWithAnOpenCoefficientCannotBeDisabled() throws Exception {
        Supply supply = fixture.supply(community);
        fixture.coefficient(agreement, supply, QUARTER, LocalDate.of(2025, 1, 1), null);

        for (LocalDate date : List.of(LocalDate.of(2025, 1, 1), JULY_1, LocalDate.of(2026, 12, 1))) {
            String body = refused(change(supply, "disable", date), OVERLAP);
            assertParams(body, Map.of("sharingAgreementId", agreement.getId().toString(), "validFrom", "2025-01-01"));
            assertThat(objectMapper.readTree(body).at("/errors/0/params").has("validTo")).isTrue();
            assertThat(objectMapper.readTree(body).at("/errors/0/params/validTo").isNull()).isTrue();
        }
        assertNothingChanged(supply, true);
    }

    @Test
    @DisplayName("SUP-019 AC3 a coefficient of 0 in the period never conflicts: disabling succeeds while the earlier "
            + "coefficient above 0 ends before the exit")
    void aCoefficientOfZeroNeverConflicts() throws Exception {
        Supply supply = fixture.supply(community);
        fixture.coefficient(agreement, supply, QUARTER, LocalDate.of(2025, 1, 1), LocalDate.of(2026, 3, 1));
        SharingAgreement next = fixture.agreement(fixture.plant(community), SharingAgreementStatus.PUBLISHED);
        fixture.coefficient(next, supply, BigDecimal.ZERO, LocalDate.of(2026, 3, 1), null);

        change(supply, "disable", JULY_1).andExpect(status().isOk());
    }

    @Test
    @DisplayName("SUP-019 AC4 the coefficients of every plant count: one overlapping coefficient in a second plant "
            + "refuses the disable")
    void theCoefficientsOfEveryPlantCount() throws Exception {
        Supply supply = fixture.supply(community);
        fixture.coefficient(agreement, supply, QUARTER, LocalDate.of(2025, 1, 1), LocalDate.of(2026, 3, 1));
        SharingAgreement otherPlants = fixture.agreement(fixture.plant(community), SharingAgreementStatus.PUBLISHED);
        fixture.coefficient(otherPlants, supply, QUARTER, LocalDate.of(2026, 2, 1), null);

        String body = refused(change(supply, "disable", JULY_1), OVERLAP);

        assertParams(body, Map.of("sharingAgreementId", otherPlants.getId().toString(), "validFrom", "2026-02-01"));
        assertNothingChanged(supply, true);
    }

    @Test
    @DisplayName("SUP-019 of several overlapping coefficients, the error names the one that starts first, whatever "
            + "order they were created in")
    void theEarliestOverlappingCoefficientIsNamed() throws Exception {
        Supply supply = fixture.supply(community);
        SharingAgreement later = fixture.agreement(fixture.plant(community), SharingAgreementStatus.PUBLISHED);
        fixture.coefficient(later, supply, QUARTER, LocalDate.of(2026, 5, 1), null);
        fixture.coefficient(agreement, supply, QUARTER, LocalDate.of(2026, 2, 1), LocalDate.of(2026, 10, 1));

        String body = refused(change(supply, "disable", JULY_1), OVERLAP);

        assertParams(body, Map.of("sharingAgreementId", agreement.getId().toString(), "validFrom", "2026-02-01",
                "validTo", "2026-10-01"));
    }

    @Test
    @DisplayName("SUP-019 AC5 correcting a disable date earlier, into a coefficient above 0, is refused with 409, and "
            + "nothing changes")
    void correctingADisableDateEarlierIsRefused() throws Exception {
        Supply supply = fixture.supply(community);
        fixture.coefficient(agreement, supply, QUARTER, LocalDate.of(2025, 1, 1), SEPTEMBER_1);
        fixture.disable(supply, SEPTEMBER_1);

        String body = refused(correct(supply, JULY_1), OVERLAP);

        assertMatchesErrorContract(mockMvc, objectMapper, "correctSupplyStatusDate", 409, body);
        assertParams(body, Map.of("sharingAgreementId", agreement.getId().toString(), "validFrom", "2025-01-01",
                "validTo", "2026-09-01"));
        assertThat(changesOf(supply)).extracting(change -> change.get("effective_date"))
                .containsExactly(Date.valueOf(SEPTEMBER_1));
        assertThat(corrections(supply)).isZero();
    }

    @Test
    @DisplayName("SUP-019 AC6 correcting an enable date later, into a coefficient above 0, is refused with 409; an "
            + "earlier enable date is accepted")
    void correctingAnEnableDateLaterIsRefused() throws Exception {
        Supply supply = fixture.supply(community);
        fixture.disable(supply, SEPTEMBER_1);
        fixture.enable(supply, NOVEMBER_1);
        fixture.coefficient(agreement, supply, QUARTER, NOVEMBER_1, null);

        String body = refused(correct(supply, LocalDate.of(2026, 11, 15)), OVERLAP);

        assertParams(body, Map.of("sharingAgreementId", agreement.getId().toString(), "validFrom", "2026-11-01"));
        assertThat(corrections(supply)).isZero();

        correct(supply, LocalDate.of(2026, 10, 15)).andExpect(status().isOk());
        assertThat(corrections(supply)).isOne();
    }

    @Test
    @DisplayName("SUP-019 SUP-016 AC7 a legacy disabled supply is enabled only on or before the start of its first "
            + "coefficient above 0")
    void aLegacyDisabledSupplyIsEnabledOnlyBeforeItsFirstCoefficient() throws Exception {
        Supply supply = fixture.legacyDisabledSupply(community);
        fixture.coefficient(agreement, supply, QUARTER, LocalDate.of(2024, 3, 1), null);

        String body = refused(change(supply, "enable", LocalDate.of(2024, 6, 1)), OVERLAP);

        assertMatchesErrorContract(mockMvc, objectMapper, "enableSupply", 409, body);
        assertParams(body, Map.of("sharingAgreementId", agreement.getId().toString(), "validFrom", "2024-03-01"));
        assertNothingChanged(supply, false);

        change(supply, "enable", LocalDate.of(2024, 3, 1)).andExpect(status().isOk());
        assertThat(changesOf(supply)).hasSize(1);

        Supply earlier = fixture.legacyDisabledSupply(community);
        fixture.coefficient(agreement, earlier, QUARTER, LocalDate.of(2024, 3, 1), null);
        change(earlier, "enable", LocalDate.of(2024, 1, 1)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("SUP-020 AC8 disabling a supply a plant is attached to is refused with 409 SUPPLY_HAS_PLANTS, with a "
            + "message about disabling, and nothing changes")
    void disablingAPlantsSupplyIsRefused() throws Exception {
        Plant plant = fixture.plant(community);
        Supply supply = plant.getSupply();

        String body = refused(mockMvc.perform(post("/api/v1/supplies/" + supply.getId() + "/disable")
                .header(HttpHeaders.AUTHORIZATION, adminToken)
                .header(HttpHeaders.ACCEPT_LANGUAGE, "en")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(JULY_1))), "SUPPLY_HAS_PLANTS");

        assertMatchesErrorContract(mockMvc, objectMapper, "disableSupply", 409, body);
        assertParams(body, Map.of("supplyId", supply.getId().toString()));
        JsonNode error = objectMapper.readTree(body).at("/errors/0");
        assertThat(error.path("message").asText()).contains("cannot be disabled").doesNotContain("deleted");
        assertNothingChanged(supply, true);
    }

    @Test
    @DisplayName("SUP-020 SUP-019 a supply a plant is attached to, with an overlapping coefficient too, is answered "
            + "SUPPLY_HAS_PLANTS: the plant is checked before the coefficients")
    void thePlantIsCheckedBeforeTheCoefficients() throws Exception {
        Supply supply = fixture.plant(community).getSupply();
        fixture.coefficient(agreement, supply, QUARTER, LocalDate.of(2025, 1, 1), null);

        refused(change(supply, "disable", JULY_1), "SUPPLY_HAS_PLANTS");
    }

    @Test
    @DisplayName("SUP-019 a date before the previous change is answered as before, ahead of the coefficient check")
    void theDateRulesAreCheckedBeforeTheCoefficients() throws Exception {
        Supply supply = fixture.supply(community);
        fixture.disable(supply, SEPTEMBER_1);
        fixture.enable(supply, NOVEMBER_1);
        fixture.coefficient(agreement, supply, QUARTER, LocalDate.of(2025, 1, 1), null);

        refused(change(supply, "disable", JULY_1), "SUPPLY_STATUS_DATE_BEFORE_PREVIOUS");
    }

    @Test
    @DisplayName("SUP-019 correcting a date to the one it already has changes nothing, so it is not refused even when "
            + "the supply's data already breaks the rule")
    void anUnchangedCorrectionIsNotRefused() throws Exception {
        Supply supply = fixture.supply(community);
        fixture.disable(supply, JULY_1);
        fixture.coefficient(agreement, supply, QUARTER, LocalDate.of(2025, 1, 1), null);

        correct(supply, JULY_1).andExpect(status().isOk());
        assertThat(corrections(supply)).isZero();
    }

    private ResultActions change(Supply supply, String action, LocalDate effectiveDate) throws Exception {
        return mockMvc.perform(post("/api/v1/supplies/" + supply.getId() + "/" + action)
                .header(HttpHeaders.AUTHORIZATION, adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(effectiveDate)));
    }

    private ResultActions correct(Supply supply, LocalDate effectiveDate) throws Exception {
        return mockMvc.perform(post("/api/v1/supplies/" + supply.getId() + "/status-date/correct")
                .header(HttpHeaders.AUTHORIZATION, adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(effectiveDate)));
    }

    private String body(LocalDate effectiveDate) throws Exception {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("effectiveDate", effectiveDate.toString());
        return objectMapper.writeValueAsString(body);
    }

    private String refused(ResultActions result, String code) throws Exception {
        return result.andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].code").value(code))
                .andReturn().getResponse().getContentAsString();
    }

    private void assertParams(String body, Map<String, String> expected) throws Exception {
        JsonNode params = objectMapper.readTree(body).at("/errors/0/params");
        expected.forEach((name, value) -> assertThat(params.path(name).asText()).as(name).isEqualTo(value));
    }

    private void assertNothingChanged(Supply supply, boolean enabled) {
        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject("SELECT enabled FROM supplies WHERE id = ?", Boolean.class,
                supply.getId())).isEqualTo(enabled);
        assertThat(changesOf(supply)).isEmpty();
    }

    private List<Map<String, Object>> changesOf(Supply supply) {
        entityManager.flush();
        return jdbcTemplate.queryForList("SELECT * FROM supply_status_changes WHERE supply_id = ? "
                + "ORDER BY recorded_sequence", supply.getId());
    }

    private int corrections(Supply supply) {
        entityManager.flush();
        return jdbcTemplate.queryForObject("SELECT count(*) FROM supply_status_change_corrections c "
                + "JOIN supply_status_changes s ON s.id = c.status_change_id WHERE s.supply_id = ?", Integer.class,
                supply.getId());
    }
}
