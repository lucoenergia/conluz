package org.lucoenergia.conluz.infrastructure.production.sharingagreement;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lucoenergia.conluz.infrastructure.admin.supply.status.SupplyOutPeriodTestFixture.QUARTER;
import static org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ErrorContractAssertions.assertMatchesErrorContract;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The coefficient date writes against the out periods of the supplies (SHA-021): a coefficient above 0 that a write
 * places or extends into a period during which its supply is out of its community is refused, on that coefficient,
 * whether the request named it or not, and nothing is written. DRAFT writes, coefficients of 0 and writes that only
 * shorten a period are never refused for this.
 */
@Transactional
class SupplyOutPeriodCoefficientControllerTest extends BaseControllerTest {

    /** 11:00 in Madrid on 2026-12-01. */
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final LocalDate JANUARY_2025 = LocalDate.of(2025, 1, 1);
    private static final LocalDate MAY_1 = LocalDate.of(2026, 5, 1);
    private static final LocalDate JUNE_1 = LocalDate.of(2026, 6, 1);
    private static final LocalDate JULY_1 = LocalDate.of(2026, 7, 1);
    private static final LocalDate AUGUST_1 = LocalDate.of(2026, 8, 1);
    private static final String OUT = "SUPPLY_OUT_OF_COMMUNITY";

    @Autowired
    private SupplyOutPeriodTestFixture fixture;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EntityManager entityManager;

    private Community community;
    private String adminToken;
    private Plant plant;
    private SharingAgreement agreement;
    /** Out of the community since 2026-07-01. */
    private Supply out;
    /** Never out of the community. */
    private Supply in;

    @BeforeEach
    void givenAPlantWithAnAgreementAndASupplyOutSinceJuly() throws Exception {
        travelTo(NOW);
        community = fixture.community();
        adminToken = loginAsCommunityAdmin(community.getId());
        plant = fixture.plant(community);
        agreement = fixture.agreement(plant, SharingAgreementStatus.PUBLISHED);
        out = fixture.supply(community);
        fixture.disable(out, JULY_1);
        in = fixture.supply(community);
    }

    @Test
    @DisplayName("SHA-021 AC9 activating a coefficient of 25 % into its supply's out period is refused on that "
            + "coefficient alone, with the out period, and nothing of the batch is written")
    void activatingIntoAnOutPeriodIsRefused() throws Exception {
        SupplyPartitionCoefficient refused = fixture.coefficient(agreement, out, QUARTER, null, null);
        SupplyPartitionCoefficient other = fixture.coefficient(agreement, in, QUARTER, null, null);

        String body = refused(write("activate", activate(AUGUST_1, refused, other)));

        assertMatchesErrorContract(mockMvc, objectMapper, "activatePartitionCoefficients", 409, body);
        assertOutOfCommunity(body, refused, out, "2026-07-01", null);
        assertPeriod(refused, null, null);
        assertPeriod(other, null, null);
    }

    @Test
    @DisplayName("SHA-021 SHA-015 AC9 setPartitionCoefficientDates placing a coefficient of 25 % into its supply's out period "
            + "is refused on that coefficient, and nothing is written")
    void settingADateIntoAnOutPeriodIsRefused() throws Exception {
        SupplyPartitionCoefficient refused = fixture.coefficient(agreement, out, QUARTER, null, null);
        SupplyPartitionCoefficient other = fixture.coefficient(agreement, in, QUARTER, null, null);

        String body = refused(write("set-dates", setDates(Map.of(refused, AUGUST_1, other, AUGUST_1), Map.of())));

        assertMatchesErrorContract(mockMvc, objectMapper, "setPartitionCoefficientDates", 409, body);
        assertOutOfCommunity(body, refused, out, "2026-07-01", null);
        assertPeriod(refused, null, null);
        assertPeriod(other, null, null);
    }

    @Test
    @DisplayName("SHA-021 AC10 a coefficient placed before the exit and ended by the next one before it is accepted; "
            + "left open into the out period, it is refused")
    void aCoefficientEndingBeforeTheExitIsAccepted() throws Exception {
        SupplyPartitionCoefficient placed = fixture.coefficient(agreement, out, QUARTER, null, null);
        SharingAgreement next = fixture.agreement(plant, SharingAgreementStatus.PUBLISHED);
        fixture.coefficient(next, out, BigDecimal.ZERO, JUNE_1, null);

        write("activate", activate(LocalDate.of(2026, 3, 1), placed)).andExpect(status().isOk());
        assertPeriod(placed, LocalDate.of(2026, 3, 1), JUNE_1);

        Supply alone = fixture.supply(community);
        fixture.disable(alone, JULY_1);
        SupplyPartitionCoefficient open = fixture.coefficient(agreement, alone, QUARTER, null, null);
        String body = refused(write("activate", activate(LocalDate.of(2026, 3, 1), open)));
        assertOutOfCommunity(body, open, alone, "2026-07-01", null);
    }

