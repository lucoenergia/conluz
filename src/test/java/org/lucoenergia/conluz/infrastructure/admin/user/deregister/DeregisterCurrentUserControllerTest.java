package org.lucoenergia.conluz.infrastructure.admin.user.deregister;

import ch.qos.logback.classic.spi.ILoggingEvent;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import org.lucoenergia.conluz.domain.admin.user.platformadmin.invitation.CreatePlatformAdminInvitationRepository;
import org.lucoenergia.conluz.domain.admin.user.token.CreateOneTimeTokenService;
import org.lucoenergia.conluz.domain.admin.user.token.OneTimeTokenPurpose;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.user.auth.throttle.LogCapture;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;
import org.lucoenergia.conluz.infrastructure.shared.security.auth.AuthParameter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ErrorContractAssertions.assertMatchesErrorContract;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A person closes their own access to the platform without leaving their communities (ACC-025, ADR-0009 §4).
 */
@Transactional
class DeregisterCurrentUserControllerTest extends BaseControllerTest {

    private static final String URL = "/api/v1/users/current/deregister";
    private static final String OPERATION = "deregisterCurrentUser";

    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateCommunityRepository createCommunityRepository;
    @Autowired
    private CreateMembershipRepository createMembershipRepository;
    @Autowired
    private ManagePlatformAdminRepository managePlatformAdminRepository;
    @Autowired
    private GetPlatformAdminsRepository getPlatformAdminsRepository;
    @Autowired
    private CreatePlatformAdminInvitationRepository createPlatformAdminInvitationRepository;
    @Autowired
    private CreateOneTimeTokenService createOneTimeTokenService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private LogCapture logs;

    @BeforeEach
    void captureLogs() {
        logs = LogCapture.ofRoot();
    }

    @AfterEach
    void stopCapturingLogs() {
        logs.close();
    }

    // --- Deregistering ---

    @Test
    @DisplayName("ACC-025 a member of two communities deregisters: they cannot log in, every session ends, every token "
            + "is gone, and the account's identity, memberships and member records are kept")
    void aMemberOfTwoCommunities_deregisters_andKeepsTheirMemberships() throws Exception {
        Community first = newCommunity();
        Community second = newCommunity();
        User member = newUser();
        createMembershipRepository.create(first.getId(), member.getId(), CommunityRole.COMMUNITY_MEMBER);
        createMembershipRepository.create(second.getId(), member.getId(), CommunityRole.COMMUNITY_MEMBER);
        createOneTimeTokenService.issue(UserId.of(member.getId()), OneTimeTokenPurpose.PASSWORD_RESET);
        String usedSession = login(member.getPersonalId(), member.getPassword());
        String otherSession = login(member.getPersonalId(), member.getPassword());
        List<Map<String, Object>> membershipsBefore = memberships(member.getId());
        Map<String, Object> accountBefore = account(member.getId());
        // Both sessions must carry an iat in a second strictly before the deregistration
        clock.advance(Duration.ofSeconds(1));

        deregister(usedSession, member.getPassword())
                .andExpect(status().isNoContent())
                .andExpect(cookie().maxAge(AuthParameter.ACCESS_TOKEN.getCookieName(), 0));

        currentUser(usedSession).andExpect(status().isUnauthorized());
        currentUser(otherSession).andExpect(status().isUnauthorized());
        String refusal = loginRefusal(member.getPersonalId(), member.getPassword());
        assertThat(refusal).isEqualTo(loginRefusal(newUser().getPersonalId(), "not the password of this account"));
        assertThat(tokens(member.getId())).isZero();
        Map<String, Object> account = account(member.getId());
        assertThat(account.get("password")).isNull();
        assertThat(account.get("email")).isNull();
        assertThat(account.get("personal_id")).isEqualTo(accountBefore.get("personal_id"));
        assertThat(account.get("full_name")).isEqualTo(accountBefore.get("full_name"));
        assertThat(account.get("password_changed_at")).isNotNull();
        assertThat(memberships(member.getId())).isEqualTo(membershipsBefore);
    }

