package org.lucoenergia.conluz.infrastructure.admin.supply.consumption;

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
import org.lucoenergia.conluz.infrastructure.admin.community.CommunityMembershipJpaRepository;
import org.lucoenergia.conluz.infrastructure.admin.community.MembershipStateTestSupport;
import org.lucoenergia.conluz.infrastructure.admin.supply.status.SupplyOutPeriodTestFixture;
import org.lucoenergia.conluz.infrastructure.datadis.DatadisConsumptionInfluxFixture;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ResponseContractAssertions.assertMatchesContract;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A member who left the community: their membership is suspended and their supply B is out of the community since
 * 15 July 2026 (ADR-0009 §3). The community admin keeps reading B's figures, cut to the time B was in the community
 * (SUP-003, SEM-005); B's owner is answered as someone with no membership.
 *
 * <p>Every hour of B from 1 June to 30 November holds a record: 1 kWh from the grid, 0.5 kWh self-consumed and 0.25 kWh
 * of surplus before its exit, a hundred times as much after it. A, always in the community, has the same records as B
 * before its exit. The clock is fixed at 2026-12-01 and the zone is Europe/Madrid.
 */
@Transactional
class DisabledSupplyCommunityAdminReadControllerTest extends BaseControllerTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Madrid");
    private static final double TOLERANCE = 1e-6;
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final LocalDate EXIT = LocalDate.of(2026, 7, 15);
    private static final LocalDate FIRST_DAY = LocalDate.of(2026, 6, 1);
    private static final LocalDate LAST_DAY = LocalDate.of(2026, 11, 30);
    private static final String JULY = "2026-07-01T00:00:00+02:00";
    private static final String AUGUST = "2026-08-01T00:00:00+02:00";
    /**
     * B's hours in the community in 2026: the 44 days from 1 June to 14 July.
     */
    private static final int ACTIVE_HOURS_OF_2026 = 44 * 24;

    @Autowired
    private SupplyOutPeriodTestFixture outPeriods;
    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateMembershipRepository createMembershipRepository;
    @Autowired
    private CreateSupplyRepository createSupplyRepository;
    @Autowired
    private CommunityMembershipJpaRepository communityMembershipJpaRepository;
    @Autowired
    private DatadisConsumptionInfluxFixture influxFixture;
    @Autowired
    private ObjectMapper objectMapper;

    private final List<String> writtenCups = new ArrayList<>();
    private String adminToken;
    private String ownerToken;
    private Supply a;
    private Supply b;

    @BeforeEach
    void givenAMemberWhoLeftWithB() throws Exception {
        travelTo(NOW);
        Community community = outPeriods.community();
        User admin = userWithMembership(community, CommunityRole.COMMUNITY_ADMIN);
        User owner = userWithMembership(community, CommunityRole.COMMUNITY_MEMBER);
        adminToken = loginUser(admin);
        ownerToken = loginUser(owner);
        a = createSupplyRepository.create(SupplyMother.random().build(), UserId.of(admin.getId()), community.getId());
        b = createSupplyRepository.create(SupplyMother.random().build(), UserId.of(owner.getId()), community.getId());
        outPeriods.disable(b, EXIT);
        MembershipStateTestSupport.markDisabled(communityMembershipJpaRepository, owner.getId(), community.getId());
        writtenCups.add(a.getCode());
        writtenCups.add(b.getCode());
        writeHours(a, FIRST_DAY, EXIT.minusDays(1), 1f, 0.5f, 0.25f);
        writeHours(b, FIRST_DAY, EXIT.minusDays(1), 1f, 0.5f, 0.25f);
        writeHours(b, EXIT, LAST_DAY, 100f, 50f, 25f);
    }

    @AfterEach
    void clearWrittenSeries() {
        for (String cups : writtenCups) {
            influxFixture.clear(cups);
            influxFixture.clearYearlyAggregates(cups);
        }
    }

    @Test
    @DisplayName("SUP-003 SEM-005 the community admin reads a disabled supply's July metrics, cut to its hours "
            + "before the exit")
    void theAdminReadsTheMetricsOfADisabledSupply() throws Exception {
        String body = read(adminToken, "energy-metrics", JULY, AUGUST)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coverage.expectedHours").value(336))
                .andExpect(jsonPath("$.coverage.hoursWithData").value(336))
                .andExpect(jsonPath("$.energy.selfConsumptionKWh").value(closeTo(168.0, TOLERANCE)))
                .andReturn().getResponse().getContentAsString();
        assertMatchesContract(mockMvc, objectMapper, "SupplyEnergyMetricsResponse", body);
    }

    @Test
    @DisplayName("SUP-003 SEM-005 the community admin reads a disabled supply's hourly, daily and monthly series, "
            + "with the hours after the exit as gaps")
    void theAdminReadsTheSeriesOfADisabledSupply() throws Exception {
        read(adminToken, "consumption/hourly", "2026-07-14T23:00:00+02:00", "2026-07-15T01:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].selfConsumptionKWh").value(0.5))
                .andExpect(jsonPath("$[1].selfConsumptionKWh").value(0.0));
        read(adminToken, "consumption/daily", "2026-07-14T00:00:00+02:00", "2026-07-16T00:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].selfConsumptionKWh").value(12.0))
                .andExpect(jsonPath("$[1].selfConsumptionKWh").value(0.0));
        read(adminToken, "consumption/monthly", JULY, "2026-09-01T00:00:00+02:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].selfConsumptionKWh").value(168.0));
    }

    /**
     * The stored yearly points are written apart from the hourly records, with figures no record adds up to, so that
     * a point returned as stored is told apart from one summed again.
     */
    @Test
    @DisplayName("SUP-003 SEM-005 the yearly series of a disabled supply keeps a year it spent in the community, sums "
            + "again a year it left during, from its records before the exit, and leaves out a year it spent out")
    void theYearlySeriesOfADisabledSupplyIsCutToItsYearsInTheCommunity() throws Exception {
        influxFixture.writeYearlyAggregate(b.getCode(), 2025, ZONE, 1000, 500, 250);
        influxFixture.writeYearlyAggregate(b.getCode(), 2026, ZONE, 99999, 99999, 99999);
        influxFixture.writeYearlyAggregate(b.getCode(), 2027, ZONE, 77777, 77777, 77777);

        read(adminToken, "consumption/yearly", "2025-01-01T00:00:00+01:00", "2027-01-01T00:00:00+01:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].date").value("2025/01/01"))
                .andExpect(jsonPath("$[0].consumptionKWh").value(1000.0))
                .andExpect(jsonPath("$[0].selfConsumptionEnergyKWh").value(500.0))
                .andExpect(jsonPath("$[0].surplusEnergyKWh").value(250.0))
                .andExpect(jsonPath("$[1].date").value("2026/01/01"))
                .andExpect(jsonPath("$[1].consumptionKWh").value(ACTIVE_HOURS_OF_2026 * 1.0))
                .andExpect(jsonPath("$[1].selfConsumptionEnergyKWh").value(ACTIVE_HOURS_OF_2026 * 0.5))
                .andExpect(jsonPath("$[1].surplusEnergyKWh").value(ACTIVE_HOURS_OF_2026 * 0.25))
                .andExpect(jsonPath("$[1].obtainMethod").value("Real"));
    }

    @Test
    @DisplayName("SEM-005 the yearly series of a supply always in its community is the stored points, unchanged")
    void theYearlySeriesOfASupplyAlwaysInItsCommunityIsTheStoredPoints() throws Exception {
        influxFixture.writeYearlyAggregate(a.getCode(), 2025, ZONE, 1000, 500, 250);
        influxFixture.writeYearlyAggregate(a.getCode(), 2026, ZONE, 4242, 2121, 1060.5);

        mockMvc.perform(get("/api/v1/supplies/{supplyId}/consumption/yearly", a.getId())
                        .queryParam("startDate", "2025-01-01T00:00:00+01:00")
                        .queryParam("endDate", "2026-01-01T00:00:00+01:00")
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].consumptionKWh").value(1000.0))
                .andExpect(jsonPath("$[1].consumptionKWh").value(4242.0))
                .andExpect(jsonPath("$[1].selfConsumptionEnergyKWh").value(2121.0))
                .andExpect(jsonPath("$[1].surplusEnergyKWh").value(1060.5));
    }

    @Test
    @DisplayName("SUP-003 the community admin exports a disabled supply's stored records, after the exit too, as "
            + "ADR-0007 keeps exports of stored records unclipped")
    void theAdminExportsADisabledSupplysStoredRecords() throws Exception {
        String csv = new String(mockMvc.perform(get("/api/v1/supplies/{supplyId}/consumption/datadis/hourly/csv",
                                b.getId())
                        .queryParam("month", "2026-08")
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(csv).contains(b.getCode() + ";2026/08/01;");

        mockMvc.perform(get("/api/v1/supplies/{supplyId}/consumption/datadis/hourly/months", b.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.month == '2026-08')]").exists())
                .andExpect(jsonPath("$[?(@.month == '2026-06')]").exists());
    }

    @Test
    @DisplayName("SUP-003 the owner of a disabled supply, whose membership is suspended, is answered 404 on every read")
    void theSuspendedOwnerIsAnsweredNotFound() throws Exception {
        for (Map.Entry<String, String[]> read : Map.of(
                "energy-metrics", new String[]{JULY, AUGUST},
                "consumption/hourly", new String[]{JULY, "2026-07-02T00:00:00+02:00"},
                "consumption/daily", new String[]{JULY, AUGUST},
                "consumption/monthly", new String[]{JULY, AUGUST},
                "consumption/yearly", new String[]{"2026-01-01T00:00:00+01:00", "2026-01-01T00:00:00+01:00"}
        ).entrySet()) {
            read(ownerToken, read.getKey(), read.getValue()[0], read.getValue()[1])
                    .andExpect(status().isNotFound());
        }
        mockMvc.perform(get("/api/v1/supplies/{supplyId}/consumption/datadis/hourly/csv", b.getId())
                        .queryParam("month", "2026-06")
                        .header(HttpHeaders.AUTHORIZATION, ownerToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/supplies/{supplyId}/consumption/datadis/hourly/months", b.getId())
                        .header(HttpHeaders.AUTHORIZATION, ownerToken))
                .andExpect(status().isNotFound());
    }

    private User userWithMembership(Community community, CommunityRole role) {
        User user = UserMother.randomUser();
        user.enable();
        // The created user's password is encoded; the instance passed in keeps the raw one to log in with.
        createUserRepository.create(user);
        createMembershipRepository.create(community.getId(), user.getId(), role);
        return user;
    }

    /**
     * A record at every hour of the local days from {@code first} to {@code last}, both included.
     */
    private void writeHours(Supply supply, LocalDate first, LocalDate last, float gridKWh, float selfKWh,
                            float surplusKWh) {
        Instant end = last.plusDays(1).atStartOfDay(ZONE).toInstant();
        List<Instant> hours = Stream.iterate(first.atStartOfDay(ZONE).toInstant(), hour -> hour.isBefore(end),
                hour -> hour.plus(Duration.ofHours(1))).toList();
        influxFixture.writeAt(supply.getCode(), hours, gridKWh, selfKWh, surplusKWh);
    }

    private ResultActions read(String token, String path, String startDate, String endDate) throws Exception {
        return mockMvc.perform(get("/api/v1/supplies/{supplyId}/" + path, b.getId())
                .queryParam("startDate", startDate)
                .queryParam("endDate", endDate)
                .header(HttpHeaders.AUTHORIZATION, token));
    }
}