    @Test
    @DisplayName("SHA-021 a supply with several out periods takes a coefficient between them, and is refused one that "
            + "reaches either, naming the period it reaches")
    void severalOutPeriodsAreEachChecked() throws Exception {
        Supply supply = fixture.supply(community);
        fixture.disable(supply, LocalDate.of(2025, 2, 1));
        fixture.enable(supply, LocalDate.of(2025, 4, 1));
        fixture.disable(supply, JULY_1);
        SharingAgreement next = fixture.agreement(plant, SharingAgreementStatus.PUBLISHED);
        fixture.coefficient(next, supply, BigDecimal.ZERO, JUNE_1, null);
        SupplyPartitionCoefficient between = fixture.coefficient(agreement, supply, QUARTER, null, null);

        String body = refused(write("activate", activate(LocalDate.of(2025, 3, 1), between)));
        assertOutOfCommunity(body, between, supply, "2025-02-01", "2025-04-01");

        write("activate", activate(LocalDate.of(2025, 4, 1), between)).andExpect(status().isOk());
        assertPeriod(between, LocalDate.of(2025, 4, 1), JUNE_1);
    }

    @Test
    @DisplayName("SHA-021 AC11 a coefficient of 25 % closed on the exit day cannot be reopened, nor closed later, into "
            + "the out period; closing it earlier is accepted")
    void aClosedCoefficientCannotBeExtendedIntoTheOutPeriod() throws Exception {
        SupplyPartitionCoefficient closed = fixture.coefficient(agreement, out, QUARTER, JANUARY_2025, JULY_1);

        String reopen = refused(write("reopen", ids(closed)));
        assertMatchesErrorContract(mockMvc, objectMapper, "reopenPartitionCoefficients", 409, reopen);
        assertOutOfCommunity(reopen, closed, out, "2026-07-01", null);

        String later = refused(write("close", close(AUGUST_1, closed)));
        assertMatchesErrorContract(mockMvc, objectMapper, "closePartitionCoefficients", 409, later);
        assertOutOfCommunity(later, closed, out, "2026-07-01", null);
        assertPeriod(closed, JANUARY_2025, JULY_1);

        write("close", close(LocalDate.of(2026, 6, 15), closed)).andExpect(status().isOk());
        assertPeriod(closed, JANUARY_2025, LocalDate.of(2026, 6, 15));
    }

    @Test
    @DisplayName("SHA-021 AC12 a deactivation whose join reopens an unnamed predecessor of 25 % into the out period is "
            + "refused on the predecessor, and nothing is written")
    void aDeactivationExtendingAnUnnamedPredecessorIsRefused() throws Exception {
        SupplyPartitionCoefficient predecessor = fixture.coefficient(agreement, out, QUARTER, JANUARY_2025, JUNE_1);
        SharingAgreement next = fixture.agreement(plant, SharingAgreementStatus.PUBLISHED);
        SupplyPartitionCoefficient zero = fixture.coefficient(next, out, BigDecimal.ZERO, JUNE_1, null);

        String body = refused(write(next, "deactivate", ids(zero)));

        assertMatchesErrorContract(mockMvc, objectMapper, "deactivatePartitionCoefficients", 409, body);
        assertOutOfCommunity(body, predecessor, out, "2026-07-01", null);
        assertPeriod(predecessor, JANUARY_2025, JUNE_1);
        assertPeriod(zero, JUNE_1, null);
    }

    @Test
    @DisplayName("SHA-021 AC12 a correction whose join extends an unnamed predecessor of 25 % into the out period is "
            + "refused on the predecessor, and nothing is written")
    void aCorrectionExtendingAnUnnamedPredecessorIsRefused() throws Exception {
        SupplyPartitionCoefficient predecessor = fixture.coefficient(agreement, out, QUARTER, JANUARY_2025, JUNE_1);
        SharingAgreement next = fixture.agreement(plant, SharingAgreementStatus.PUBLISHED);
        SupplyPartitionCoefficient zero = fixture.coefficient(next, out, BigDecimal.ZERO, JUNE_1, null);

        String body = refused(write(next, "set-dates", setDates(Map.of(zero, AUGUST_1), Map.of())));

        assertOutOfCommunity(body, predecessor, out, "2026-07-01", null);
        assertPeriod(predecessor, JANUARY_2025, JUNE_1);
        assertPeriod(zero, JUNE_1, null);
    }

