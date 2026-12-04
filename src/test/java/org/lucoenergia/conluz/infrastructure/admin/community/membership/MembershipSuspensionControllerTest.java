package org.lucoenergia.conluz.infrastructure.admin.community.membership;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.membership.CreateMembershipRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.UpdateMembershipInvestmentRepository;
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyRepository;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreementStatus;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.supply.status.SupplyOutPeriodTestFixture;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Suspending a member's membership withdraws their access to the community and keeps everything else, and nobody
 * suspends their own membership (MEM-043).
 */
@Transactional
class MembershipSuspensionControllerTest extends BaseControllerTest {

    private static final String BASE = "/api/v1/communities/{communityId}/memberships/{userId}";

    @Autowired
    private SupplyOutPeriodTestFixture fixture;
    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateMembershipRepository createMembershipRepository;
    @Autowired
    private CreateSupplyRepository createSupplyRepository;
    @Autowired
    private UpdateMembershipInvestmentRepository updateMembershipInvestmentRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Community community;
    private User admin;
    private String adminBearer;

    @BeforeEach
    void givenACommunityOfItsOwnWithAnAdmin() throws Exception {
        community = fixture.community();
        admin = userWithMembership(community, CommunityRole.COMMUNITY_ADMIN);
        adminBearer = loginUser(admin);
    }

    @Test
    @DisplayName("MEM-043 suspending and reactivating a supply owner changes nothing but the membership's flag: "
            + "not the account, the member record, the investment, the other membership, the supply or its "
            + "coefficient, and the supply keeps counting in the community")
    void suspendingAndReactivating_changeOnlyTheMembershipsFlag() throws Exception {
        Community other = fixture.community();
        User member = userWithMembership(community, CommunityRole.COMMUNITY_MEMBER);
        createMembershipRepository.create(other.getId(), member.getId(), CommunityRole.COMMUNITY_MEMBER);
        updateMembershipInvestmentRepository.updateInvestment(community.getId(), member.getId(),
                new BigDecimal("1500.00"));
        Supply supply = createSupplyRepository.create(SupplyMother.random().build(), UserId.of(member.getId()),
                community.getId());
        Plant plant = fixture.plant(community);
        SharingAgreement agreement = fixture.agreement(plant, SharingAgreementStatus.PUBLISHED);
        fixture.coefficient(agreement, supply, SupplyOutPeriodTestFixture.QUARTER, LocalDate.of(2026, 1, 1), null);
        Snapshot before = snapshot(member, supply);

        disable(member.getId()).andExpect(status().isOk());

        Snapshot suspended = snapshot(member, supply);
        assertThat(suspended.membership().get("enabled")).isEqualTo(false);
        assertThat(suspended.withoutMembershipFlag()).isEqualTo(before.withoutMembershipFlag());
        communitySupplies().andExpect(jsonPath("$.items[?(@.id == '" + supply.getId() + "')]").exists());

        enable(member.getId()).andExpect(status().isOk());

        assertThat(snapshot(member, supply)).isEqualTo(before);
    }

    @Test
    @DisplayName("MEM-043 a community admin may neither disable nor enable their own membership: 403, and nothing "
            + "changes")
    void aCommunityAdmin_mayNotChangeTheirOwnMembership() throws Exception {
        Map<String, Object> before = membershipRow(admin, community);

        disable(admin.getId()).andExpect(status().isForbidden());
        enable(admin.getId()).andExpect(status().isForbidden());

        assertThat(membershipRow(admin, community)).isEqualTo(before);
        mockMvc.perform(get("/api/v1/communities/{communityId}", community.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminBearer))
                .andExpect(status().isOk());
    }

    private User userWithMembership(Community of, CommunityRole role) {
        User user = UserMother.randomUser();
        user.enable();
        // The created user's password is encoded; the instance passed in keeps the raw one to log in with.
        createUserRepository.create(user);
        createMembershipRepository.create(of.getId(), user.getId(), role);
        return user;
    }

    private ResultActions disable(UUID userId) throws Exception {
        return mockMvc.perform(post(BASE + "/disable", community.getId(), userId)
                .header(HttpHeaders.AUTHORIZATION, adminBearer));
    }

    private ResultActions enable(UUID userId) throws Exception {
        return mockMvc.perform(post(BASE + "/enable", community.getId(), userId)
                .header(HttpHeaders.AUTHORIZATION, adminBearer));
    }

    private ResultActions communitySupplies() throws Exception {
        return mockMvc.perform(get("/api/v1/communities/{communityId}/supplies", community.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminBearer))
                .andExpect(status().isOk());
    }

    private Map<String, Object> membershipRow(User user, Community of) {
        return jdbcTemplate.queryForMap("SELECT * FROM community_memberships WHERE user_id = ? AND community_id = ?",
                user.getId(), of.getId());
    }

    /**
     * The member's account, their memberships, the supply with its coefficients, and how many rows every table
     * holds, so that a row written, added or removed anywhere is seen.
     */
    private Snapshot snapshot(User member, Supply supply) {
        Map<String, Object> membership = membershipRow(member, community);
        Map<String, Object> rest = new LinkedHashMap<>();
        rest.put("account", jdbcTemplate.queryForMap("SELECT * FROM users WHERE id = ?", member.getId()));
        rest.put("otherMemberships", jdbcTemplate.queryForList(
                "SELECT * FROM community_memberships WHERE user_id = ? AND community_id <> ? ORDER BY community_id",
                member.getId(), community.getId()));
        rest.put("supply", jdbcTemplate.queryForMap("SELECT * FROM supplies WHERE id = ?", supply.getId()));
        rest.put("coefficients", jdbcTemplate.queryForList(
                "SELECT * FROM supply_partition_coefficient WHERE supply_id = ? ORDER BY id", supply.getId()));
        rest.put("rowCounts", rowCounts());
        return new Snapshot(membership, rest);
    }

    private Map<String, Integer> rowCounts() {
        List<String> tables = jdbcTemplate.queryForList("SELECT table_name FROM information_schema.tables "
                + "WHERE table_schema = 'public' AND table_type = 'BASE TABLE' "
                + "AND table_name NOT LIKE 'databasechangelog%' ORDER BY table_name", String.class);
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String table : tables) {
            counts.put(table, jdbcTemplate.queryForObject("SELECT count(*) FROM \"" + table + "\"", Integer.class));
        }
        return counts;
    }

    private record Snapshot(Map<String, Object> membership, Map<String, Object> rest) {

        Map<String, Object> withoutMembershipFlag() {
            Map<String, Object> membershipWithoutFlag = new HashMap<>(membership);
            membershipWithoutFlag.remove("enabled");
            Map<String, Object> all = new LinkedHashMap<>(rest);
            all.put("membership", membershipWithoutFlag);
            return all;
        }
    }
}
