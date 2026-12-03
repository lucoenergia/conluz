package org.lucoenergia.conluz.infrastructure.admin.user;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.CreateMembershipRepository;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.GetPlatformAdminsRepository;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.ManagePlatformAdminRepository;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A disabled account keeps every effect the flag had before the API stopped changing it (ACC-024): the operator
 * disables it by hand, here through {@link AccountStateTestSupport}.
 */
@Transactional
class DisabledAccountControllerTest extends BaseControllerTest {

    @Autowired
    private CreateCommunityRepository createCommunityRepository;
    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateMembershipRepository createMembershipRepository;
    @Autowired
    private ManagePlatformAdminRepository managePlatformAdminRepository;
    @Autowired
    private GetPlatformAdminsRepository getPlatformAdminsRepository;
    @Autowired
    private UserRepository userRepository;

    @Test
    @DisplayName("ACC-024 a disabled account is refused at login, and the session it held is refused")
    void aDisabledAccount_isRefusedAtLoginAndItsSessionIsRefused() throws Exception {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        User user = enabledUser();
        createMembershipRepository.create(community.getId(), user.getId(), CommunityRole.COMMUNITY_MEMBER);
        String session = loginUser(user);

        AccountStateTestSupport.markDisabled(userRepository, user.getId(), Instant.now());

        mockMvc.perform(get("/api/v1/users/current").header(HttpHeaders.AUTHORIZATION, session))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("username", user.getPersonalId(),
                                "password", user.getPassword()))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("ACC-024 a disabled account counts as neither an enabled platform admin nor an active admin")
    void aDisabledAccount_countsAsNeitherAnEnabledPlatformAdminNorAnActiveAdmin() throws Exception {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        User admin = enabledUser();
        User disabledAdmin = enabledUser();
        createMembershipRepository.create(community.getId(), admin.getId(), CommunityRole.COMMUNITY_ADMIN);
        createMembershipRepository.create(community.getId(), disabledAdmin.getId(), CommunityRole.COMMUNITY_ADMIN);
        managePlatformAdminRepository.grant(UserId.of(disabledAdmin.getId()));
        String bearer = loginUser(admin);
        assertThat(lastActiveAdmin(bearer, community, admin.getId())).isFalse();
        long enabledPlatformAdmins = getPlatformAdminsRepository.countPlatformAdmins();

        AccountStateTestSupport.markDisabled(userRepository, disabledAdmin.getId(), Instant.now());

        assertThat(lastActiveAdmin(bearer, community, admin.getId())).isTrue();
        assertThat(getPlatformAdminsRepository.countPlatformAdmins()).isEqualTo(enabledPlatformAdmins - 1);
    }

    private User enabledUser() {
        User user = UserMother.randomUser();
        user.enable();
        // The created user's password is encoded; the instance passed in keeps the raw one to log in with.
        createUserRepository.create(user);
        return user;
    }

    private boolean lastActiveAdmin(String bearer, Community community, UUID userId) throws Exception {
        JsonNode roster = objectMapper.readTree(mockMvc.perform(get("/api/v1/communities/{communityId}/memberships",
                        community.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        for (JsonNode entry : roster) {
            if (userId.toString().equals(entry.path("user").path("id").asText())) {
                return entry.get("lastActiveAdmin").asBoolean();
            }
        }
        throw new AssertionError("The roster does not list " + userId);
    }
}