    @Test
    @DisplayName("SHA-021 AC13 a requested leaving closure that extends a coefficient of 25 % into the out period is "
            + "refused on that coefficient, and nothing is written")
    void aRequestedLeavingClosureExtendingIntoTheOutPeriodIsRefused() throws Exception {
        SupplyPartitionCoefficient leaving = fixture.coefficient(agreement, out, QUARTER, JANUARY_2025, JUNE_1);
        SharingAgreement next = fixture.agreement(plant, SharingAgreementStatus.PUBLISHED);
        SupplyPartitionCoefficient staying = fixture.coefficient(next, in, QUARTER, null, null);

        String body = refused(write(next, "set-dates", setDates(Map.of(staying, MAY_1), Map.of(out, AUGUST_1))));

        assertOutOfCommunity(body, leaving, out, "2026-07-01", null);
        assertPeriod(leaving, JANUARY_2025, JUNE_1);
        assertPeriod(staying, null, null);
    }

    @Test
    @DisplayName("SHA-021 AC13 a first activation's default closure only shortens, and is accepted")
    void aDefaultClosureIsAccepted() throws Exception {
        SupplyPartitionCoefficient leaving = fixture.coefficient(agreement, out, QUARTER, JANUARY_2025, JULY_1);
        SharingAgreement next = fixture.agreement(plant, SharingAgreementStatus.PUBLISHED);
        SupplyPartitionCoefficient staying = fixture.coefficient(next, in, QUARTER, null, null);

        write(next, "activate", activate(MAY_1, staying)).andExpect(status().isOk());

        assertPeriod(leaving, JANUARY_2025, MAY_1);
    }

    @Test
    @DisplayName("SHA-021 AC13 on data that already breaks the rule, a write that only shortens a coefficient is "
            + "accepted, and one that extends it is refused")
    void onInconsistentDataOnlyShorteningIsAccepted() throws Exception {
        Supply legacy = fixture.legacyDisabledSupply(community);
        SupplyPartitionCoefficient open = fixture.coefficient(agreement, legacy, QUARTER, JANUARY_2025, null);
        Supply otherLegacy = fixture.legacyDisabledSupply(community);
        SupplyPartitionCoefficient closed = fixture.coefficient(agreement, otherLegacy, QUARTER, JANUARY_2025,
                JUNE_1);
        SharingAgreement next = fixture.agreement(plant, SharingAgreementStatus.PUBLISHED);
        SupplyPartitionCoefficient staying = fixture.coefficient(next, in, QUARTER, null, null);

        // The first activation's default closures shorten both coefficients of the legacy supplies
        write(next, "activate", activate(MAY_1, staying)).andExpect(status().isOk());
        assertPeriod(open, JANUARY_2025, MAY_1);
        assertPeriod(closed, JANUARY_2025, MAY_1);

        write("close", close(LocalDate.of(2026, 4, 1), open)).andExpect(status().isOk());
        assertPeriod(open, JANUARY_2025, LocalDate.of(2026, 4, 1));

        String later = refused(write("close", close(LocalDate.of(2026, 4, 15), open)));
        assertOutOfCommunity(later, open, legacy, null, null);
        String reopen = refused(write("reopen", ids(open)));
        assertOutOfCommunity(reopen, open, legacy, null, null);
        assertPeriod(open, JANUARY_2025, LocalDate.of(2026, 4, 1));
    }

