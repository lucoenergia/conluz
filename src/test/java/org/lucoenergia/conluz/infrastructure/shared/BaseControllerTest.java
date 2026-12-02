package org.lucoenergia.conluz.infrastructure.shared;

import java.util.List;
import java.util.ArrayList;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.ManagePlatformAdminRepository;
import org.junit.jupiter.api.AfterEach;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.membership.CreateMembershipRepository;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.auth.throttle.AuthenticationThrottleService;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.infrastructure.admin.config.init.InitBody;
import org.lucoenergia.conluz.infrastructure.admin.user.UserEntity;
import org.lucoenergia.conluz.infrastructure.admin.user.UserRepository;
import org.lucoenergia.conluz.infrastructure.admin.user.auth.throttle.AuthenticationThrottleCounters;
import org.lucoenergia.conluz.infrastructure.shared.time.MutableClock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.lucoenergia.conluz.domain.admin.user.DefaultUserAdminMother.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public class BaseControllerTest extends BaseIntegrationTest {

    @Autowired
    protected MockMvc mockMvc;
    @Autowired
    protected ObjectMapper objectMapper;
    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateMembershipRepository createMembershipRepository;
    @Autowired
    protected MutableClock clock;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private AuthenticationThrottleService authenticationThrottleService;
    @Autowired
    private ManagePlatformAdminRepository managePlatformAdminRepository;

    private final List<UserId> newPlatformAdmins = new ArrayList<>();

    /**
     * Moves the application clock forwards to {@code instant}. Unlike {@link #travelTo}, it never moves it back, so
     * no failed-attempt window can be left open.
     */
    protected void advanceTo(Instant instant) {
        Duration ahead = Duration.between(clock.instant(), instant);
        if (ahead.isNegative()) {
            throw new IllegalArgumentException(instant + " is before the clock, at " + clock.instant());
        }
        clock.advance(ahead);
    }

    /**
     * The start of a whole second at least one second ahead of the clock, so that a test can place events before it
     * and at fractions of it, which a token's {@code iat} cannot tell apart.
     */
    protected Instant aComingSecond() {
        return clock.instant().truncatedTo(ChronoUnit.SECONDS).plusSeconds(2);
    }

    /**
     * Moves the application clock to {@code instant}, which may be in its past, until the end of the test. The
     * failed-attempt counters are cleared on every move: a window opened at a later instant would otherwise stay
     * open after the clock went back. The next test starts at the usual instant again.
     */
    protected void travelTo(Instant instant) {
        clock.setInstant(instant);
        AuthenticationThrottleCounters.clearAll(authenticationThrottleService);
    }

    protected MvcResult init() throws Exception {

        InitBody body = new InitBody();
        InitBody.CreateDefaultAdminUserBody createDefaultAdminUserBody = new InitBody.CreateDefaultAdminUserBody();
        createDefaultAdminUserBody.setPersonalId(PERSONAL_ID);
        createDefaultAdminUserBody.setPassword(PASSWORD);
        createDefaultAdminUserBody.setFullName(FULL_NAME);
        createDefaultAdminUserBody.setAddress(ADDRESS);
        createDefaultAdminUserBody.setEmail(EMAIL);
        body.setDefaultAdminUser(createDefaultAdminUserBody);

        String bodyAsString = objectMapper.writeValueAsString(body);

        return mockMvc.perform(post("/api/v1/init")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyAsString))
                .andDo(print())
                .andReturn();
    }

    /**
     * Initialises the default platform admin and logs in as them. Only for a {@code @Transactional} test, which rolls
     * the admin back: a test that commits uses {@link #loginAsNewPlatformAdmin} instead.
     */
    protected String loginAsDefaultPlatformAdmin() throws Exception {

        // Initialize default platform admin user
        init();

        // Login to get the JWT token
        String loginBody = "{\"username\": \"" + PERSONAL_ID + "\",\"password\": \"" + PASSWORD + "\"}";

        MvcResult loginResult = mockMvc.perform(post("/api/v1/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andDo(print())
                .andExpect(status().isOk())
                .andReturn();

        String loginResponse = loginResult.getResponse().getContentAsString();
        // Parse JSON string into JsonNode
        String token = objectMapper.readTree(loginResponse).get("token").asText();

        return "Bearer " + token;
    }

    /**
     * Creates an enabled platform admin of the test's own, without memberships, and returns their bearer token. The
     * role is revoked after the test. Unlike {@link #loginAsDefaultPlatformAdmin}, it can be used by a test that is
     * not {@code @Transactional}: the default admin has a fixed personal ID, so a committed one makes every later
     * test that creates it fail ({@link CommittedDataGuard}).
     */
    protected String loginAsNewPlatformAdmin() throws Exception {
        User platformAdmin = UserMother.randomUser();
        platformAdmin.enable();
        createUserRepository.create(platformAdmin);
        managePlatformAdminRepository.grant(UserId.of(platformAdmin.getId()));
        newPlatformAdmins.add(UserId.of(platformAdmin.getId()));
        return loginUser(platformAdmin);
    }

    @AfterEach
    void revokeTheNewPlatformAdmins() {
        newPlatformAdmins.forEach(managePlatformAdminRepository::revoke);
        newPlatformAdmins.clear();
    }

    protected String loginAsPartner() throws Exception {

        // Create a user with PARTNER role
        User defaultPartnerUser = UserMother.randomUser();
        defaultPartnerUser.enable();
        createUserRepository.create(defaultPartnerUser);

        return loginUser(defaultPartnerUser);
    }

    /**
     * Creates an enabled user who is a {@code COMMUNITY_ADMIN} of the given community and returns
     * their bearer token. Useful for tests that exercise endpoints scoped to a community admin.
     */
    protected String loginAsCommunityAdmin(UUID communityId) throws Exception {
        User communityAdmin = UserMother.randomUser();
        communityAdmin.enable();
        createUserRepository.create(communityAdmin);
        createMembershipRepository.create(communityId, communityAdmin.getId(), CommunityRole.COMMUNITY_ADMIN);
        return loginUser(communityAdmin);
    }

    /**
     * Creates an enabled user who is a {@code COMMUNITY_MEMBER} (regular, non-admin member) of the
     * given community and returns their bearer token. Useful for tests that exercise endpoints any
     * community member may access.
     */
    protected String loginAsCommunityMember(UUID communityId) throws Exception {
        User communityMember = UserMother.randomUser();
        communityMember.enable();
        createUserRepository.create(communityMember);
        createMembershipRepository.create(communityId, communityMember.getId(), CommunityRole.COMMUNITY_MEMBER);
        return loginUser(communityMember);
    }

    /**
     * Creates an enabled {@code COMMUNITY_MEMBER} of the given community who must change their password (#342), and
     * returns them with their raw password, ready for {@link #loginUser}. The other helpers create users who need
     * not, so only the tests that ask for this one meet the refusal.
     */
    protected User createCommunityMemberWhoMustChangePassword(UUID communityId) {
        return createUserWhoMustChangePassword(communityId, CommunityRole.COMMUNITY_MEMBER);
    }

    /**
     * Like {@link #createCommunityMemberWhoMustChangePassword}, for a {@code COMMUNITY_ADMIN}.
     */
    protected User createCommunityAdminWhoMustChangePassword(UUID communityId) {
        return createUserWhoMustChangePassword(communityId, CommunityRole.COMMUNITY_ADMIN);
    }

    /**
     * Initialises the default platform admin, as {@link #loginAsDefaultPlatformAdmin} does, and flags them as having
     * to change their password (#342). Log in with {@code DefaultUserAdminMother}'s credentials.
     */
    protected void initDefaultPlatformAdminWhoMustChangePassword() throws Exception {
        init();
        UserEntity admin = userRepository.findByPersonalId(PERSONAL_ID).orElseThrow();
        admin.setMustChangePassword(true);
        userRepository.saveAndFlush(admin);
    }

    private User createUserWhoMustChangePassword(UUID communityId, CommunityRole role) {
        User user = UserMother.randomUser();
        user.enable();
        user.requirePasswordChange();
        createUserRepository.create(user);
        createMembershipRepository.create(communityId, user.getId(), role);
        return user;
    }

    protected String loginUser(User user) throws Exception {

        // Login as the partner user
        String loginBody = "{\"username\": \"" + user.getPersonalId() + "\",\"password\": \"" + user.getPassword() + "\"}";
        String partnerToken = mockMvc.perform(post("/api/v1/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        // Extract token from response
        return "Bearer " + objectMapper.readTree(partnerToken).get("token").asText();
    }
}
