package org.lucoenergia.conluz.infrastructure.admin.supply;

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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

import static org.hamcrest.Matchers.contains;
import static org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ResponseContractAssertions.assertMatchesContract;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Every operation that answers a supply carries the effective date of its current status (SUP-004), and null for a
 * supply with no recorded status change.
 */
@Transactional
class SupplyResponseStatusDateControllerTest extends BaseControllerTest {

    /** 11:00 in Madrid on 2026-12-01. */
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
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

    private Community community;
    private String adminToken;
    private User owner;
    private Supply disabled;
    private Supply unchanged;

    @BeforeEach
    void givenASupplyDisabledOnJuly1AndOneWithoutChanges() throws Exception {
        travelTo(NOW);
        community = createCommunityRepository.create(CommunityMother.random().build());
        adminToken = loginUser(memberOf(community, CommunityRole.COMMUNITY_ADMIN));
        owner = memberOf(community, CommunityRole.COMMUNITY_MEMBER);
        disabled = supplyOf(owner, true);
        unchanged = supplyOf(owner, true);
        perform(post("/api/v1/supplies/{supplyId}/disable", disabled.getId()), statusChange(JULY_1))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("SUP-004 AC15 getSupply answers the status date, and null for a supply without changes")
    void getSupplyAnswersTheStatusDate() throws Exception {
        String body = perform(get("/api/v1/supplies/{supplyId}", disabled.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusEffectiveDate").value(JULY_1.toString()))
                .andReturn().getResponse().getContentAsString();
        String withoutChanges = perform(get("/api/v1/supplies/{supplyId}", unchanged.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusEffectiveDate").isEmpty())
                .andReturn().getResponse().getContentAsString();

        assertMatchesContract(mockMvc, objectMapper, "SupplyResponse", body);
        assertMatchesContract(mockMvc, objectMapper, "SupplyResponse", withoutChanges);
    }

    @Test
    @DisplayName("SUP-004 AC15 getAllSupplies answers the status date of each supply")
    void getAllSuppliesAnswersTheStatusDates() throws Exception {
        perform(get("/api/v1/communities/{communityId}/supplies", community.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath(itemById(disabled) + ".statusEffectiveDate", contains(JULY_1.toString())))
                .andExpect(jsonPath(itemById(unchanged) + ".statusEffectiveDate", contains((Object) null)));
    }

    @Test
    @DisplayName("SUP-004 AC15 getSuppliesByUserId answers the status date of each supply")
    void getSuppliesByUserIdAnswersTheStatusDates() throws Exception {
        perform(get("/api/v1/users/{userId}/supplies", owner.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath(entryById(disabled) + ".statusEffectiveDate", contains(JULY_1.toString())))
                .andExpect(jsonPath(entryById(unchanged) + ".statusEffectiveDate", contains((Object) null)));
    }

    @Test
    @DisplayName("SUP-004 AC15 createSupply answers a null status date, since a new supply has no change")
    void createSupplyAnswersANullStatusDate() throws Exception {
        perform(post("/api/v1/supplies"), Map.of("code", SupplyMother.randomCups(),
                "communityId", community.getId().toString(), "personalId", owner.getPersonalId(),
                "address", "Calle Nueva 1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusEffectiveDate").isEmpty());
    }

    @Test
    @DisplayName("SUP-004 AC15 updateSupply answers the status date")
    void updateSupplyAnswersTheStatusDate() throws Exception {
        perform(put("/api/v1/supplies/{supplyId}", disabled.getId()),
                Map.of("code", disabled.getCode(), "address", "Calle Nueva 2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusEffectiveDate").value(JULY_1.toString()));
    }

    @Test
    @DisplayName("SUP-004 AC15 enableSupply and disableSupply answer the date they record")
    void enableAndDisableSupplyAnswerTheDateTheyRecord() throws Exception {
        perform(post("/api/v1/supplies/{supplyId}/enable", disabled.getId()), statusChange(SEPTEMBER_1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusEffectiveDate").value(SEPTEMBER_1.toString()));
        perform(post("/api/v1/supplies/{supplyId}/disable", unchanged.getId()), statusChange(JULY_1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusEffectiveDate").value(JULY_1.toString()));
    }

    @Test
    @DisplayName("SUP-004 AC15 correctSupplyStatusDate answers the corrected date")
    void correctSupplyStatusDateAnswersTheCorrectedDate() throws Exception {
        perform(post("/api/v1/supplies/{supplyId}/status-date/correct", disabled.getId()),
                statusChange(SEPTEMBER_1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusEffectiveDate").value(SEPTEMBER_1.toString()));
    }

    @Test
    @DisplayName("SUP-004 AC15 transferSupplyOwnership answers the status date")
    void transferSupplyOwnershipAnswersTheStatusDate() throws Exception {
        User next = memberOf(community, CommunityRole.COMMUNITY_MEMBER);

        perform(post("/api/v1/supplies/{supplyId}/ownership/transfer", disabled.getId()),
                Map.of("newOwnerPersonalId", next.getPersonalId(), "effectiveDate", SEPTEMBER_1.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusEffectiveDate").value(JULY_1.toString()));
    }

    private User memberOf(Community community, CommunityRole role) {
        User user = UserMother.randomUser();
        user.enable();
        createUserRepository.create(user);
        createMembershipRepository.create(community.getId(), user.getId(), role);
        return user;
    }

    private Supply supplyOf(User owner, boolean enabled) {
        return createSupplyRepository.create(SupplyMother.random(owner).withEnabled(enabled).build(),
                UserId.of(owner.getId()), community.getId());
    }

    private Map<String, Object> statusChange(LocalDate effectiveDate) {
        return Map.of("effectiveDate", effectiveDate.toString());
    }

    private String itemById(Supply supply) {
        return "$.items[?(@.id == '" + supply.getId() + "')]";
    }

    private String entryById(Supply supply) {
        return "$[?(@.id == '" + supply.getId() + "')]";
    }

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, adminToken));
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }
}