    @Test
    @DisplayName("SHA-021 AC15 a DRAFT's coefficients are written for a supply out of the community, by replacement "
            + "and by file")
    void draftWritesAreNeverChecked() throws Exception {
        SharingAgreement draft = fixture.agreement(plant, SharingAgreementStatus.DRAFT);
        String replacement = objectMapper.writeValueAsString(Map.of("coefficients", List.of(
                Map.of("supplyId", out.getId(), "coefficient", new BigDecimal("0.25")),
                Map.of("supplyId", in.getId(), "coefficient", new BigDecimal("0.75")))));

        mockMvc.perform(put(path(draft, null))
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(replacement))
                .andExpect(status().isOk());

        String content = out.getCode() + ";0,250000\n" + in.getCode() + ";0,750000";
        mockMvc.perform(multipart("/api/v1/plants/" + plant.getId() + "/sharing-agreements/" + draft.getId()
                                + "/file")
                        .file(new MockMultipartFile("file", plant.getRegulatoryCode() + "_2026.txt", "text/plain",
                                content.getBytes(StandardCharsets.UTF_8)))
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("SHA-021 AC16 a coefficient of 0 is dated into an out period")
    void aCoefficientOfZeroIsNeverRefused() throws Exception {
        SupplyPartitionCoefficient zero = fixture.coefficient(agreement, out, BigDecimal.ZERO, null, null);

        write("activate", activate(AUGUST_1, zero)).andExpect(status().isOk());

        assertPeriod(zero, AUGUST_1, null);
    }

    private ResultActions write(String action, String body) throws Exception {
        return write(agreement, action, body);
    }

    private ResultActions write(SharingAgreement target, String action, String body) throws Exception {
        return mockMvc.perform(post(path(target, action))
                .header(HttpHeaders.AUTHORIZATION, adminToken)
                .header(HttpHeaders.ACCEPT_LANGUAGE, "en")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private String path(SharingAgreement target, String action) {
        return "/api/v1/plants/" + plant.getId() + "/sharing-agreements/" + target.getId() + "/partition-coefficients"
                + (action == null ? "" : "/" + action);
    }

    private String activate(LocalDate appliedOn, SupplyPartitionCoefficient... coefficients) throws Exception {
        return objectMapper.writeValueAsString(Map.of("appliedOn", appliedOn.toString(),
                "coefficientIds", idsOf(coefficients)));
    }

    private String close(LocalDate closedOn, SupplyPartitionCoefficient... coefficients) throws Exception {
        return objectMapper.writeValueAsString(Map.of("closedOn", closedOn.toString(),
                "coefficientIds", idsOf(coefficients)));
    }

    private String ids(SupplyPartitionCoefficient... coefficients) throws Exception {
        return objectMapper.writeValueAsString(Map.of("coefficientIds", idsOf(coefficients)));
    }

    private String setDates(Map<SupplyPartitionCoefficient, LocalDate> coefficients,
                            Map<Supply, LocalDate> leavingClosures) throws Exception {
        List<Map<String, String>> rows = new ArrayList<>();
        coefficients.forEach((coefficient, validFrom) -> rows.add(Map.of("coefficientId",
                coefficient.getId().toString(), "validFrom", validFrom.toString())));
        List<Map<String, String>> closures = new ArrayList<>();
        leavingClosures.forEach((supply, closedOn) -> closures.add(Map.of("supplyId", supply.getId().toString(),
                "closedOn", closedOn.toString())));
        return objectMapper.writeValueAsString(Map.of("coefficients", rows, "leavingClosures", closures));
    }

    private static List<String> idsOf(SupplyPartitionCoefficient... coefficients) {
        return Arrays.stream(coefficients).map(coefficient -> coefficient.getId().toString()).toList();
    }

    private String refused(ResultActions result) throws Exception {
        return result.andExpect(status().isConflict()).andReturn().getResponse().getContentAsString();
    }

    /**
     * The body holds exactly one error: {@code SUPPLY_OUT_OF_COMMUNITY} on the coefficient, with the out period.
     */
    private void assertOutOfCommunity(String body, SupplyPartitionCoefficient coefficient, Supply supply,
                                      String outFrom, String outTo) throws Exception {
        JsonNode errors = objectMapper.readTree(body).path("errors");
        assertThat(errors).hasSize(1);
        JsonNode error = errors.get(0);
        assertThat(error.path("code").asText()).isEqualTo(OUT);
        assertThat(error.path("message").asText()).contains("out of the community");
        JsonNode params = error.path("params");
        assertThat(params.path("coefficientId").asText()).isEqualTo(coefficient.getId().toString());
        assertThat(params.path("cups").asText()).isEqualTo(supply.getCode());
        assertDateOrNull(params, "outFrom", outFrom);
        assertDateOrNull(params, "outTo", outTo);
    }

    private static void assertDateOrNull(JsonNode params, String name, String expected) {
        assertThat(params.has(name)).as(name + " is always present").isTrue();
        if (expected == null) {
            assertThat(params.path(name).isNull()).as(name).isTrue();
        } else {
            assertThat(params.path(name).asText()).as(name).isEqualTo(expected);
        }
    }

    private void assertPeriod(SupplyPartitionCoefficient coefficient, LocalDate validFrom, LocalDate validTo) {
        entityManager.flush();
        entityManager.clear();
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT valid_from, valid_to FROM supply_partition_coefficient WHERE id = ?", coefficient.getId());
        assertThat(instant(row.get("valid_from"))).as("validFrom").isEqualTo(fixture.instant(validFrom));
        assertThat(instant(row.get("valid_to"))).as("validTo").isEqualTo(fixture.instant(validTo));
    }

    private static Instant instant(Object timestamp) {
        return timestamp == null ? null : ((Timestamp) timestamp).toInstant();
    }
}
