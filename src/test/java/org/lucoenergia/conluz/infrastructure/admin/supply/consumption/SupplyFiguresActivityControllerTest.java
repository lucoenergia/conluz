package org.lucoenergia.conluz.infrastructure.admin.supply.consumption;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.membership.CreateMembershipRepository;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyRepository;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.supply.status.SupplyOutPeriodTestFixture;
import org.lucoenergia.conluz.infrastructure.datadis.DatadisConsumptionInfluxFixture;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ResponseContractAssertions.assertMatchesContract;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The single-supply figures count the supply only while it is in its community (SEM-005, #652), end to end over a
 * real PostgreSQL and InfluxDB, in a community of each test's own.
 *
 * <p>The member owns A, never out, and B, out of its community since 15 July 2026. Every hour of both supplies holds a
 * record: 1 kWh from the grid, 0.5 kWh self-consumed and 0.25 kWh of surplus, except B's records stored after its exit,
 * an anomaly carrying a hundred times as much. The clock is fixed at 2026-12-01 and the zone is Europe/Madrid. The
 * tariff in the test profile is the 0.15 EUR/kWh estimate with no VAT.
 */
@Transactional
class SupplyFiguresActivityControllerTest extends BaseControllerTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Madrid");
    private static final double TOLERANCE = 1e-6;
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final LocalDate EXIT = LocalDate.of(2026, 7, 15);
    private static final LocalDate FIRST_DAY = LocalDate.of(2026, 6, 1);
    private static final LocalDate LAST_DAY = LocalDate.of(2026, 11, 30);
    private static final String JULY = "2026-07-01T00:00:00+02:00";
    private static final String AUGUST = "2026-08-01T00:00:00+02:00";

    @Autowired
    private SupplyOutPeriodTestFixture outPeriods;
    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateMembershipRepository createMembershipRepository;
    @Autowired
    private CreateSupplyRepository createSupplyRepository;
    @Autowired
    private DatadisConsumptionInfluxFixture influxFixture;
    @Autowired
    private ObjectMapper objectMapper;

    private final List<String> writtenCups = new ArrayList<>();
    private Community community;
    private User member;
    private String token;
    private Supply a;
    private Supply b;

    @BeforeEach
    void givenAAlwaysActiveAndBOutSince15July() throws Exception {
        travelTo(NOW);
        community = outPeriods.community();
        member = UserMother.randomUser();
        member.enable();
        // The created user's password is encoded; the instance passed in keeps the raw one to log in with.
        createUserRepository.create(member);
        createMembershipRepository.create(community.getId(), member.getId(), CommunityRole.COMMUNITY_MEMBER);
        token = loginUser(member);
        a = supply();
        b = supply();
        outPeriods.disable(b, EXIT);
        writeHours(a, FIRST_DAY, LAST_DAY, 1f, 0.5f, 0.25f);
        writeHours(b, FIRST_DAY, EXIT.minusDays(1), 1f, 0.5f, 0.25f);
        writeHours(b, EXIT, LAST_DAY, 100f, 50f, 25f);
    }

    @AfterEach
    void clearWrittenSeries() {
        writtenCups.forEach(influxFixture::clear);
    }

    @Test
    @DisplayName("SEM-005 AC12 AC3 B's July metrics count only its 336 hours before the exit, expected and found")
    void theMetricsOfBCountOnlyItsActiveHours() throws Exception {
        String body = supplyMetrics(b, JULY, AUGUST)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coverage.expectedHours").value(336))
                .andExpect(jsonPath("$.coverage.hoursWithData").value(336))
                .andExpect(jsonPath("$.energy.selfConsumptionKWh").value(closeTo(168.0, TOLERANCE)))
                .andExpect(jsonPath("$.savings.amountEur").value(25.2))
                .andReturn().getResponse().getContentAsString();
        assertMatchesContract(mockMvc, objectMapper, "SupplyEnergyMetricsResponse", body);
    }

    @Test
    @DisplayName("SEM-005 AC12 B's out hours are gaps, not missing data: August expects nothing of it and prices nothing")
    void aPeriodTheSupplyIsOutOfExpectsNothing() throws Exception {
        supplyMetrics(b, AUGUST, "2026-09-01T00:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.startDate").value(AUGUST))
                .andExpect(jsonPath("$.coverage.expectedHours").value(0))
                .andExpect(jsonPath("$.coverage.hoursWithData").value(0))
                .andExpect(jsonPath("$.energy.selfConsumptionKWh").value(closeTo(0.0, TOLERANCE)))
                .andExpect(jsonPath("$.savings.amountEur").value(0.0));
    }

    /**
     * With no active hour, every denominator is zero: the response has no coverage ratio of its own, and both ratios it
     * reports are null, as for a period without data, never NaN, Infinity, 0 or an error.
     */
    @Test
    @DisplayName("SEM-005 AC10 AC12 a supply with no active hour in the period answers every ratio as null")
    void aSupplyWithNoActiveHourAnswersEveryRatioAsNull() throws Exception {
        Supply legacy = createSupplyRepository.create(SupplyMother.random().withEnabled(false).build(),
                UserId.of(member.getId()), community.getId());
        writeHours(legacy, FIRST_DAY, LAST_DAY, 100f, 50f, 25f);

        for (ResultActions response : List.of(supplyMetrics(b, AUGUST, "2026-09-01T00:00:00+02:00"),
                supplyMetrics(legacy, JULY, AUGUST))) {
            String body = response
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.coverage.expectedHours").value(0))
                    .andExpect(jsonPath("$.coverage.hoursWithData").value(0))
                    .andExpect(jsonPath("$.selfSufficiencyRatio").value(nullValue()))
                    .andExpect(jsonPath("$.selfConsumptionRatio").value(nullValue()))
                    .andExpect(jsonPath("$.selfConsumptionRatioStatus").value("NOTHING_ASSIGNED"))
                    .andExpect(jsonPath("$.selfConsumptionRatioBasis.selfConsumptionKWh").value(0.0))
                    .andExpect(jsonPath("$.selfConsumptionRatioBasis.assignedProductionKWh").value(0.0))
                    .andReturn().getResponse().getContentAsString();
            assertMatchesContract(mockMvc, objectMapper, "SupplyEnergyMetricsResponse", body);
        }
    }

    @Test
    @DisplayName("SEM-005 ENM-010 AC12 B's figures alone are its share of its member's figures")
    void theFiguresOfBAloneAreItsShareOfTheMembershipFigures() throws Exception {
        JsonNode membership = json(mockMvc.perform(get("/api/v1/communities/{communityId}/memberships/{userId}"
                        + "/energy-metrics", community.getId(), member.getId())
                .queryParam("startDate", JULY).queryParam("endDate", AUGUST)
                .header(HttpHeaders.AUTHORIZATION, token)));
        JsonNode alone = json(supplyMetrics(b, JULY, AUGUST));
        JsonNode other = json(supplyMetrics(a, JULY, AUGUST));

        for (String figure : List.of("gridImportKWh", "selfConsumptionKWh", "surplusKWh")) {
            assertEquals(membership.path("energy").path(figure).asDouble() - other.path("energy").path(figure)
                    .asDouble(), alone.path("energy").path(figure).asDouble(), TOLERANCE, figure);
        }
        for (String figure : List.of("expectedHours", "hoursWithData")) {
            assertEquals(membership.path("coverage").path(figure).asLong() - other.path("coverage").path(figure)
                    .asLong(), alone.path("coverage").path(figure).asLong(), figure);
        }
        assertEquals(membership.path("savings").path("amountEur").decimalValue()
                        .subtract(other.path("savings").path("amountEur").decimalValue()),
                alone.path("savings").path("amountEur").decimalValue());
    }

    @Test
    @DisplayName("SEM-001 SEM-005 AC13 B's latest published month is the latest one published over its active hours, "
            + "even when its records go on after the exit")
    void theLatestPublishedMonthIsResolvedOverTheActiveHours() throws Exception {
        mockMvc.perform(get("/api/v1/supplies/{supplyId}/energy-metrics", b.getId())
                        .queryParam("period", "LATEST_PUBLISHED_MONTH")
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.startDate").value(JULY))
                .andExpect(jsonPath("$.period.endDate").value(AUGUST))
                .andExpect(jsonPath("$.coverage.expectedHours").value(336));
    }

    @Test
    @DisplayName("SEM-005 AC3 with no dates, B's period is bounded by its records before the exit")
    void theRecordedPeriodOfBEndsAtItsExit() throws Exception {
        mockMvc.perform(get("/api/v1/supplies/{supplyId}/energy-metrics", b.getId())
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.startDate").value("2026-06-01T00:00:00+02:00"))
                .andExpect(jsonPath("$.period.endDate").value("2026-07-15T00:00:00+02:00"))
                .andExpect(jsonPath("$.coverage.expectedHours").value(720 + 336));
    }

    @Test
    @DisplayName("SEM-005 SUP-016 AC10 a legacy disabled supply has no period of its own and no figure over any other")
    void aLegacyDisabledSupplyHasNoFigures() throws Exception {
        Supply legacy = createSupplyRepository.create(SupplyMother.random().withEnabled(false).build(),
                UserId.of(member.getId()), community.getId());
        writeHours(legacy, FIRST_DAY, LAST_DAY, 100f, 50f, 25f);

        mockMvc.perform(get("/api/v1/supplies/{supplyId}/energy-metrics", legacy.getId())
                        .queryParam("period", "LATEST_PUBLISHED_MONTH")
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.startDate").value(nullValue()));
        mockMvc.perform(get("/api/v1/supplies/{supplyId}/energy-metrics", legacy.getId())
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.startDate").value(nullValue()));
        supplyMetrics(legacy, JULY, AUGUST)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coverage.expectedHours").value(0))
                .andExpect(jsonPath("$.energy.selfConsumptionKWh").value(closeTo(0.0, TOLERANCE)));
        series(legacy, "monthly", JULY, AUGUST)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("SCS-003 SEM-005 AC12 B's day after its exit is a gap, whatever was stored for it")
    void theDailySeriesOfBHasAGapFromItsExit() throws Exception {
        String body = series(b, "daily", "2026-07-14T00:00:00+02:00", "2026-07-16T00:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].date").value("2026/07/14"))
                .andExpect(jsonPath("$[0].selfConsumptionKWh").value(12.0))
                .andExpect(jsonPath("$[0].obtainMethod").value("Real"))
                .andExpect(jsonPath("$[1].date").value("2026/07/15"))
                .andExpect(jsonPath("$[1].selfConsumptionKWh").value(0.0))
                .andExpect(jsonPath("$[1].gridImportKWh").value(0.0))
                .andExpect(jsonPath("$[1].obtainMethod").value(nullValue()))
                .andExpect(jsonPath("$[1].savingsEur").value(0.0))
                .andReturn().getResponse().getContentAsString();
        assertMatchesContract(mockMvc, objectMapper, "SupplyConsumptionBucketResponse",
                objectMapper.readTree(body).get(1).toString());
    }

    @Test
    @DisplayName("SCS-001 SEM-005 AC12 B's hours from local midnight of its exit are gaps")
    void theHourlySeriesOfBHasGapsFromLocalMidnightOfItsExit() throws Exception {
        series(b, "hourly", "2026-07-14T23:00:00+02:00", "2026-07-15T01:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].startsAt").value("2026-07-14T23:00:00+02:00"))
                .andExpect(jsonPath("$[0].selfConsumptionKWh").value(0.5))
                .andExpect(jsonPath("$[1].startsAt").value("2026-07-15T00:00:00+02:00"))
                .andExpect(jsonPath("$[1].selfConsumptionKWh").value(0.0))
                .andExpect(jsonPath("$[1].obtainMethod").value(nullValue()))
                .andExpect(jsonPath("$[1].savingsEur").value(0.0));
    }

    @Test
    @DisplayName("SCS-002 SEM-005 AC12 B's months count only its days in its community, and a month it was out of is "
            + "omitted")
    void theMonthlySeriesOfBCountsOnlyItsActiveDays() throws Exception {
        series(b, "monthly", "2026-06-01T00:00:00+02:00", "2026-10-01T00:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].date").value("2026/06/01"))
                .andExpect(jsonPath("$[0].selfConsumptionKWh").value(360.0))
                .andExpect(jsonPath("$[1].date").value("2026/07/01"))
                .andExpect(jsonPath("$[1].selfConsumptionKWh").value(168.0))
                .andExpect(jsonPath("$[1].gridImportKWh").value(336.0))
                .andExpect(jsonPath("$[1].savingsEur").value(25.2));
    }

    private Supply supply() {
        return createSupplyRepository.create(SupplyMother.random().build(), UserId.of(member.getId()),
                community.getId());
    }

    /**
     * A record at every hour of the local days from {@code first} to {@code last}, both included.
     */
    private void writeHours(Supply supply, LocalDate first, LocalDate last, float gridKWh, float selfKWh,
                            float surplusKWh) {
        writtenCups.add(supply.getCode());
        Instant end = last.plusDays(1).atStartOfDay(ZONE).toInstant();
        List<Instant> hours = Stream.iterate(first.atStartOfDay(ZONE).toInstant(), hour -> hour.isBefore(end),
                hour -> hour.plus(Duration.ofHours(1))).toList();
        influxFixture.writeAt(supply.getCode(), hours, gridKWh, selfKWh, surplusKWh);
    }

    private ResultActions supplyMetrics(Supply supply, String startDate, String endDate) throws Exception {
        return mockMvc.perform(get("/api/v1/supplies/{supplyId}/energy-metrics", supply.getId())
                .queryParam("startDate", startDate)
                .queryParam("endDate", endDate)
                .header(HttpHeaders.AUTHORIZATION, token));
    }

    private ResultActions series(Supply supply, String resolution, String startDate, String endDate)
            throws Exception {
        return mockMvc.perform(get("/api/v1/supplies/{supplyId}/consumption/" + resolution, supply.getId())
                .queryParam("startDate", startDate)
                .queryParam("endDate", endDate)
                .header(HttpHeaders.AUTHORIZATION, token));
    }

    private JsonNode json(ResultActions response) throws Exception {
        return objectMapper.readTree(response.andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
    }
}
