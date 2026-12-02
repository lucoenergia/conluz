package org.lucoenergia.conluz.infrastructure.admin.community.energy;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyRepository;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.community.CommunityMembershipJpaRepository;
import org.lucoenergia.conluz.infrastructure.admin.community.MembershipStateTestSupport;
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
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ResponseContractAssertions.assertMatchesContract;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The community figures count a supply only while it is in its community (CEM-002, ENM-010, #654), end to end over a
 * real PostgreSQL and InfluxDB, in a community of each test's own.
 *
 * <p>The community has three supplies: A, never out; B, out of its community since 15 July 2026 and disabled today;
 * and C, disabled before status changes were dated, so out for its whole history (SUP-016). Every hour of the three
 * supplies from June to November holds a record. A's records, and B's while it is in its community, carry 1 kWh from
 * the grid, 0.5 kWh self-consumed and 0.25 kWh of surplus. B's records stored after its exit and all of C's are an
 * anomaly (ADR-0007 §4) and carry a hundred times as much, so a figure that added any of them would be unmistakable.
 * The clock is fixed at 2026-12-01, and the zone is Europe/Madrid.
 *
 * <p>July has 744 hours and B is in its community during 14 of its days, 336 hours; August has 744, September 720.
 */
@Transactional
class CommunityFiguresActivityControllerTest extends BaseControllerTest {

    private static final String BASE = "/api/v1/communities/{communityId}";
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
    private CommunityEnergyTestFixture energyFixture;
    @Autowired
    private CreateSupplyRepository createSupplyRepository;
    @Autowired
    private CommunityMembershipJpaRepository membershipJpaRepository;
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
    void givenACommunityOfItsOwnWithAMember() {
        travelTo(NOW);
        community = outPeriods.community();
        member = energyFixture.createMember(community.getId());
    }

    @AfterEach
    void clearWrittenSeries() {
        writtenCups.forEach(influxFixture::clear);
        energyFixture.clear();
    }

    // --- Energy metrics ---

    @Test
    @DisplayName("CEM-002 CEM-003 CEM-004 AC1 AC5 in July A and B count, B only until 14 July, and C not at all")
    void julyCountsBOnlyUntilItsExitAndNeverC() throws Exception {
        givenABAndC();

        String body = metrics(JULY, AUGUST)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coverage.supplyCount").value(2))
                // B has data over its 336 active hours, which it would not over the 744 of July.
                .andExpect(jsonPath("$.coverage.suppliesWithData").value(2))
                // A's 744 hours and B's 336, at 0.5 and 0.25 kWh each.
                .andExpect(jsonPath("$.energy.selfConsumptionKWh").value(closeTo(540.0, TOLERANCE)))
                .andExpect(jsonPath("$.energy.surplusKWh").value(closeTo(270.0, TOLERANCE)))
                .andExpect(jsonPath("$.selfConsumptionRatio").value(closeTo(540.0 / 810.0, 1e-4)))
                .andReturn().getResponse().getContentAsString();
        assertMatchesContract(mockMvc, objectMapper, "CommunityEnergyMetricsResponse", body);
    }

    @Test
    @DisplayName("CEM-002 CEM-004 AC2 in August only A counts")
    void augustCountsOnlyA() throws Exception {
        givenABAndC();

        metrics(AUGUST, "2026-09-01T00:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coverage.supplyCount").value(1))
                .andExpect(jsonPath("$.coverage.suppliesWithData").value(1))
                .andExpect(jsonPath("$.energy.selfConsumptionKWh").value(closeTo(372.0, TOLERANCE)))
                .andExpect(jsonPath("$.energy.surplusKWh").value(closeTo(186.0, TOLERANCE)));
    }

    @Test
    @DisplayName("CEM-002 AC6 B counts in its active hours whatever its owner's membership status: disabled or "
            + "pending")
    void bCountsWhateverItsOwnersMembershipStatus() throws Exception {
        User owner = energyFixture.createMember(community.getId());
        Supply a = supply();
        Supply b = ownedSupply(owner);
        outPeriods.disable(b, EXIT);
        writeHours(a, FIRST_DAY, LAST_DAY, 1f, 0.5f, 0.25f);
        writeHours(b, FIRST_DAY, EXIT.minusDays(1), 1f, 0.5f, 0.25f);
        writeHours(b, EXIT, LAST_DAY, 100f, 50f, 25f);

        MembershipStateTestSupport.markDisabled(membershipJpaRepository, owner.getId(), community.getId());
        metrics(JULY, AUGUST)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coverage.supplyCount").value(2))
                .andExpect(jsonPath("$.energy.selfConsumptionKWh").value(closeTo(540.0, TOLERANCE)));

        User pendingOwner = energyFixture.createMember(community.getId());
        Supply c = ownedSupply(pendingOwner);
        outPeriods.disable(c, EXIT);
        writeHours(c, FIRST_DAY, EXIT.minusDays(1), 1f, 0.5f, 0.25f);
        MembershipStateTestSupport.markPending(membershipJpaRepository, pendingOwner.getId(), community.getId());
        metrics(JULY, AUGUST)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coverage.supplyCount").value(3))
                .andExpect(jsonPath("$.energy.selfConsumptionKWh").value(closeTo(708.0, TOLERANCE)));
    }

    @Test
    @DisplayName("CEM-001 CEM-002 AC7 a month only a supply out of it for the whole month has published is not the "
            + "anchor: the latest published month is resolved from A alone, even when that supply is enabled today")
    void aMonthPublishedOnlyByASupplyOutOfItIsNotTheAnchor() throws Exception {
        Supply a = supply();
        Supply b = supply();
        Supply c = outPeriods.legacyDisabledSupply(community);
        outPeriods.disable(b, EXIT);
        // B rejoins today: enabled now, but out of the community during the whole of November.
        outPeriods.enable(b, LocalDate.of(2026, 12, 1));
        // A is published up to October; only B, out from July to November, and C, out for ever, have records in
        // November.
        writeHours(a, FIRST_DAY, LocalDate.of(2026, 10, 31), 1f, 0.5f, 0.25f);
        writeHours(b, FIRST_DAY, EXIT.minusDays(1), 1f, 0.5f, 0.25f);
        writeHours(b, EXIT, LAST_DAY, 100f, 50f, 25f);
        writeHours(c, FIRST_DAY, LAST_DAY, 100f, 50f, 25f);

        latestMetrics()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.startDate").value("2026-10-01T00:00:00+02:00"))
                .andExpect(jsonPath("$.period.endDate").value("2026-11-01T00:00:00+01:00"))
                .andExpect(jsonPath("$.coverage.supplyCount").value(1))
                // October has 745 hours: the clocks go back on the 25th.
                .andExpect(jsonPath("$.energy.selfConsumptionKWh").value(closeTo(372.5, TOLERANCE)));
    }

    @Test
    @DisplayName("CEM-002 CEM-004 when no period resolves, a supply out of the community during the whole range "
            + "searched is not counted")
    void aSupplyOutOfTheWholeSearchWindowIsNotCountedWhenNoPeriodResolves() throws Exception {
        Supply c = outPeriods.legacyDisabledSupply(community);
        writeHours(c, FIRST_DAY, LAST_DAY, 100f, 50f, 25f);

        latestMetrics()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.startDate").value(nullValue()))
                .andExpect(jsonPath("$.coverage.supplyCount").value(0))
                .andExpect(jsonPath("$.energy.selfConsumptionKWh").value(nullValue()));
    }

    @Test
    @DisplayName("CEM-002 AC5 with no dates, the period is bounded only by the records stored while a supply was in "
            + "the community")
    void theRecordedPeriodIgnoresRecordsInOutHours() throws Exception {
        Supply a = supply();
        Supply b = supply();
        outPeriods.disable(b, EXIT);
        writeHours(a, LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31), 1f, 0.5f, 0.25f);
        writeHours(b, LocalDate.of(2026, 7, 1), EXIT.minusDays(1), 1f, 0.5f, 0.25f);
        writeHours(b, EXIT, LAST_DAY, 100f, 50f, 25f);

        mockMvc.perform(get(BASE + "/energy-metrics", community.getId())
                        .header(HttpHeaders.AUTHORIZATION, loginUser(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.startDate").value(JULY))
                .andExpect(jsonPath("$.period.endDate").value(AUGUST))
                .andExpect(jsonPath("$.energy.selfConsumptionKWh").value(closeTo(540.0, TOLERANCE)));
    }

    @Test
    @DisplayName("CEM-008 CEM-010 AC5 the surplus income prices only the surplus of the hours a supply was in the "
            + "community")
    void theSurplusIncomePricesOnlyActiveHours() throws Exception {
        // The fixture's prices must fall inside its window, in autumn 2025.
        LocalDate first = LocalDate.of(2025, 9, 30);
        LocalDate exit = LocalDate.of(2025, 10, 1);
        Supply a = supply();
        Supply b = supply();
        outPeriods.disable(b, exit);
        writeHours(a, first, exit, 1f, 0.5f, 0.25f);
        writeHours(b, first, first, 1f, 0.5f, 0.25f);
        writeHours(b, exit, exit, 100f, 50f, 25f);
        hoursOf(first, exit).forEach(hour -> energyFixture.writePrice(hour, 0.10));

        String body = metrics("2025-09-30T00:00:00+02:00", "2025-10-02T00:00:00+02:00")
                .andExpect(status().isOk())
                // A's 48 hours and B's 24, at 0.25 kWh each.
                .andExpect(jsonPath("$.energy.surplusKWh").value(closeTo(18.0, TOLERANCE)))
                .andExpect(jsonPath("$.surplusIncome.unpricedSurplusKWh").value(closeTo(0.0, TOLERANCE)))
                .andReturn().getResponse().getContentAsString();
        // 18 kWh at 0.10 EUR/kWh; B's 600 kWh after its exit would add 60.
        assertEquals(1.80, objectMapper.readTree(body).at("/surplusIncome/amountEur").asDouble(), TOLERANCE);
    }

    @Test
    @DisplayName("CEM-002 CEM-004 AC8 a community whose supplies were never out counts every supply over the whole "
            + "period")
    void aCommunityNeverOutCountsEverySupplyOverTheWholePeriod() throws Exception {
        Supply a = supply();
        Supply b = supply();
        writeHours(a, FIRST_DAY, LAST_DAY, 1f, 0.5f, 0.25f);
        writeHours(b, FIRST_DAY, LAST_DAY, 1f, 0.5f, 0.25f);

        metrics(JULY, AUGUST)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coverage.supplyCount").value(2))
                .andExpect(jsonPath("$.coverage.suppliesWithData").value(2))
                .andExpect(jsonPath("$.energy.selfConsumptionKWh").value(closeTo(744.0, TOLERANCE)));
        monthly("2026-06-01T00:00:00+02:00", "2026-10-01T00:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].supplyCount").value(2))
                .andExpect(jsonPath("$[3].supplyCount").value(2));
    }

    // --- Series ---

    @Test
    @DisplayName("CEM-006 AC3 the monthly series counts 2, 2, 1 and 1 supplies from June to September, B only until "
            + "14 July")
    void theMonthlySeriesCountsBOnlyWhileActive() throws Exception {
        givenABAndC();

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
                .andExpect(jsonPath("$[1].surplusKWh").value(270.0))
                .andExpect(jsonPath("$[2].supplyCount").value(1))
                .andExpect(jsonPath("$[2].suppliesWithData").value(1))
                .andExpect(jsonPath("$[2].selfConsumptionKWh").value(372.0))
                .andExpect(jsonPath("$[3].supplyCount").value(1))
                .andExpect(jsonPath("$[3].selfConsumptionKWh").value(360.0))
                .andReturn().getResponse().getContentAsString();
        assertMatchesContract(mockMvc, objectMapper, "CommunityMonthlyEnergyBucketResponse",
                objectMapper.readTree(body).get(1).toString());
    }

    @Test
    @DisplayName("CEM-006 AC4 the daily series counts B on 13 and 14 July and not from 15 July")
    void theDailySeriesCountsBUntilItsExit() throws Exception {
        givenABAndC();

        String body = daily("2026-07-13T00:00:00+02:00", "2026-07-17T00:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].supplyCount").value(2))
                .andExpect(jsonPath("$[0].suppliesWithData").value(2))
                .andExpect(jsonPath("$[0].selfConsumptionKWh").value(24.0))
                .andExpect(jsonPath("$[1].supplyCount").value(2))
                .andExpect(jsonPath("$[1].selfConsumptionKWh").value(24.0))
                .andExpect(jsonPath("$[2].supplyCount").value(1))
                .andExpect(jsonPath("$[2].suppliesWithData").value(1))
                .andExpect(jsonPath("$[2].selfConsumptionKWh").value(12.0))
                .andExpect(jsonPath("$[3].supplyCount").value(1))
                .andExpect(jsonPath("$[3].selfConsumptionKWh").value(12.0))
                .andReturn().getResponse().getContentAsString();
        assertMatchesContract(mockMvc, objectMapper, "CommunityDailyEnergyBucketResponse",
                objectMapper.readTree(body).get(2).toString());
    }

    @Test
    @DisplayName("CEM-006 AC4 the hourly series cuts B at local midnight of 15 July")
    void theHourlySeriesCutsAtLocalMidnight() throws Exception {
        givenABAndC();

        String body = hourly("2026-07-14T22:00:00+02:00", "2026-07-15T02:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].supplyCount").value(2))
                .andExpect(jsonPath("$[0].selfConsumptionKWh").value(1.0))
                .andExpect(jsonPath("$[1].supplyCount").value(2))
                .andExpect(jsonPath("$[1].selfConsumptionKWh").value(1.0))
                .andExpect(jsonPath("$[2].startsAt").value("2026-07-15T00:00:00+02:00"))
                .andExpect(jsonPath("$[2].supplyCount").value(1))
                .andExpect(jsonPath("$[2].suppliesWithData").value(1))
                .andExpect(jsonPath("$[2].selfConsumptionKWh").value(0.5))
                .andExpect(jsonPath("$[3].supplyCount").value(1))
                .andExpect(jsonPath("$[3].selfConsumptionKWh").value(0.5))
                .andReturn().getResponse().getContentAsString();
        assertMatchesContract(mockMvc, objectMapper, "CommunityHourlyEnergyBucketResponse",
                objectMapper.readTree(body).get(2).toString());
    }

    @Test
    @DisplayName("CEM-006 AC4 a supply leaving the day after the clocks go back counts all 25 hours of that day, and "
            + "none after")
    void aSupplyLeavingAfterTheDaylightSavingDayCountsItsTwentyFiveHours() throws Exception {
        LocalDate dstExit = LocalDate.of(2026, 10, 26);
        Supply a = supply();
        Supply d = supply();
        outPeriods.disable(d, dstExit);
        writeHours(a, FIRST_DAY, LAST_DAY, 1f, 0.5f, 0.25f);
        writeHours(d, FIRST_DAY, dstExit.minusDays(1), 1f, 0.5f, 0.25f);
        writeHours(d, dstExit, LAST_DAY, 100f, 50f, 25f);

        daily("2026-10-24T00:00:00+02:00", "2026-10-28T00:00:00+01:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].supplyCount").value(2))
                .andExpect(jsonPath("$[0].selfConsumptionKWh").value(24.0))
                // 25 October has 25 hours, each with A's and D's 0.5 kWh.
                .andExpect(jsonPath("$[1].supplyCount").value(2))
                .andExpect(jsonPath("$[1].suppliesWithData").value(2))
                .andExpect(jsonPath("$[1].selfConsumptionKWh").value(25.0))
                .andExpect(jsonPath("$[2].supplyCount").value(1))
                .andExpect(jsonPath("$[2].selfConsumptionKWh").value(12.0))
                .andExpect(jsonPath("$[3].supplyCount").value(1));
        hourly("2026-10-25T00:00:00+02:00", "2026-10-26T02:00:00+01:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(27))
                .andExpect(jsonPath("$[24].startsAt").value("2026-10-25T23:00:00+01:00"))
                .andExpect(jsonPath("$[24].supplyCount").value(2))
                .andExpect(jsonPath("$[24].selfConsumptionKWh").value(1.0))
                .andExpect(jsonPath("$[25].startsAt").value("2026-10-26T00:00:00+01:00"))
                .andExpect(jsonPath("$[25].supplyCount").value(1))
                .andExpect(jsonPath("$[25].selfConsumptionKWh").value(0.5));
    }

    // --- Query cost ---

    @Test
    @DisplayName("CEM-002 AC9 the histories of every supply of the community are read once per request")
    void theHistoriesAreReadOncePerRequest() throws Exception {
        for (int i = 0; i < 3; i++) {
            Supply supply = supply();
            outPeriods.disable(supply, EXIT.plusDays(i));
            writeHours(supply, LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31), 1f, 0.5f, 0.25f);
        }
        String token = loginUser(member);

        assertEquals(1, historyReads(() -> request("/energy-metrics", JULY, AUGUST, token)));
        assertEquals(1, historyReads(() -> mockMvc.perform(get(BASE + "/energy-metrics", community.getId())
                .queryParam("period", "LATEST_PUBLISHED_MONTH")
                .header(HttpHeaders.AUTHORIZATION, token))));
        assertEquals(1, historyReads(() -> mockMvc.perform(get(BASE + "/energy-metrics", community.getId())
                .header(HttpHeaders.AUTHORIZATION, token))));
        assertEquals(1, historyReads(() -> request("/energy-series/monthly", JULY, AUGUST, token)));
        assertEquals(1, historyReads(() -> request("/energy-series/daily", JULY, AUGUST, token)));
        assertEquals(1, historyReads(() -> request("/energy-series/hourly", "2026-07-14T00:00:00+02:00",
                "2026-07-17T00:00:00+02:00", token)));
    }

    // --- Helpers ---

    /**
     * A, never out; B, out since 15 July with an anomaly in every hour after it; and C, a legacy disabled supply with
     * an anomaly in every hour. All three with a record at every hour from June to November.
     */
    private void givenABAndC() {
        Supply a = supply();
        Supply b = supply();
        Supply c = outPeriods.legacyDisabledSupply(community);
        outPeriods.disable(b, EXIT);
        writeHours(a, FIRST_DAY, LAST_DAY, 1f, 0.5f, 0.25f);
        writeHours(b, FIRST_DAY, EXIT.minusDays(1), 1f, 0.5f, 0.25f);
        writeHours(b, EXIT, LAST_DAY, 100f, 50f, 25f);
        writeHours(c, FIRST_DAY, LAST_DAY, 100f, 50f, 25f);
    }

    /**
     * An enabled supply of the community, owned by a user who is not a member of it: CEM-002 does not look at the
     * owner.
     */
    private Supply supply() {
        return outPeriods.supply(community);
    }

    private Supply ownedSupply(User owner) {
        return createSupplyRepository.create(SupplyMother.random().build(), UserId.of(owner.getId()),
                community.getId());
    }

    /**
     * A record at every hour of the local days from {@code first} to {@code last}, both included.
     */
    private void writeHours(Supply supply, LocalDate first, LocalDate last, float gridKWh, float selfKWh,
                            float surplusKWh) {
        writtenCups.add(supply.getCode());
        influxFixture.writeAt(supply.getCode(), hoursOf(first, last), gridKWh, selfKWh, surplusKWh);
    }

    private static List<Instant> hoursOf(LocalDate first, LocalDate last) {
        Instant end = last.plusDays(1).atStartOfDay(ZONE).toInstant();
        return Stream.iterate(first.atStartOfDay(ZONE).toInstant(), hour -> hour.isBefore(end),
                hour -> hour.plus(Duration.ofHours(1))).toList();
    }

    private ResultActions metrics(String startDate, String endDate) throws Exception {
        return request("/energy-metrics", startDate, endDate, loginUser(member));
    }

    private ResultActions latestMetrics() throws Exception {
        return mockMvc.perform(get(BASE + "/energy-metrics", community.getId())
                .queryParam("period", "LATEST_PUBLISHED_MONTH")
                .header(HttpHeaders.AUTHORIZATION, loginUser(member)));
    }

    private ResultActions monthly(String startDate, String endDate) throws Exception {
        return request("/energy-series/monthly", startDate, endDate, loginUser(member));
    }

    private ResultActions daily(String startDate, String endDate) throws Exception {
        return request("/energy-series/daily", startDate, endDate, loginUser(member));
    }

    private ResultActions hourly(String startDate, String endDate) throws Exception {
        return request("/energy-series/hourly", startDate, endDate, loginUser(member));
    }

    private ResultActions request(String path, String startDate, String endDate, String token) throws Exception {
        return mockMvc.perform(get(BASE + path, community.getId())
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
