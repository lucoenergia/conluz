package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
 * The correction of the date of a supply's last status change, end to end: which change it corrects, the rules on
 * the new date, what it records, and who may call it.
 */
@Transactional
class CorrectSupplyStatusDateControllerTest extends BaseControllerTest {

    private static final String PATH = "/api/v1/supplies/%s/%s";
    private static final String CORRECT = "status-date/correct";
    /** 11:00 in Madrid on 2026-12-01. */
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);
    private static final LocalDate JULY_1 = LocalDate.of(2026, 7, 1);
    private static final LocalDate AUGUST_15 = LocalDate.of(2026, 8, 15);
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
    private User otherAdmin;
    private String otherAdminToken;

    @BeforeEach
    void givenACommunityWithTwoAdmins() throws Exception {
        travelTo(NOW);
        community = createCommunityRepository.create(CommunityMother.random().build());
        admin = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        adminToken = loginUser(admin);
        otherAdmin = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        otherAdminToken = loginUser(otherAdmin);
    }

    @Test
    @DisplayName("SUP-015 AC7 the last change's date is corrected, the correction is recorded with the previous "
            + "and the new date, its author and timestamp, and the change keeps its original author")
    void theLastChangesDateIsCorrectedAndRecorded() throws Exception {
        Supply supply = disabledThenEnabled();

        String body = correct(supply, AUGUST_15, otherAdminToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(supply.getId().toString()))
                .andExpect(jsonPath("$.enabled").value(true))
                .andReturn().getResponse().getContentAsString();

        assertMatchesContract(mockMvc, objectMapper, "SupplyResponse", body);
        List<Map<String, Object>> changes = changesOf(supply);
        assertThat(dates(changes)).containsExactly(Date.valueOf(JULY_1), Date.valueOf(AUGUST_15));
        assertThat(changes.get(1).get("changed_by")).isEqualTo(admin.getId());
        List<Map<String, Object>> corrections = correctionsOf(supply);
        assertThat(corrections).hasSize(1);
        Map<String, Object> correction = corrections.get(0);
        assertThat(correction.get("status_change_id")).isEqualTo(changes.get(1).get("id"));
        assertThat(correction.get("previous_effective_date")).isEqualTo(Date.valueOf(SEPTEMBER_1));
        assertThat(correction.get("new_effective_date")).isEqualTo(Date.valueOf(AUGUST_15));
        assertThat(correction.get("corrected_by")).isEqualTo(otherAdmin.getId());
        assertThat(((Timestamp) correction.get("corrected_at")).toInstant()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("SUP-015 only the last change is corrected, chosen by date and then by the order the changes were "
            + "recorded, and it is bounded by the change before it, which shares its date")
    void onlyTheLastChangeIsCorrectedAmongChangesWithTheSameDate() throws Exception {
        Supply supply = supplyOf(community, true);
        change(supply, "disable", JULY_1).andExpect(status().isOk());
        change(supply, "enable", SEPTEMBER_1).andExpect(status().isOk());
        change(supply, "disable", SEPTEMBER_1).andExpect(status().isOk());

        JsonNode refusal = refusal(correct(supply, SEPTEMBER_1.minusDays(1), adminToken), 409);
        correct(supply, LocalDate.of(2026, 10, 1), adminToken).andExpect(status().isOk());

        assertThat(refusal.at("/errors/0/code").asText()).isEqualTo("SUPPLY_STATUS_DATE_BEFORE_PREVIOUS");
        assertThat(dates(changesOf(supply))).containsExactly(Date.valueOf(JULY_1), Date.valueOf(SEPTEMBER_1),
                Date.valueOf(LocalDate.of(2026, 10, 1)));
        assertThat(correctionsOf(supply)).hasSize(1);
    }

    @Test
    @DisplayName("SUP-015 AC8 a date before the change before the last one is refused with 409 "
            + "SUPPLY_STATUS_DATE_BEFORE_PREVIOUS, and nothing changes")
    void aDateBeforeTheChangeBeforeTheLastIsRefused() throws Exception {
        Supply supply = disabledThenEnabled();

        JsonNode refusal = refusal(correct(supply, JULY_1.minusDays(1), adminToken), 409);

        assertThat(refusal.at("/errors/0/code").asText()).isEqualTo("SUPPLY_STATUS_DATE_BEFORE_PREVIOUS");
        assertNothingCorrected(supply);
    }

    @Test
    @DisplayName("SUP-015 AC8 a date after today is refused with 400 SUPPLY_STATUS_DATE_IN_FUTURE, and nothing "
            + "changes")
    void aDateAfterTodayIsRefused() throws Exception {
        Supply supply = disabledThenEnabled();

        JsonNode refusal = refusal(correct(supply, TODAY.plusDays(1), adminToken), 400);

        assertThat(refusal.at("/errors/0/code").asText()).isEqualTo("SUPPLY_STATUS_DATE_IN_FUTURE");
        assertNothingCorrected(supply);
    }

    @Test
    @DisplayName("SUP-015 AC8 a date equal to the change before the last one is accepted, applied and recorded")
    void aDateEqualToTheChangeBeforeTheLastIsAccepted() throws Exception {
        Supply supply = disabledThenEnabled();

        correct(supply, JULY_1, adminToken).andExpect(status().isOk());

        assertThat(dates(changesOf(supply))).containsExactly(Date.valueOf(JULY_1), Date.valueOf(JULY_1));
        List<Map<String, Object>> corrections = correctionsOf(supply);
        assertThat(corrections).hasSize(1);
        assertThat(corrections.get(0).get("previous_effective_date")).isEqualTo(Date.valueOf(SEPTEMBER_1));
        assertThat(corrections.get(0).get("new_effective_date")).isEqualTo(Date.valueOf(JULY_1));
    }

    @Test
    @DisplayName("SUP-015 a date equal to the last change's current date changes nothing: the supply is answered, "
            + "and no correction is recorded")
    void aDateEqualToTheLastChangesDateIsANoOp() throws Exception {
        Supply supply = disabledThenEnabled();

        correct(supply, SEPTEMBER_1, adminToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(supply.getId().toString()));

        assertNothingCorrected(supply);
    }

    @Test
    @DisplayName("SUP-015 AC9 a supply with no recorded change is refused with 409 SUPPLY_STATUS_CHANGE_NOT_FOUND, "
            + "whether it is enabled or a legacy disabled supply")
    void aSupplyWithoutChangesIsRefused() throws Exception {
        for (boolean enabled : List.of(true, false)) {
            Supply supply = supplyOf(community, enabled);

            JsonNode refusal = refusal(correct(supply, JULY_1, adminToken), 409);

            assertThat(refusal.at("/errors/0/code").asText()).isEqualTo("SUPPLY_STATUS_CHANGE_NOT_FOUND");
            assertThat(changesOf(supply)).isEmpty();
            assertThat(correctionsOf(supply)).isEmpty();
        }
    }

    @Test
    @DisplayName("SUP-015 AC5 today is the community's today: at 23:30 UTC on 2026-11-30 it is already 2026-12-01 "
            + "in Madrid, so a correction to 2026-12-01 is accepted and one to 2026-12-02 is refused")
    void todayIsTheCommunitysToday() throws Exception {
        Supply supply = disabledThenEnabled();
        travelTo(Instant.parse("2026-11-30T23:30:00Z"));
        String token = loginUser(admin);

        JsonNode refusal = refusal(correct(supply, LocalDate.of(2026, 12, 2), token), 400);
        correct(supply, LocalDate.of(2026, 12, 1), token).andExpect(status().isOk());

        assertThat(refusal.at("/errors/0/code").asText()).isEqualTo("SUPPLY_STATUS_DATE_IN_FUTURE");
        assertThat(dates(changesOf(supply))).containsExactly(Date.valueOf(JULY_1),
                Date.valueOf(LocalDate.of(2026, 12, 1)));
    }

    @Test
    @DisplayName("SUP-014 AC4 a correction without an effective date is answered 400, and nothing changes")
    void aCorrectionWithoutADateIsRefused() throws Exception {
        Supply supply = disabledThenEnabled();

        mockMvc.perform(post(String.format(PATH, supply.getId(), CORRECT))
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        assertNothingCorrected(supply);
    }

    @Test
    @DisplayName("SUP-015 AC13 the supply's owner, who is not an admin, is refused with 403, and nothing changes")
    void theOwnerIsForbidden() throws Exception {
        User owner = memberOf(community, CommunityRole.COMMUNITY_MEMBER);
        Supply supply = supplyOf(owner, community, true);
        change(supply, "disable", JULY_1).andExpect(status().isOk());

        correct(supply, JULY_1.plusDays(1), loginUser(owner)).andExpect(status().isForbidden());

        assertThat(dates(changesOf(supply))).containsExactly(Date.valueOf(JULY_1));
        assertThat(correctionsOf(supply)).isEmpty();
    }

    @Test
    @DisplayName("SUP-015 AC13 a plain member who does not own the supply, an admin of another community and a "
            + "platform admin are answered 404, and nothing changes")
    void whoeverCannotSeeTheSupplyIsAnsweredNotFound() throws Exception {
        Supply supply = supplyOf(community, true);
        change(supply, "disable", JULY_1).andExpect(status().isOk());
        Community other = createCommunityRepository.create(CommunityMother.random().build());

        for (String token : List.of(loginUser(memberOf(community, CommunityRole.COMMUNITY_MEMBER)),
                loginAsCommunityAdmin(other.getId()), loginAsDefaultPlatformAdmin())) {
            correct(supply, JULY_1.plusDays(1), token).andExpect(status().isNotFound());
        }

        assertThat(dates(changesOf(supply))).containsExactly(Date.valueOf(JULY_1));
        assertThat(correctionsOf(supply)).isEmpty();
    }

    @Test
    @DisplayName("SUP-015 AC13 a request without a token is answered 401, and nothing changes")
    void aRequestWithoutATokenIsUnauthorized() throws Exception {
        Supply supply = supplyOf(community, true);
        change(supply, "disable", JULY_1).andExpect(status().isOk());

        mockMvc.perform(post(String.format(PATH, supply.getId(), CORRECT))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(JULY_1.plusDays(1))))
                .andExpect(status().isUnauthorized());

        assertThat(correctionsOf(supply)).isEmpty();
    }

    /**
     * A supply disabled on 2026-07-01 and enabled on 2026-09-01, both by {@link #admin}.
     */
    private Supply disabledThenEnabled() throws Exception {
        Supply supply = supplyOf(community, true);
        change(supply, "disable", JULY_1).andExpect(status().isOk());
        change(supply, "enable", SEPTEMBER_1).andExpect(status().isOk());
        return supply;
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

    private ResultActions change(Supply supply, String action, LocalDate effectiveDate) throws Exception {
        return mockMvc.perform(post(String.format(PATH, supply.getId(), action))
                .header(HttpHeaders.AUTHORIZATION, adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(effectiveDate)));
    }

    private ResultActions correct(Supply supply, LocalDate effectiveDate, String token) throws Exception {
        return mockMvc.perform(post(String.format(PATH, supply.getId(), CORRECT))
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

    private void assertNothingCorrected(Supply supply) {
        assertThat(dates(changesOf(supply))).containsExactly(Date.valueOf(JULY_1), Date.valueOf(SEPTEMBER_1));
        assertThat(correctionsOf(supply)).isEmpty();
    }

    private List<Object> dates(List<Map<String, Object>> changes) {
        return changes.stream().map(change -> change.get("effective_date")).toList();
    }

    /**
     * The test's transaction is the request's, so what the request wrote is flushed before it is read. In the order
     * the changes were recorded.
     */
    private List<Map<String, Object>> changesOf(Supply supply) {
        entityManager.flush();
        return jdbcTemplate.queryForList("SELECT * FROM supply_status_changes WHERE supply_id = ? "
                + "ORDER BY recorded_sequence", supply.getId());
    }

    private List<Map<String, Object>> correctionsOf(Supply supply) {
        entityManager.flush();
        return jdbcTemplate.queryForList("SELECT c.* FROM supply_status_change_corrections c "
                + "JOIN supply_status_changes s ON s.id = c.status_change_id WHERE s.supply_id = ? "
                + "ORDER BY c.corrected_at", supply.getId());
    }
}
