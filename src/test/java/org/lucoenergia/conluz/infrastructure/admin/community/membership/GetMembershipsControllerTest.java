package org.lucoenergia.conluz.infrastructure.admin.community.membership;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.CreateMembershipRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.MemberRecord;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreatePasswordlessUserRepository;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.shared.UserPersonalId;
import org.lucoenergia.conluz.infrastructure.admin.community.AccessClosedTestSupport;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.community.CommunityMembershipJpaRepository;
import org.lucoenergia.conluz.infrastructure.admin.community.MembershipStateTestSupport;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ResponseContractAssertions.assertMatchesContract;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class GetMembershipsControllerTest extends BaseControllerTest {

    @Autowired
    private CreateCommunityRepository createCommunityRepository;
    @Autowired
    private CreateMembershipRepository createMembershipRepository;
    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreatePasswordlessUserRepository createPasswordlessUserRepository;
    @Autowired
    private CommunityMembershipJpaRepository communityMembershipJpaRepository;

    @Test
    void testGetMembershipsReturnsEnrichedResponse() throws Exception {
        Community community = createCommunityRepository.create(CommunityMother.random().build());

        User admin = createUser("Alice Admin", "alice@test.com");
        User member = createUser("Bob Member", "bob@test.com");

        createMembership(admin, community, CommunityRole.COMMUNITY_ADMIN);
        createMembership(member, community, CommunityRole.COMMUNITY_MEMBER);

        String authHeader = loginUser(admin);

        mockMvc.perform(get("/api/v1/communities/{id}/memberships", community.getId())
                        .header("Authorization", authHeader)
                        .contentType(MediaType.APPLICATION_JSON))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.fullName == 'Alice Admin')].contactEmail").value("alice@test.com"))
                .andExpect(jsonPath("$[?(@.fullName == 'Alice Admin')].role").value("COMMUNITY_ADMIN"))
                .andExpect(jsonPath("$[?(@.fullName == 'Bob Member')].contactEmail").value("bob@test.com"))
                .andExpect(jsonPath("$[?(@.fullName == 'Bob Member')].role").value("COMMUNITY_MEMBER"))
                .andExpect(jsonPath("$[0].user.id").isString())
                .andExpect(jsonPath("$[0].communityId").value(community.getId().toString()))
                .andExpect(jsonPath("$[0].enabled").isBoolean());
    }

    @Test
    void testGetMembershipsWithSingleMember() throws Exception {
        Community community = createCommunityRepository.create(CommunityMother.random().build());

        User member = createUser("Charlie", "charlie@test.com");

        createMembership(member, community, CommunityRole.COMMUNITY_MEMBER);

        // Reading the roster needs a community admin, who is on it as well.
        String authHeader = loginAsCommunityAdmin(community.getId());

        mockMvc.perform(get("/api/v1/communities/{id}/memberships", community.getId())
                        .header("Authorization", authHeader)
                        .contentType(MediaType.APPLICATION_JSON))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.fullName == 'Charlie')].contactEmail").value("charlie@test.com"))
                .andExpect(jsonPath("$[?(@.fullName == 'Charlie')].role").value("COMMUNITY_MEMBER"))
                .andExpect(jsonPath("$[0].user.id").isString())
                .andExpect(jsonPath("$[0].communityId").value(community.getId().toString()))
                .andExpect(jsonPath("$[0].enabled").isBoolean());
    }

    @Test
    @DisplayName("MEM-031 a platform admin who is not an admin of the community is refused its roster")
    void aPlatformAdminIsRefusedTheRoster() throws Exception {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        createMembership(createUser("Dana", "dana@test.com"), community, CommunityRole.COMMUNITY_MEMBER);

        mockMvc.perform(get("/api/v1/communities/{id}/memberships", community.getId())
                        .header("Authorization", loginAsDefaultPlatformAdmin())
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("MEM-005 the roster lists pending and disabled memberships, each state shown on its own")
    void theRosterListsPendingAndDisabledMembershipsWithTheirState() throws Exception {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        User active = createUser("Active", "active@test.com");
        User pending = createUser("Pending", "pending@test.com");
        User disabled = createUser("Disabled", "disabled@test.com");
        createMembership(active, community, CommunityRole.COMMUNITY_MEMBER);
        createMembership(pending, community, CommunityRole.COMMUNITY_MEMBER);
        createMembership(disabled, community, CommunityRole.COMMUNITY_MEMBER);
        MembershipStateTestSupport.markPending(communityMembershipJpaRepository, pending.getId(), community.getId());
        MembershipStateTestSupport.markDisabled(communityMembershipJpaRepository, disabled.getId(), community.getId());

        String authHeader = loginAsCommunityAdmin(community.getId());

        mockMvc.perform(get("/api/v1/communities/{id}/memberships", community.getId())
                        .header("Authorization", authHeader)
                        .contentType(MediaType.APPLICATION_JSON))
                .andDo(print())
                .andExpect(status().isOk())
                // the three members plus the calling admin
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[?(@.fullName == 'Active')].acceptedAt", contains(notNullValue())))
                .andExpect(jsonPath("$[?(@.fullName == 'Active')].enabled", contains(true)))
                .andExpect(jsonPath("$[?(@.fullName == 'Pending')].acceptedAt", contains(nullValue())))
                .andExpect(jsonPath("$[?(@.fullName == 'Pending')].enabled", contains(true)))
                .andExpect(jsonPath("$[?(@.fullName == 'Disabled')].acceptedAt", contains(notNullValue())))
                .andExpect(jsonPath("$[?(@.fullName == 'Disabled')].enabled", contains(false)));
    }

    @Test
    @DisplayName("MEM-039 the roster tells a community admin they may manage a pending membership's investment")
    void theRosterReportsThatAnAdminMayManageAPendingMembershipsInvestment() throws Exception {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        User admin = createUser("Alice Admin", "alice@test.com");
        User accepted = createUser("Bob Member", "bob@test.com");
        User pending = createUser("Carol Pending", "carol@test.com");
        createMembership(admin, community, CommunityRole.COMMUNITY_ADMIN);
        createMembership(accepted, community, CommunityRole.COMMUNITY_MEMBER);
        createMembershipRepository.createPending(community.getId(), UserId.of(pending.getId()),
                new MemberRecord("Carol Pending", null, "carol@test.com", null, null),
                CommunityRole.COMMUNITY_MEMBER, UserId.of(admin.getId()));
        String pendingEntry = "$[?(@.user.id == '" + pending.getId() + "')]";

        mockMvc.perform(get("/api/v1/communities/{id}/memberships", community.getId())
                        .header("Authorization", loginUser(admin))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath(pendingEntry + ".acceptedAt", contains(nullValue())))
                .andExpect(jsonPath(pendingEntry + ".capabilities.canManageInvestment", contains(true)));
    }

    @Test
    @DisplayName("MEM-044 the roster marks access-closed exactly the accepted memberships whose account has no "
            + "password, and never a pending one, whatever its account")
    void theRosterMarksOnlyTheAcceptedMembershipsWithoutAPasswordAsAccessClosed() throws Exception {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        User admin = createUser("Alice Admin", "alice@test.com");
        User accepted = createUser("Bob Member", "bob@test.com");
        User pendingWithPassword = createUser("Carol Pending", "carol@test.com");
        createMembership(admin, community, CommunityRole.COMMUNITY_ADMIN);
        createMembership(accepted, community, CommunityRole.COMMUNITY_MEMBER);
        createMembershipRepository.createPending(community.getId(), UserId.of(pendingWithPassword.getId()),
                new MemberRecord("Carol Pending", null, "carol@test.com", null, null),
                CommunityRole.COMMUNITY_MEMBER, UserId.of(admin.getId()));
        UserId pendingWithoutPassword = createPasswordlessUserRepository.createIfAbsent(
                UserPersonalId.of(UserMother.randomPersonalId()), "Dan Pending", null);
        createMembershipRepository.createPending(community.getId(), pendingWithoutPassword,
                new MemberRecord("Dan Pending", null, "dan@test.com", null, null),
                CommunityRole.COMMUNITY_MEMBER, UserId.of(admin.getId()));
        UserId closed = AccessClosedTestSupport.createAccessClosedMembership(createPasswordlessUserRepository,
                createMembershipRepository, community.getId(), CommunityRole.COMMUNITY_MEMBER, "Eve Closed",
                "eve@test.com");
        UserId suspendedClosed = AccessClosedTestSupport.createAccessClosedMembership(
                createPasswordlessUserRepository, createMembershipRepository, community.getId(),
                CommunityRole.COMMUNITY_MEMBER, "Frank Closed", "frank@test.com");
        MembershipStateTestSupport.markDisabled(communityMembershipJpaRepository, suspendedClosed.getId(),
                community.getId());

        JsonNode roster = objectMapper.readTree(mockMvc.perform(get("/api/v1/communities/{communityId}/memberships",
                        community.getId())
                        .header("Authorization", loginUser(admin)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());

        assertThat(roster).hasSize(6);
        assertThat(entryOf(roster, admin.getId()).get("accessClosed").asBoolean()).isFalse();
        assertThat(entryOf(roster, accepted.getId()).get("accessClosed").asBoolean()).isFalse();
        assertThat(entryOf(roster, pendingWithPassword.getId()).get("accessClosed").asBoolean()).isFalse();
        assertThat(entryOf(roster, pendingWithoutPassword.getId()).get("accessClosed").asBoolean()).isFalse();
        assertThat(entryOf(roster, closed.getId()).get("accessClosed").asBoolean()).isTrue();
        assertThat(entryOf(roster, suspendedClosed.getId()).get("accessClosed").asBoolean()).isTrue();
        for (JsonNode entry : roster) {
            assertMatchesContract(mockMvc, objectMapper, "MembershipResponse", entry.toString());
        }
    }

    @Test
    @DisplayName("MEM-033 the roster does not count an admin whose account has no password as active, so the "
            + "remaining active admin is the last one")
    void theRosterReportsTheLastActiveAdmin_leavingOutAdminsWithoutAPassword() throws Exception {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        User admin = createUser("Alice Admin", "alice@test.com");
        createMembership(admin, community, CommunityRole.COMMUNITY_ADMIN);
        UserId closedAdmin = AccessClosedTestSupport.createAccessClosedMembership(createPasswordlessUserRepository,
                createMembershipRepository, community.getId(), CommunityRole.COMMUNITY_ADMIN, "Bob Closed",
                "bob@test.com");

        JsonNode roster = objectMapper.readTree(mockMvc.perform(get("/api/v1/communities/{communityId}/memberships",
                        community.getId())
                        .header("Authorization", loginUser(admin)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());

        assertThat(entryOf(roster, admin.getId()).get("lastActiveAdmin").asBoolean()).isTrue();
        assertThat(entryOf(roster, closedAdmin.getId()).get("lastActiveAdmin").asBoolean()).isFalse();
    }

    private static JsonNode entryOf(JsonNode roster, UUID userId) {
        for (JsonNode entry : roster) {
            if (entry.get("user").get("id").asText().equals(userId.toString())) {
                return entry;
            }
        }
        throw new AssertionError("No roster entry for " + userId);
    }

    private User createUser(String fullName, String email) {
        User user = UserMother.randomUser();
        user.setFullName(fullName);
        user.setEmail(email);
        user.enable();
        createUserRepository.create(user);
        return user;
    }

    private void createMembership(User user, Community community, CommunityRole role) {
        createMembershipRepository.create(community.getId(), user.getId(), role);
    }
}
