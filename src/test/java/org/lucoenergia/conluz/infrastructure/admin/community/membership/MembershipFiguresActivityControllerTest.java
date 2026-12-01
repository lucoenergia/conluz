package org.lucoenergia.conluz.infrastructure.admin.community.membership;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreementStatus;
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
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.hamcrest.Matchers.closeTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ResponseContractAssertions.assertMatchesContract;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The membership figures count a supply only while it is in its community (ENM-010, #652), end to end over a real
 * PostgreSQL and InfluxDB, in a community of each test's own.
 *
 * <p>The member owns A, never out, and B, out of its community since 15 July 2026. Every hour of both supplies holds a
 * record. A's records, and B's while it is in its community, carry 1 kWh from the grid, 0.5 kWh self-consumed and
 * 0.25 kWh of surplus. B's records stored after its exit are an anomaly (ADR-0007 §4) and carry a hundred times as
 * much, so a figure that added any of them would be unmistakable. The clock is fixed at 2026-12-01, and the zone is
 * Europe/Madrid. The tariff in the test profile is the 0.15 EUR/kWh estimate with no VAT, so savings are always
 * {@code self-consumed kWh * 0.15}.
 *
 * <p>July has 744 hours and B is in its community during 14 of its days, 336 hours; August has 744, September 720.
 */
@Transactional
class MembershipFiguresActivityControllerTest extends BaseControllerTest {

    private static final String BASE = "/api/v1/communities/{communityId}/memberships/{userId}";
    private static final ZoneId ZONE = ZoneId.of("Europe/Madrid");
    private static final double TOLERANCE = 1e-6;
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final LocalDate EXIT = LocalDate.of(2026, 7, 15);
    private static final LocalDate FIRST_DAY = LocalDate.of(2026, 6, 1);
    private static final LocalDate LAST_DAY = LocalDate.of(2026, 11, 30);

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
    @Autowired
    private EntityManager entityManager;

    private final List<String> writtenCups = new ArrayList<>();
    private Community community;
    private User member;

    @BeforeEach
    void givenAMemberInACommunityOfItsOwn() {
        travelTo(NOW);
        community = outPeriods.community();
        member = UserMother.randomUser();
        member.enable();
        // The created user's password is encoded; the instance passed in keeps the raw one to log in with.
        createUserRepository.create(member);
        createMembershipRepository.create(community.getId(), member.getId(), CommunityRole.COMMUNITY_MEMBER);
    }

    @AfterEach
    void clearWrittenSeries() {
        writtenCups.forEach(influxFixture::clear);
    }

    // --- Energy metrics ---

    @Test
    @DisplayName("ENM-010 ENM-005 AC1 AC3 in July B counts only until 14 July, in energy, savings and coverage, and "
            + "both supplies count and have data")
    void julyCountsBOnlyUntilItsExit() throws Exception {
        givenAAlwaysActiveAndBOutSince15July();

        String body = metrics("2026-07-01T00:00:00+02:00", "2026-08-01T00:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coverage.supplyCount").value(2))
                .andExpect(jsonPath("$.coverage.suppliesWithData").value(2))
                // A's 744 hours and B's 336.
                .andExpect(jsonPath("$.coverage.expectedHours").value(1080))
                .andExpect(jsonPath("$.coverage.hoursWithData").value(1080))
                .andExpect(jsonPath("$.energy.gridImportKWh").value(closeTo(1080.0, TOLERANCE)))
                .andExpect(jsonPath("$.energy.selfConsumptionKWh").value(closeTo(540.0, TOLERANCE)))
                .andExpect(jsonPath("$.energy.surplusKWh").value(closeTo(270.0, TOLERANCE)))
                // 540 kWh * 0.15
                .andExpect(jsonPath("$.savings.amountEur").value(81.0))
                .andReturn().getResponse().getContentAsString();
        assertMatchesContract(mockMvc, objectMapper, "MembershipEnergyMetricsResponse", body);
    }

    @Test
    @DisplayName("ENM-010 AC2 AC3 in August B is left out: one supply with data out of one, coverage over A alone")
    void augustLeavesBOut() throws Exception {
        givenAAlwaysActiveAndBOutSince15July();

        metrics("2026-08-01T00:00:00+02:00", "2026-09-01T00:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coverage.supplyCount").value(1))
                .andExpect(jsonPath("$.coverage.suppliesWithData").value(1))
                .andExpect(jsonPath("$.coverage.expectedHours").value(744))
                .andExpect(jsonPath("$.coverage.hoursWithData").value(744))
                .andExpect(jsonPath("$.energy.selfConsumptionKWh").value(closeTo(372.0, TOLERANCE)))
                .andExpect(jsonPath("$.savings.amountEur").value(55.8));
    }

    @Test
    @DisplayName("ENM-010 ENM-001 ENM-002 AC6 a month only a supply out of it for the whole month has published is "
            + "not published: the reference month is resolved from A alone")
    void aMonthPublishedOnlyByASupplyOutOfItIsNotTheReferenceMonth() throws Exception {
        Supply a = supply();
        Supply b = supply();
        outPeriods.disable(b, EXIT);
        // A is published up to October; only B, out since July, has records in November.
        writeHours(a, FIRST_DAY, LocalDate.of(2026, 10, 31), 1f, 0.5f, 0.25f);
        writeHours(b, FIRST_DAY, EXIT.minusDays(1), 1f, 0.5f, 0.25f);
        writeHours(b, EXIT, LAST_DAY, 100f, 50f, 25f);

        latestMetrics()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.startDate").value("2026-10-01T00:00:00+02:00"))
                .andExpect(jsonPath("$.period.endDate").value("2026-11-01T00:00:00+01:00"))
                .andExpect(jsonPath("$.coverage.supplyCount").value(1))
                // October has 745 hours: the clocks go back on the 25th.
                .andExpect(jsonPath("$.coverage.expectedHours").value(745))
                .andExpect(jsonPath("$.energy.selfConsumptionKWh").value(closeTo(372.5, TOLERANCE)));
    }

    @Test
    @DisplayName("ENM-010 SUP-016 AC10 a legacy disabled supply with no recorded change is left out of every period")
    void aLegacyDisabledSupplyIsLeftOut() throws Exception {
        Supply a = supply();
        Supply legacy = legacyDisabledSupply();
        writeHours(a, FIRST_DAY, LAST_DAY, 1f, 0.5f, 0.25f);
        writeHours(legacy, FIRST_DAY, LAST_DAY, 100f, 50f, 25f);

        metrics("2026-07-01T00:00:00+02:00", "2026-08-01T00:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coverage.supplyCount").value(1))
                .andExpect(jsonPath("$.coverage.expectedHours").value(744))
                .andExpect(jsonPath("$.energy.selfConsumptionKWh").value(closeTo(372.0, TOLERANCE)));
        latestMetrics()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.startDate").value("2026-11-01T00:00:00+01:00"))
                .andExpect(jsonPath("$.coverage.supplyCount").value(1));
        monthly("2026-06-01T00:00:00+02:00", "2026-08-01T00:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].supplyCount").value(1))
                .andExpect(jsonPath("$[1].supplyCount").value(1))
                .andExpect(jsonPath("$[1].selfConsumptionKWh").value(372.0));
    }

    @Test
    @DisplayName("ENM-010 SUP-016 AC10 when no period resolves, a legacy disabled supply is not counted either")
    void aLegacyDisabledSupplyIsNotCountedWhenNoPeriodResolves() throws Exception {
        Supply legacy = legacyDisabledSupply();
        writeHours(legacy, FIRST_DAY, LAST_DAY, 100f, 50f, 25f);

        latestMetrics()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.startDate").isEmpty())
                .andExpect(jsonPath("$.coverage.supplyCount").value(0));
        recordedMetrics()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.startDate").isEmpty())
                .andExpect(jsonPath("$.coverage.supplyCount").value(0));
    }

    @Test
    @DisplayName("ENM-010 AC3 with no dates, the period is bounded only by the records stored while a supply was in "
            + "its community")
    void theRecordedPeriodIgnoresRecordsInOutHours() throws Exception {
        Supply a = supply();
        Supply b = supply();
        outPeriods.disable(b, EXIT);
        writeHours(a, FIRST_DAY, LocalDate.of(2026, 9, 30), 1f, 0.5f, 0.25f);
        writeHours(b, FIRST_DAY, EXIT.minusDays(1), 1f, 0.5f, 0.25f);
        writeHours(b, EXIT, LAST_DAY, 100f, 50f, 25f);

        recordedMetrics()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.startDate").value("2026-06-01T00:00:00+02:00"))
                .andExpect(jsonPath("$.period.endDate").value("2026-10-01T00:00:00+02:00"))
                .andExpect(jsonPath("$.coverage.supplyCount").value(2));
    }

    @Test
    @DisplayName("ENM-010 AC14 with no dates, records stamped after the current hour still bound the period of "
            + "supplies never out, as before")
    void theRecordedPeriodStillReachesRecordsStampedAfterTheCurrentHour() throws Exception {
        Supply a = supply();
        Supply b = supply();
        writeHours(a, FIRST_DAY, LocalDate.of(2026, 12, 31), 1f, 0.5f, 0.25f);
        writeHours(b, FIRST_DAY, LAST_DAY, 1f, 0.5f, 0.25f);

        recordedMetrics()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.startDate").value("2026-06-01T00:00:00+02:00"))
                .andExpect(jsonPath("$.period.endDate").value("2027-01-01T00:00:00+01:00"))
                .andExpect(jsonPath("$.coverage.supplyCount").value(2));
    }

    @Test
    @DisplayName("ENM-010 AC11 a status change undone the same day leaves every figure as for a supply never disabled")
    void aSameDayUndoChangesNothing() throws Exception {
        Supply a = supply();
        Supply undone = supply();
        outPeriods.disable(undone, EXIT);
        outPeriods.enable(undone, EXIT);
        writeHours(a, FIRST_DAY, LAST_DAY, 1f, 0.5f, 0.25f);
        writeHours(undone, FIRST_DAY, LAST_DAY, 1f, 0.5f, 0.25f);

        metrics("2026-07-01T00:00:00+02:00", "2026-08-01T00:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coverage.supplyCount").value(2))
                .andExpect(jsonPath("$.coverage.expectedHours").value(1488))
                .andExpect(jsonPath("$.energy.selfConsumptionKWh").value(closeTo(744.0, TOLERANCE)));
        daily("2026-07-14T00:00:00+02:00", "2026-07-16T00:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[1].supplyCount").value(2))
                .andExpect(jsonPath("$[1].suppliesWithData").value(2));
    }

    // --- Hourly profile ---

    @Test
    @DisplayName("ENM-010 ENM-004 ENM-005 AC7 the hourly profile counts B only in its active hours of the reference "
            + "month, in coverage and in samples")
    void theHourlyProfileUsesTheActiveHours() throws Exception {
        Supply a = supply();
        Supply b = supply();
        outPeriods.disable(b, EXIT);
        // Nothing after July, so July is the reference month.
        writeHours(a, FIRST_DAY, LocalDate.of(2026, 7, 31), 1f, 0.5f, 0.25f);
        writeHours(b, FIRST_DAY, EXIT.minusDays(1), 1f, 0.5f, 0.25f);
        writeHours(b, EXIT, LocalDate.of(2026, 7, 31), 100f, 50f, 25f);

        String body = mockMvc.perform(get(BASE + "/energy-metrics/hourly-profile", community.getId(), member.getId())
                        .header(HttpHeaders.AUTHORIZATION, loginUser(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.startDate").value("2026-07-01T00:00:00+02:00"))
                .andExpect(jsonPath("$.coverage.supplyCount").value(2))
                .andExpect(jsonPath("$.coverage.expectedHours").value(1080))
                .andExpect(jsonPath("$.coverage.hoursWithData").value(1080))
                // 31 days of A and 14 of B; every sample is 1 kWh from the grid plus 0.5 self-consumed.
                .andExpect(jsonPath("$.buckets[10].totalConsumptionSampleCount").value(45))
                .andExpect(jsonPath("$.buckets[10].averageTotalConsumptionKWh").value(closeTo(1.5, TOLERANCE)))
                .andReturn().getResponse().getContentAsString();
        assertMatchesContract(mockMvc, objectMapper, "MembershipHourlyProfileResponse", body);
    }

    // --- Series ---

    @Test
    @DisplayName("ENM-010 MCS-004 AC4 the monthly series counts B in June and July, only until 14 July, and leaves "
            + "it out of August and September")
    void theMonthlySeriesCountsBOnlyWhileActive() throws Exception {
        givenAAlwaysActiveAndBOutSince15July();

        String body = monthly("2026-06-01T00:00:00+02:00", "2026-10-01T00:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].supplyCount").value(2))
                .andExpect(jsonPath("$[0].suppliesWithData").value(2))
                .andExpect(jsonPath("$[0].selfConsumptionKWh").value(720.0))
                // B passes the threshold over its 336 active hours of July.
                .andExpect(jsonPath("$[1].supplyCount").value(2))
                .andExpect(jsonPath("$[1].suppliesWithData").value(2))
                .andExpect(jsonPath("$[1].selfConsumptionKWh").value(540.0))
                .andExpect(jsonPath("$[1].savingsEur").value(81.0))
                .andExpect(jsonPath("$[2].supplyCount").value(1))
                .andExpect(jsonPath("$[2].suppliesWithData").value(1))
                .andExpect(jsonPath("$[2].selfConsumptionKWh").value(372.0))
                .andExpect(jsonPath("$[3].supplyCount").value(1))
                .andExpect(jsonPath("$[3].selfConsumptionKWh").value(360.0))
                .andReturn().getResponse().getContentAsString();
        assertMatchesContract(mockMvc, objectMapper, "MembershipMonthlyConsumptionBucketResponse",
                objectMapper.readTree(body).get(1).toString());
    }

    @Test
    @DisplayName("ENM-010 MCS-004 AC9 a supply that rejoins counts until its exit, is left out while out, and counts "
            + "fully again from its return")
    void aSupplyThatRejoinsCountsAgain() throws Exception {
        Supply a = supply();
        Supply b = supply();
        LocalDate back = LocalDate.of(2026, 9, 1);
        outPeriods.disable(b, EXIT);
        outPeriods.enable(b, back);
        writeHours(a, FIRST_DAY, LAST_DAY, 1f, 0.5f, 0.25f);
        writeHours(b, FIRST_DAY, EXIT.minusDays(1), 1f, 0.5f, 0.25f);
        writeHours(b, EXIT, back.minusDays(1), 100f, 50f, 25f);
        writeHours(b, back, LAST_DAY, 1f, 0.5f, 0.25f);

        monthly("2026-07-01T00:00:00+02:00", "2026-10-01T00:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].supplyCount").value(2))
                .andExpect(jsonPath("$[0].selfConsumptionKWh").value(540.0))
                .andExpect(jsonPath("$[1].supplyCount").value(1))
                .andExpect(jsonPath("$[1].selfConsumptionKWh").value(372.0))
                .andExpect(jsonPath("$[2].supplyCount").value(2))
                .andExpect(jsonPath("$[2].suppliesWithData").value(2))
                .andExpect(jsonPath("$[2].selfConsumptionKWh").value(720.0));
        metrics("2026-07-01T00:00:00+02:00", "2026-10-01T00:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coverage.supplyCount").value(2))
                // A's 2208 hours, B's 336 in July and 720 in September.
                .andExpect(jsonPath("$.coverage.expectedHours").value(2208 + 336 + 720));
    }

    @Test
    @DisplayName("ENM-010 MCS-002 AC5 the daily series counts B on 13 and 14 July and not from 15 July")
    void theDailySeriesCountsBUntilItsExit() throws Exception {
        givenAAlwaysActiveAndBOutSince15July();

        String body = daily("2026-07-13T00:00:00+02:00", "2026-07-17T00:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].date").value("2026/07/13"))
                .andExpect(jsonPath("$[0].supplyCount").value(2))
                .andExpect(jsonPath("$[0].suppliesWithData").value(2))
                .andExpect(jsonPath("$[0].selfConsumptionKWh").value(24.0))
                .andExpect(jsonPath("$[1].supplyCount").value(2))
                .andExpect(jsonPath("$[1].suppliesWithData").value(2))
                .andExpect(jsonPath("$[2].date").value("2026/07/15"))
                .andExpect(jsonPath("$[2].supplyCount").value(1))
                .andExpect(jsonPath("$[2].suppliesWithData").value(1))
                .andExpect(jsonPath("$[2].selfConsumptionKWh").value(12.0))
                .andExpect(jsonPath("$[3].supplyCount").value(1))
                .andExpect(jsonPath("$[3].selfConsumptionKWh").value(12.0))
                .andReturn().getResponse().getContentAsString();
        assertMatchesContract(mockMvc, objectMapper, "MembershipDailyConsumptionBucketResponse",
                objectMapper.readTree(body).get(2).toString());
    }

    @Test
    @DisplayName("ENM-010 MCS-003 AC5 the hourly series cuts B at local midnight of 15 July")
    void theHourlySeriesCutsAtLocalMidnight() throws Exception {
        givenAAlwaysActiveAndBOutSince15July();

        String body = hourly("2026-07-14T22:00:00+02:00", "2026-07-15T02:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[1].startsAt").value("2026-07-14T23:00:00+02:00"))
                .andExpect(jsonPath("$[1].supplyCount").value(2))
                .andExpect(jsonPath("$[1].suppliesWithData").value(2))
                .andExpect(jsonPath("$[1].selfConsumptionKWh").value(1.0))
                .andExpect(jsonPath("$[2].startsAt").value("2026-07-15T00:00:00+02:00"))
                .andExpect(jsonPath("$[2].supplyCount").value(1))
                .andExpect(jsonPath("$[2].suppliesWithData").value(1))
                .andExpect(jsonPath("$[2].selfConsumptionKWh").value(0.5))
                .andReturn().getResponse().getContentAsString();
        assertMatchesContract(mockMvc, objectMapper, "MembershipHourlyConsumptionBucketResponse",
                objectMapper.readTree(body).get(2).toString());
    }

    @Test
    @DisplayName("ENM-010 MCS-002 MCS-003 a supply leaving the day after the clocks go back counts all 25 hours of "
            + "that day, and none of the next")
    void aSupplyLeavingAfterTheDaylightSavingDayCountsItsTwentyFiveHours() throws Exception {
        Supply a = supply();
        Supply c = supply();
        LocalDate exit = LocalDate.of(2026, 10, 26);
        outPeriods.disable(c, exit);
        writeHours(a, LocalDate.of(2026, 10, 20), LAST_DAY, 1f, 0.5f, 0.25f);
        writeHours(c, LocalDate.of(2026, 10, 20), exit.minusDays(1), 1f, 0.5f, 0.25f);
        writeHours(c, exit, LAST_DAY, 100f, 50f, 25f);

        daily("2026-10-25T00:00:00+02:00", "2026-10-27T00:00:00+01:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].date").value("2026/10/25"))
                .andExpect(jsonPath("$[0].supplyCount").value(2))
                .andExpect(jsonPath("$[0].suppliesWithData").value(2))
                .andExpect(jsonPath("$[0].selfConsumptionKWh").value(25.0))
                .andExpect(jsonPath("$[1].supplyCount").value(1))
                .andExpect(jsonPath("$[1].selfConsumptionKWh").value(12.0));
        hourly("2026-10-25T22:00:00+01:00", "2026-10-26T02:00:00+01:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[1].startsAt").value("2026-10-25T23:00:00+01:00"))
                .andExpect(jsonPath("$[1].supplyCount").value(2))
                .andExpect(jsonPath("$[2].startsAt").value("2026-10-26T00:00:00+01:00"))
                .andExpect(jsonPath("$[2].supplyCount").value(1))
                .andExpect(jsonPath("$[2].selfConsumptionKWh").value(0.5));
    }

    // --- Payback ---

    /**
     * The community has shared energy since 1 June. A's 4393 hours up to 1 December, and B's 1056 before its exit,
     * each self-consume 0.5 kWh: 2724.5 kWh, 408.675 EUR. Counting B's records after its exit would add 50 kWh an
     * hour.
     */
    @Test
    @DisplayName("ENM-010 AC8 AC3 payback prices B's savings only until 14 July, whatever was stored after")
    void paybackPricesBOnlyUntilItsExit() throws Exception {
        givenAAlwaysActiveAndBOutSince15July();
        givenTheCommunitySharesEnergySince1June();

        String body = payback()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.savedEur").value(closeTo(408.675, 0.006)))
                .andReturn().getResponse().getContentAsString();
        assertMatchesContract(mockMvc, objectMapper, "MembershipPaybackResponse", body);
    }

    /**
     * B self-consumes 0.5 kWh in each of its 1056 hours before its exit and its 2185 after its return, and A in its
     * 4393: 3817 kWh, 572.55 EUR.
     */
    @Test
    @DisplayName("ENM-010 AC9 payback prices a supply that rejoined again from its return")
    void paybackPricesASupplyThatRejoinedFromItsReturn() throws Exception {
        Supply a = supply();
        Supply b = supply();
        LocalDate back = LocalDate.of(2026, 9, 1);
        outPeriods.disable(b, EXIT);
        outPeriods.enable(b, back);
        writeHours(a, FIRST_DAY, LAST_DAY, 1f, 0.5f, 0.25f);
        writeHours(b, FIRST_DAY, EXIT.minusDays(1), 1f, 0.5f, 0.25f);
        writeHours(b, EXIT, back.minusDays(1), 100f, 50f, 25f);
        writeHours(b, back, LAST_DAY, 1f, 0.5f, 0.25f);
        givenTheCommunitySharesEnergySince1June();

        payback()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.savedEur").value(closeTo(572.55, 0.006)));
    }

    @Test
    @DisplayName("ENM-010 SUP-016 AC10 payback prices nothing of a legacy disabled supply")
    void paybackPricesNothingOfALegacyDisabledSupply() throws Exception {
        Supply legacy = legacyDisabledSupply();
        writeHours(legacy, FIRST_DAY, LAST_DAY, 100f, 50f, 25f);
        givenTheCommunitySharesEnergySince1June();

        payback()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.savedEur").value(0.0));
    }

    // --- Query count ---

    @Test
    @DisplayName("ENM-010 AC15 the histories of every supply of the membership are read once per request")
    void theHistoriesAreReadOncePerRequest() throws Exception {
        for (int i = 0; i < 3; i++) {
            Supply supply = supply();
            outPeriods.disable(supply, EXIT.plusDays(i));
            writeHours(supply, LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31), 1f, 0.5f, 0.25f);
        }
        String token = loginUser(member);

        assertEquals(1, historyReads(() -> metrics("2026-07-01T00:00:00+02:00", "2026-08-01T00:00:00+02:00", token)));
        assertEquals(1, historyReads(() -> latestMetrics(token)));
        assertEquals(1, historyReads(() -> mockMvc.perform(get(BASE + "/energy-metrics/hourly-profile",
                community.getId(), member.getId()).header(HttpHeaders.AUTHORIZATION, token))));
        assertEquals(1, historyReads(() -> request("/consumption/monthly", "2026-07-01T00:00:00+02:00",
                "2026-08-01T00:00:00+02:00", token)));
        assertEquals(1, historyReads(() -> request("/consumption/daily", "2026-07-01T00:00:00+02:00",
                "2026-08-01T00:00:00+02:00", token)));
        assertEquals(1, historyReads(() -> request("/consumption/hourly", "2026-07-14T00:00:00+02:00",
                "2026-07-17T00:00:00+02:00", token)));
        givenTheCommunitySharesEnergySince1June();
        assertEquals(1, historyReads(() -> mockMvc.perform(get(BASE + "/payback", community.getId(), member.getId())
                .header(HttpHeaders.AUTHORIZATION, token))));
    }

    // --- Helpers ---

    /**
     * A, never out, and B, out since 15 July with an anomaly in every hour after it, both with a record at every hour
     * from June to November.
     */
    private void givenAAlwaysActiveAndBOutSince15July() {
        Supply a = supply();
        Supply b = supply();
        outPeriods.disable(b, EXIT);
        writeHours(a, FIRST_DAY, LAST_DAY, 1f, 0.5f, 0.25f);
        writeHours(b, FIRST_DAY, EXIT.minusDays(1), 1f, 0.5f, 0.25f);
        writeHours(b, EXIT, LAST_DAY, 100f, 50f, 25f);
    }

    /**
     * A coefficient of a plant of the community in force since 1 June, which is when payback starts counting.
     */
    private void givenTheCommunitySharesEnergySince1June() {
        Plant plant = outPeriods.plant(community);
        SharingAgreement agreement = outPeriods.agreement(plant, SharingAgreementStatus.PUBLISHED);
        outPeriods.coefficient(agreement, outPeriods.supply(community), SupplyOutPeriodTestFixture.QUARTER, FIRST_DAY,
                null);
    }

    private ResultActions payback() throws Exception {
        return mockMvc.perform(get(BASE + "/payback", community.getId(), member.getId())
                .header(HttpHeaders.AUTHORIZATION, loginUser(member)));
    }

    private Supply supply() {
        return createSupplyRepository.create(SupplyMother.random().build(), UserId.of(member.getId()),
                community.getId());
    }

    /**
     * A supply disabled before status changes were dated (SUP-016): it has no change. Disabled through the domain
     * repository rather than {@link SupplyOutPeriodTestFixture#legacyDisabledSupply}, which gives it another owner.
     */
    private Supply legacyDisabledSupply() {
        return createSupplyRepository.create(SupplyMother.random().withEnabled(false).build(),
                UserId.of(member.getId()), community.getId());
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

    private ResultActions metrics(String startDate, String endDate) throws Exception {
        return metrics(startDate, endDate, loginUser(member));
    }

    private ResultActions metrics(String startDate, String endDate, String token) throws Exception {
        return request("/energy-metrics", startDate, endDate, token);
    }

    private ResultActions latestMetrics() throws Exception {
        return latestMetrics(loginUser(member));
    }

    private ResultActions latestMetrics(String token) throws Exception {
        return mockMvc.perform(get(BASE + "/energy-metrics", community.getId(), member.getId())
                .queryParam("period", "LATEST_PUBLISHED_MONTH")
                .header(HttpHeaders.AUTHORIZATION, token));
    }

    private ResultActions recordedMetrics() throws Exception {
        return mockMvc.perform(get(BASE + "/energy-metrics", community.getId(), member.getId())
                .header(HttpHeaders.AUTHORIZATION, loginUser(member)));
    }

    private ResultActions monthly(String startDate, String endDate) throws Exception {
        return request("/consumption/monthly", startDate, endDate, loginUser(member));
    }

    private ResultActions daily(String startDate, String endDate) throws Exception {
        return request("/consumption/daily", startDate, endDate, loginUser(member));
    }

    private ResultActions hourly(String startDate, String endDate) throws Exception {
        return request("/consumption/hourly", startDate, endDate, loginUser(member));
    }

    private ResultActions request(String path, String startDate, String endDate, String token) throws Exception {
        return mockMvc.perform(get(BASE + path, community.getId(), member.getId())
                .queryParam("startDate", startDate)
                .queryParam("endDate", endDate)
                .header(HttpHeaders.AUTHORIZATION, token));
    }

    /**
     * How many times the request read the supplies' status histories.
     */
    private long historyReads(Request request) throws Exception {
        entityManager.flush();
        entityManager.clear();
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        request.perform().andExpect(status().isOk());
        return Arrays.stream(statistics.getQueries())
                .filter(query -> query.contains("supply_status_changes"))
                .mapToLong(query -> statistics.getQueryStatistics(query).getExecutionCount())
                .sum();
    }

    @FunctionalInterface
    private interface Request {
        ResultActions perform() throws Exception;
    }
}
