package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.CreateMembershipRepository;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyRepository;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ResponseContractAssertions.assertMatchesContract;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The status actions of a supply, disabling and enabling it, end to end: the rules on their effective date and on the
 * supply's status, what they record, and who may call them.
 */
@Transactional
class SupplyStatusControllerTest extends BaseControllerTest {

    private static final String PATH = "/api/v1/supplies/%s/%s";
    /** 11:00 in Madrid on 2026-12-01. */
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);
    private static final LocalDate JULY_1 = LocalDate.of(2026, 7, 1);
    private static final LocalDate SEPTEMBER_1 = LocalDate.of(2026, 9, 1);

    @Autowired
    private CreateCommunityRepository createCommunityRepository;
    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateMembershipRepository createMembershipRepository;
    @Autowired
    private CreateSupplyRepository createSupplyRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EntityManager entityManager;

    private Community community;
    private User admin;
    private String adminToken;

    @BeforeEach
    void givenACommunityWithAnAdmin() throws Exception {
        travelTo(NOW);
        community = createCommunityRepository.create(CommunityMother.random().build());
        admin = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        adminToken = loginUser(admin);
    }

    @Test
    @DisplayName("SUP-013 AC1 disabling an enabled supply answers it disabled, and records the change with its "
            + "status, effective date, author and timestamp")
    void disablingAnEnabledSupplyRecordsTheChange() throws Exception {
        Supply supply = supplyOf(community, true);

        String body = change(supply, "disable", JULY_1, adminToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(supply.getId().toString()))
                .andExpect(jsonPath("$.enabled").value(false))
                .andReturn().getResponse().getContentAsString();

        assertMatchesContract(mockMvc, objectMapper, "SupplyResponse", body);
        assertThat(enabled(supply)).isFalse();
        List<Map<String, Object>> changes = changesOf(supply);
        assertThat(changes).hasSize(1);
        assertChange(changes.get(0), false, JULY_1);
    }

    @Test
    @DisplayName("SUP-013 AC2 enabling a disabled supply records a second change, after the first")
    void enablingADisabledSupplyRecordsASecondChange() throws Exception {
        Supply supply = supplyOf(community, true);
        change(supply, "disable", JULY_1, adminToken).andExpect(status().isOk());

        change(supply, "enable", SEPTEMBER_1, adminToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));

        assertThat(enabled(supply)).isTrue();
        List<Map<String, Object>> changes = changesOf(supply);
        assertThat(changes).hasSize(2);
        assertChange(changes.get(0), false, JULY_1);
        assertChange(changes.get(1), true, SEPTEMBER_1);
    }

    @Test
    @DisplayName("SUP-013 AC3 disabling a disabled supply is refused with 409 SUPPLY_ALREADY_DISABLED whatever the "
            + "date, a future one included, and nothing is recorded or changed")
    void disablingADisabledSupplyIsRefused() throws Exception {
        Supply supply = supplyOf(community, true);
        change(supply, "disable", JULY_1, adminToken).andExpect(status().isOk());

        for (LocalDate date : List.of(SEPTEMBER_1, LocalDate.of(2026, 6, 1), TODAY.plusDays(1))) {
            JsonNode refusal = refusal(change(supply, "disable", date, adminToken), 409);
            assertThat(refusal.at("/errors/0/code").asText()).isEqualTo("SUPPLY_ALREADY_DISABLED");
        }

        assertThat(enabled(supply)).isFalse();
        assertThat(changesOf(supply)).hasSize(1);
    }

    @Test
    @DisplayName("SUP-013 AC3 enabling an enabled supply is refused with 409 SUPPLY_ALREADY_ENABLED, and nothing is "
            + "recorded or changed")
    void enablingAnEnabledSupplyIsRefused() throws Exception {
        Supply supply = supplyOf(community, true);

        JsonNode refusal = refusal(change(supply, "enable", JULY_1, adminToken), 409);

        assertThat(refusal.at("/errors/0/code").asText()).isEqualTo("SUPPLY_ALREADY_ENABLED");
        assertThat(enabled(supply)).isTrue();
        assertThat(changesOf(supply)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"disable", "enable"})
    @DisplayName("SUP-014 AC4 a request without a body, or without an effective date, is answered 400, and nothing "
            + "changes")
    void aRequestWithoutADateIsRefused(String action) throws Exception {
        Supply supply = supplyOf(community, action.equals("disable"));

        mockMvc.perform(post(String.format(PATH, supply.getId(), action))
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(String.format(PATH, supply.getId(), action))
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        assertThat(enabled(supply)).isEqualTo(action.equals("disable"));
        assertThat(changesOf(supply)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"disable", "enable"})
    @DisplayName("SUP-014 AC5 a date after today is refused with 400 SUPPLY_STATUS_DATE_IN_FUTURE, and nothing "
            + "changes")
    void aDateAfterTodayIsRefused(String action) throws Exception {
        Supply supply = supplyOf(community, action.equals("disable"));

        JsonNode refusal = refusal(change(supply, action, TODAY.plusDays(1), adminToken), 400);

        assertThat(refusal.at("/errors/0/code").asText()).isEqualTo("SUPPLY_STATUS_DATE_IN_FUTURE");
        assertThat(enabled(supply)).isEqualTo(action.equals("disable"));
        assertThat(changesOf(supply)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"disable", "enable"})
    @DisplayName("SUP-014 AC5 today is the community's today: at 23:30 UTC on 2026-11-30 it is already 2026-12-01 "
            + "in Madrid, so 2026-12-01 is accepted and 2026-12-02 is refused")
    void todayIsTheCommunitysToday(String action) throws Exception {
        travelTo(Instant.parse("2026-11-30T23:30:00Z"));
        String token = loginUser(admin);
        Supply refused = supplyOf(community, action.equals("disable"));
        Supply accepted = supplyOf(community, action.equals("disable"));

        JsonNode refusal = refusal(change(refused, action, LocalDate.of(2026, 12, 2), token), 400);
        change(accepted, action, LocalDate.of(2026, 12, 1), token).andExpect(status().isOk());

        assertThat(refusal.at("/errors/0/code").asText()).isEqualTo("SUPPLY_STATUS_DATE_IN_FUTURE");
        assertThat(changesOf(refused)).isEmpty();
        assertThat(changesOf(accepted)).hasSize(1);
    }

    @Test
    @DisplayName("SUP-014 AC6 a date before the supply's last change is refused with 409 "
            + "SUPPLY_STATUS_DATE_BEFORE_PREVIOUS, and nothing changes")
    void aDateBeforeTheLastChangeIsRefused() throws Exception {
        Supply supply = supplyOf(community, true);
        change(supply, "disable", JULY_1, adminToken).andExpect(status().isOk());

        JsonNode refusal = refusal(change(supply, "enable", JULY_1.minusDays(1), adminToken), 409);

        assertThat(refusal.at("/errors/0/code").asText()).isEqualTo("SUPPLY_STATUS_DATE_BEFORE_PREVIOUS");
        assertThat(enabled(supply)).isFalse();
        assertThat(changesOf(supply)).hasSize(1);
    }

    @Test
    @DisplayName("SUP-014 AC6 only the changes of the same supply count: a later change of another supply does not "
            + "refuse an earlier date")
    void onlyTheChangesOfTheSameSupplyCount() throws Exception {
        Supply other = supplyOf(community, true);
        change(other, "disable", SEPTEMBER_1, adminToken).andExpect(status().isOk());
        Supply supply = supplyOf(community, true);
        change(supply, "disable", JULY_1, adminToken).andExpect(status().isOk());

        change(supply, "enable", JULY_1.plusDays(1), adminToken).andExpect(status().isOk());

        assertThat(changesOf(supply)).hasSize(2);
    }

    @Test
    @DisplayName("SUP-014 AC6b a mistaken disable is undone with an enable of the same date: both changes are "
            + "recorded in the order they were made, and the supply is enabled")
    void aSameDayUndoIsRecordedInOrder() throws Exception {
        Supply supply = supplyOf(community, true);
        change(supply, "disable", TODAY, adminToken).andExpect(status().isOk());

        change(supply, "enable", TODAY, adminToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));

        List<Map<String, Object>> changes = changesOf(supply);
        assertThat(changes).hasSize(2);
        assertChange(changes.get(0), false, TODAY);
        assertChange(changes.get(1), true, TODAY);
    }

    @Test
    @DisplayName("SUP-016 AC10 a supply disabled before status changes were recorded is enabled with a past date, "
            + "then disabled with a later one")
    void aLegacyDisabledSupplyGetsAHistory() throws Exception {
        Supply supply = supplyOf(community, false);
        assertThat(changesOf(supply)).isEmpty();

        change(supply, "enable", LocalDate.of(2024, 1, 1), adminToken).andExpect(status().isOk());
        change(supply, "disable", JULY_1, adminToken).andExpect(status().isOk());

        assertThat(enabled(supply)).isFalse();
        List<Map<String, Object>> changes = changesOf(supply);
        assertThat(changes).hasSize(2);
        assertChange(changes.get(0), true, LocalDate.of(2024, 1, 1));
        assertChange(changes.get(1), false, JULY_1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"disable", "enable"})
    @DisplayName("SUP-013 AC13 the supply's owner, who is not an admin, is refused with 403, and nothing changes")
    void theOwnerIsForbidden(String action) throws Exception {
        User owner = memberOf(community, CommunityRole.COMMUNITY_MEMBER);
        Supply supply = supplyOf(owner, community, action.equals("disable"));

        change(supply, action, TODAY, loginUser(owner)).andExpect(status().isForbidden());

        assertNothingChanged(supply, action);
    }

    @ParameterizedTest
    @ValueSource(strings = {"disable", "enable"})
    @DisplayName("SUP-013 AC13 a plain member who does not own the supply, an admin of another community and a "
            + "platform admin are answered 404, and nothing changes")
    void whoeverCannotSeeTheSupplyIsAnsweredNotFound(String action) throws Exception {
        Supply supply = supplyOf(community, action.equals("disable"));
        Community other = createCommunityRepository.create(CommunityMother.random().build());

        for (String token : List.of(loginUser(memberOf(community, CommunityRole.COMMUNITY_MEMBER)),
                loginAsCommunityAdmin(other.getId()), loginAsDefaultPlatformAdmin())) {
            change(supply, action, TODAY, token).andExpect(status().isNotFound());
        }

        assertNothingChanged(supply, action);
    }

    @ParameterizedTest
    @ValueSource(strings = {"disable", "enable"})
    @DisplayName("SUP-013 AC13 a request without a token is answered 401, and nothing changes")
    void aRequestWithoutATokenIsUnauthorized(String action) throws Exception {
        Supply supply = supplyOf(community, action.equals("disable"));

        mockMvc.perform(post(String.format(PATH, supply.getId(), action))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(TODAY)))
                .andExpect(status().isUnauthorized());

        assertNothingChanged(supply, action);
    }

    private User memberOf(Community community, CommunityRole role) {
        User user = UserMother.randomUser();
        user.enable();
        createUserRepository.create(user);
        createMembershipRepository.create(community.getId(), user.getId(), role);
        return user;
    }

    private Supply supplyOf(Community community, boolean enabled) {
        return supplyOf(memberOf(community, CommunityRole.COMMUNITY_MEMBER), community, enabled);
    }

    private Supply supplyOf(User owner, Community community, boolean enabled) {
        return createSupplyRepository.create(SupplyMother.random(owner).withEnabled(enabled).build(),
                UserId.of(owner.getId()), community.getId());
    }

    private ResultActions change(Supply supply, String action, LocalDate effectiveDate, String token)
            throws Exception {
        return mockMvc.perform(post(String.format(PATH, supply.getId(), action))
                .header(HttpHeaders.AUTHORIZATION, token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(effectiveDate)));
    }

    private String body(LocalDate effectiveDate) throws Exception {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("effectiveDate", effectiveDate.toString());
        return objectMapper.writeValueAsString(body);
    }

    /**
     * The refusal's body without the fields that differ between any two responses.
     */
    private JsonNode refusal(ResultActions result, int status) throws Exception {
        String content = result.andExpect(status().is(status)).andReturn().getResponse().getContentAsString();
        ObjectNode body = (ObjectNode) objectMapper.readTree(content);
        assertThat(body.get("status").asInt()).isEqualTo(status);
        assertThat(body.get("message").asText()).isNotEmpty();
        body.remove("timestamp");
        body.remove("traceId");
        return body;
    }

    private void assertChange(Map<String, Object> change, boolean enabled, LocalDate effectiveDate) {
        assertThat(change.get("enabled")).isEqualTo(enabled);
        assertThat(change.get("effective_date")).isEqualTo(Date.valueOf(effectiveDate));
        assertThat(change.get("changed_by")).isEqualTo(admin.getId());
        assertThat(((Timestamp) change.get("changed_at")).toInstant()).isEqualTo(clock.instant());
    }

    private void assertNothingChanged(Supply supply, String action) {
        assertThat(enabled(supply)).isEqualTo(action.equals("disable"));
        assertThat(changesOf(supply)).isEmpty();
    }

    private boolean enabled(Supply supply) {
        entityManager.flush();
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("SELECT enabled FROM supplies WHERE id = ?",
                Boolean.class, supply.getId()));
    }

    /**
     * The test's transaction is the request's, so the changes the request wrote are flushed before they are read. In
     * the order they were recorded.
     */
    private List<Map<String, Object>> changesOf(Supply supply) {
        entityManager.flush();
        return jdbcTemplate.queryForList("SELECT * FROM supply_status_changes WHERE supply_id = ? "
                + "ORDER BY recorded_sequence", supply.getId());
    }
}