    @Test
    @DisplayName("ACC-025 the session used to deregister is refused even within the same second")
    void theSessionUsed_isRefused_evenWithinTheSameSecond() throws Exception {
        User member = memberOf(newCommunity(), CommunityRole.COMMUNITY_MEMBER);
        String session = login(member.getPersonalId(), member.getPassword());

        deregister(session, member.getPassword()).andExpect(status().isNoContent());

        currentUser(session).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("ACC-025 one line is logged with the user id and the number of memberships kept, and no personal data")
    void oneLineIsLogged_withoutPersonalData() throws Exception {
        Community first = newCommunity();
        User member = memberOf(first, CommunityRole.COMMUNITY_MEMBER);
        createMembershipRepository.create(newCommunity().getId(), member.getId(), CommunityRole.COMMUNITY_MEMBER);

        deregister(login(member.getPersonalId(), member.getPassword()), member.getPassword())
                .andExpect(status().isNoContent());

        List<String> lines = logs.all().stream()
                .map(ILoggingEvent::getFormattedMessage)
                .filter(line -> line.startsWith("User deregistered"))
                .toList();
        assertThat(lines).containsExactly("User deregistered: userId=" + member.getId() + ", membershipsKept=2");
        for (ILoggingEvent event : logs.all()) {
            assertThat(event.getFormattedMessage())
                    .doesNotContain(member.getPersonalId(), member.getFullName(), member.getEmail(),
                            member.getPassword());
        }
    }

    // --- A wrong password ---

    @Test
    @DisplayName("ACC-025 a wrong password is answered 400 as changePassword answers it, and nothing changes")
    void aWrongPassword_isRefusedAsChangePasswordRefusesIt_andChangesNothing() throws Exception {
        User member = memberOf(newCommunity(), CommunityRole.COMMUNITY_MEMBER);
        String session = login(member.getPersonalId(), member.getPassword());
        Map<String, Object> accountBefore = account(member.getId());
        List<Map<String, Object>> membershipsBefore = memberships(member.getId());

        String body = deregister(session, "not the password of this account")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("USER_CURRENT_PASSWORD_INCORRECT"))
                .andReturn().getResponse().getContentAsString();

        assertMatchesErrorContract(mockMvc, objectMapper, OPERATION, 400, body);
        assertThat(withoutTrace(body)).isEqualTo(withoutTrace(mockMvc.perform(
                        put("/api/v1/users/current/password")
                                .header(HttpHeaders.AUTHORIZATION, session)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(Map.of(
                                        "currentPassword", "not the password of this account",
                                        "newPassword", "a brand new password for this user"))))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString()));
        assertThat(account(member.getId())).isEqualTo(accountBefore);
        assertThat(memberships(member.getId())).isEqualTo(membershipsBefore);
        currentUser(session).andExpect(status().isOk());
    }

    @Test
    @DisplayName("ACC-025 wrong passwords count with failed logins on the account, and once throttled even the right "
            + "password is answered 429 without deregistering")
    void wrongPasswords_areThrottledWithFailedLogins() throws Exception {
        User member = memberOf(newCommunity(), CommunityRole.COMMUNITY_MEMBER);
        String session = login(member.getPersonalId(), member.getPassword());
        for (int i = 0; i < 3; i++) {
            loginRefusal(member.getPersonalId(), "a wrong password " + i);
        }
        for (int i = 0; i < 2; i++) {
            deregister(session, "a wrong password again " + i).andExpect(status().isBadRequest());
        }

        deregister(session, member.getPassword())
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errors[0].code").value("AUTH_TOO_MANY_FAILED_ATTEMPTS"));

        assertThat(account(member.getId()).get("password")).isNotNull();
        currentUser(session).andExpect(status().isOk());
    }

    @Test
    @DisplayName("ACC-025 a caller who must change their password is refused until they have changed it")
    void aCallerWhoMustChangeTheirPassword_isRefused() throws Exception {
        User flagged = UserMother.randomUser();
        flagged.enable();
        flagged.setMustChangePassword(true);
        createUserRepository.create(flagged);
        createMembershipRepository.create(newCommunity().getId(), flagged.getId(), CommunityRole.COMMUNITY_MEMBER);

        deregister(login(flagged.getPersonalId(), flagged.getPassword()), flagged.getPassword())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("USER_PASSWORD_CHANGE_REQUIRED"));

        assertThat(account(flagged.getId()).get("password")).isNotNull();
    }

    @Test
    void withoutASession_isUnauthorized() throws Exception {
        mockMvc.perform(post(URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("password", "whatever it is"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void withoutAPassword_isABadRequest() throws Exception {
        User member = memberOf(newCommunity(), CommunityRole.COMMUNITY_MEMBER);

        mockMvc.perform(post(URL)
                        .header(HttpHeaders.AUTHORIZATION, login(member.getPersonalId(), member.getPassword()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        assertThat(account(member.getId()).get("password")).isNotNull();
    }

    // --- Platform admins ---

    @Test
    @DisplayName("ACC-025 a platform admin who is not the last one deregisters and loses the role, and keeps their "
            + "memberships")
    void aPlatformAdminWhoIsNotTheLast_losesTheRole() throws Exception {
        loginAsDefaultPlatformAdmin();
        User admin = memberOf(newCommunity(), CommunityRole.COMMUNITY_MEMBER);
        managePlatformAdminRepository.grant(UserId.of(admin.getId()));

        deregister(login(admin.getPersonalId(), admin.getPassword()), admin.getPassword())
                .andExpect(status().isNoContent());

        assertThat(account(admin.getId()).get("is_platform_admin")).isEqualTo(false);
        assertThat(memberships(admin.getId())).hasSize(1);
    }

    @Test
    @DisplayName("ACC-025 deregistering deletes the caller's pending platform-admin invitation, and its link")
    void aPendingPlatformAdminInvitation_isDeleted() throws Exception {
        User inviter = newUser();
        User member = memberOf(newCommunity(), CommunityRole.COMMUNITY_MEMBER);
        UUID invitationId = UUID.randomUUID();
        createPlatformAdminInvitationRepository.create(invitationId, UserId.of(member.getId()), member.getEmail(),
                member.getFullName(), UserId.of(inviter.getId()), clock.instant(), "a confirmation code hash");
        createOneTimeTokenService.issueForPlatformAdminInvitation(UserId.of(member.getId()), invitationId,
                OneTimeTokenPurpose.PLATFORM_ADMIN_INVITATION);

        deregister(login(member.getPersonalId(), member.getPassword()), member.getPassword())
                .andExpect(status().isNoContent());

        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM platform_admin_invitation WHERE user_id = ?",
                Integer.class, member.getId())).isZero();
        assertThat(tokens(member.getId())).isZero();
    }

    @Test
    @DisplayName("ACC-025 the last enabled platform admin is answered 409 as ACC-013 answers it, and nothing changes")
    void theLastEnabledPlatformAdmin_isRefused() throws Exception {
        User admin = memberOf(newCommunity(), CommunityRole.COMMUNITY_MEMBER);
        managePlatformAdminRepository.grant(UserId.of(admin.getId()));
        revokeEveryOtherPlatformAdmin(admin);
        String session = login(admin.getPersonalId(), admin.getPassword());
        Map<String, Object> accountBefore = account(admin.getId());

        String body = deregister(session, admin.getPassword())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("USER_LAST_PLATFORM_ADMIN"))
                .andReturn().getResponse().getContentAsString();

        assertMatchesErrorContract(mockMvc, objectMapper, OPERATION, 409, body);
        assertThat(account(admin.getId())).isEqualTo(accountBefore);
        currentUser(session).andExpect(status().isOk());
    }

    @Test
    @DisplayName("ACC-025 the last enabled platform admin who is also a community's last active admin is answered as "
            + "the last platform admin first")
    void theLastPlatformAdminRefusal_answersFirst() throws Exception {
        User admin = memberOf(newCommunity(), CommunityRole.COMMUNITY_ADMIN);
        managePlatformAdminRepository.grant(UserId.of(admin.getId()));
        revokeEveryOtherPlatformAdmin(admin);

        deregister(login(admin.getPersonalId(), admin.getPassword()), admin.getPassword())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].code").value("USER_LAST_PLATFORM_ADMIN"));
    }

    @Test
    @DisplayName("MEM-040 a platform admin with no membership who deregisters has their account deleted, and the audit "
            + "copies of what they did are kept")
    void aPlatformAdminWithoutMemberships_isDeleted_andTheirAuditCopiesKept() throws Exception {
        loginAsDefaultPlatformAdmin();
        User admin = newUser();
        managePlatformAdminRepository.grant(UserId.of(admin.getId()));
        User invited = newUser();
        UUID invitationId = UUID.randomUUID();
        createPlatformAdminInvitationRepository.create(invitationId, UserId.of(invited.getId()), invited.getEmail(),
                invited.getFullName(), UserId.of(admin.getId()), clock.instant(), "a confirmation code hash");

        deregister(login(admin.getPersonalId(), admin.getPassword()), admin.getPassword())
                .andExpect(status().isNoContent());

        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM users WHERE id = ?", Integer.class,
                admin.getId())).isZero();
        Map<String, Object> invitation = jdbcTemplate.queryForMap(
                "SELECT invited_by, invited_by_full_name FROM platform_admin_invitation WHERE id = ?", invitationId);
        assertThat(invitation.get("invited_by")).isNull();
        assertThat(invitation.get("invited_by_full_name")).isEqualTo(admin.getFullName());
    }

    // --- Community admins ---

    @Test
    @DisplayName("ACC-025 the last active admin of one of their communities is answered 409 naming it, and nothing "
            + "changes")
    void theLastActiveAdminOfACommunity_isRefused() throws Exception {
        Community administered = newCommunity();
        Community shared = newCommunity();
        User admin = memberOf(administered, CommunityRole.COMMUNITY_ADMIN);
        createMembershipRepository.create(shared.getId(), admin.getId(), CommunityRole.COMMUNITY_ADMIN);
        memberOf(shared, CommunityRole.COMMUNITY_ADMIN);
        String session = login(admin.getPersonalId(), admin.getPassword());
        Map<String, Object> accountBefore = account(admin.getId());
        List<Map<String, Object>> membershipsBefore = memberships(admin.getId());

        String body = deregister(session, admin.getPassword())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("MEMBERSHIP_LAST_ACTIVE_ADMIN"))
                .andExpect(jsonPath("$.errors[0].params.communityId").value(administered.getId().toString()))
                .andExpect(jsonPath("$.errors[0].params.userId").value(admin.getId().toString()))
                .andReturn().getResponse().getContentAsString();

        assertMatchesErrorContract(mockMvc, objectMapper, OPERATION, 409, body);
        assertThat(account(admin.getId())).isEqualTo(accountBefore);
        assertThat(memberships(admin.getId())).isEqualTo(membershipsBefore);
    }

    @Test
    @DisplayName("MEM-033 an admin who deregistered no longer counts as active: another admin may demote them, and is "
            + "then the last active admin")
    void aDeregisteredAdmin_isNoLongerActive() throws Exception {
        Community community = newCommunity();
        User leaving = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        User staying = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        deregister(login(leaving.getPersonalId(), leaving.getPassword()), leaving.getPassword())
                .andExpect(status().isNoContent());
        String stayingSession = login(staying.getPersonalId(), staying.getPassword());

        changeRole(stayingSession, community, staying.getId())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("MEMBERSHIP_LAST_ACTIVE_ADMIN"));
        changeRole(stayingSession, community, leaving.getId()).andExpect(status().isOk());
    }

    // --- Helpers ---

    private Community newCommunity() {
        return createCommunityRepository.create(CommunityMother.random().build());
    }

    /**
     * An account with a password, whose raw value stays in the returned user.
     */
    private User newUser() {
        User user = UserMother.randomUser();
        user.enable();
        createUserRepository.create(user);
        return user;
    }

    private User memberOf(Community community, CommunityRole role) {
        User user = newUser();
        createMembershipRepository.create(community.getId(), user.getId(), role);
        return user;
    }

    /**
     * Other platform admins, such as the default one, would count too: their role is revoked inside the test's
     * transaction, which rolls it back.
     */
    private void revokeEveryOtherPlatformAdmin(User kept) {
        for (User other : getPlatformAdminsRepository.findAll()) {
            if (!other.getId().equals(kept.getId())) {
                managePlatformAdminRepository.revoke(UserId.of(other.getId()));
            }
        }
        assertThat(getPlatformAdminsRepository.countPlatformAdmins()).isEqualTo(1);
    }

    private ResultActions deregister(String session, String password) throws Exception {
        return mockMvc.perform(post(URL)
                .header(HttpHeaders.AUTHORIZATION, session)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("password", password))));
    }

    private ResultActions changeRole(String session, Community community, UUID userId) throws Exception {
        return mockMvc.perform(patch("/api/v1/communities/{communityId}/memberships/{userId}", community.getId(),
                        userId)
                .header(HttpHeaders.AUTHORIZATION, session)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("role", "COMMUNITY_MEMBER"))));
    }

    private String login(String personalId, String password) throws Exception {
        String response = mockMvc.perform(post("/api/v1/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("username", personalId,
                                "password", password))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + objectMapper.readTree(response).get("token").asText();
    }

    /**
     * The body of a refused login, without what changes from one response to the next.
     */
    private String loginRefusal(String personalId, String password) throws Exception {
        return withoutTrace(mockMvc.perform(post("/api/v1/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("username", personalId,
                                "password", password))))
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString());
    }

    private String withoutTrace(String body) throws Exception {
        ObjectNode node = (ObjectNode) objectMapper.readTree(body);
        node.remove("timestamp");
        node.remove("traceId");
        return node.toString();
    }

    private ResultActions currentUser(String session) throws Exception {
        return mockMvc.perform(get("/api/v1/users/current").header(HttpHeaders.AUTHORIZATION, session));
    }

    private Map<String, Object> account(UUID userId) {
        return jdbcTemplate.queryForMap("SELECT * FROM users WHERE id = ?", userId);
    }

    private List<Map<String, Object>> memberships(UUID userId) {
        return jdbcTemplate.queryForList("SELECT * FROM community_memberships WHERE user_id = ? ORDER BY id",
                userId);
    }

    private int tokens(UUID userId) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM one_time_token WHERE user_id = ?", Integer.class,
                userId);
    }
}
