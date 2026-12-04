package org.lucoenergia.conluz.infrastructure.admin.community.membership.register;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetupTest;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInfo;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.CreateMembershipRepository;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreatePasswordlessUserRepository;
import org.lucoenergia.conluz.infrastructure.admin.community.AccessClosedTestSupport;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.admin.user.get.GetUserRepository;
import org.lucoenergia.conluz.domain.admin.user.lock.LockUserRepository;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.ManagePlatformAdminRepository;
import org.lucoenergia.conluz.domain.admin.user.token.ConsumeOneTimeTokenService;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.UserPersonalId;
import org.lucoenergia.conluz.domain.shared.email.EmailSender;
import org.lucoenergia.conluz.infrastructure.admin.community.CommunityMembershipJpaRepository;
import org.lucoenergia.conluz.infrastructure.admin.community.MembershipStateTestSupport;
import org.lucoenergia.conluz.infrastructure.admin.user.auth.throttle.LogCapture;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;
import org.lucoenergia.conluz.infrastructure.shared.email.EmailDispatchTestSupport;
import org.lucoenergia.conluz.infrastructure.shared.email.ReceivedEmail;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Registering and inviting a member against the real database and an embedded SMTP server (#392).
 *
 * <p>Nothing runs in a test transaction: emails are handed over only once the request's transaction commits, and
 * concurrent registrations must see each other's rows. Every community and user a test creates or registers is
 * deleted afterwards. Every test also checks that no log line contains a token, its hash or an email address.</p>
 *
 * <p>The subclasses differ in the public web URL and the email sending switch they configure, which is why neither is
 * set here, and in the endpoint they exercise.</p>
 */
public abstract class BaseRegisterMemberTest extends BaseControllerTest {

    protected static final String PUBLIC_WEB_URL = "https://web.test";
    protected static final long DELIVERY_MILLIS = 10_000;

    private static final String EMBEDDED_SERVER_LOGGERS = "com.icegreen.greenmail";

    // Stopped with the JVM: the context, which outlives each test class, keeps sending to it
    protected static final GreenMail GREEN_MAIL = new GreenMail(ServerSetupTest.SMTP.dynamicPort());

    static {
        GREEN_MAIL.start();
    }

    @MockitoSpyBean
    protected EmailSender emailSender;
    @MockitoSpyBean
    protected GetUserRepository getUserRepository;
    // Declared here rather than where they are used, so that every subclass keeps sharing one context
    @MockitoSpyBean
    protected ConsumeOneTimeTokenService consumeOneTimeTokenService;
    @MockitoSpyBean
    protected LockUserRepository lockUserRepository;
    @Autowired
    protected CreateUserRepository createUserRepository;
    @Autowired
    protected CreateCommunityRepository createCommunityRepository;
    @Autowired
    protected CreateMembershipRepository createMembershipRepository;
    @Autowired
    protected CreatePasswordlessUserRepository createPasswordlessUserRepository;
    @Autowired
    protected ManagePlatformAdminRepository managePlatformAdminRepository;
    @Autowired
    protected CommunityMembershipJpaRepository membershipJpaRepository;
    @Autowired
    protected JdbcTemplate jdbcTemplate;

    private final List<UUID> communities = new CopyOnWriteArrayList<>();
    private final List<String> personalIds = new CopyOnWriteArrayList<>();
    private final List<String> secrets = new CopyOnWriteArrayList<>();
    protected LogCapture logs;

    @DynamicPropertySource
    static void mailProperties(DynamicPropertyRegistry registry) {
        registry.add("conluz.mail.host", () -> "127.0.0.1");
        registry.add("conluz.mail.port", () -> String.valueOf(GREEN_MAIL.getSmtp().getPort()));
        registry.add("conluz.mail.from-address", () -> "no-reply@conluz.test");
        // The embedded server speaks plain SMTP
        registry.add("conluz.mail.starttls", () -> "false");
    }

    @BeforeEach
    void startWithAnEmptyMailboxAndCaptureLogs(TestInfo testInfo) throws Exception {
        // Drained before purging, so that no email dispatched before this test can arrive after the purge (#571)
        EmailDispatchTestSupport.assertNothingLeftOver(emailSender, DELIVERY_MILLIS, nameOf(testInfo));
        GREEN_MAIL.purgeEmailFromAllMailboxes();
        clearInvocations(emailSender, consumeOneTimeTokenService, lockUserRepository);
        logs = LogCapture.ofRoot();
    }

    @AfterEach
    void noLogLineContainsASecret_andDeleteWhatWasCreated(TestInfo testInfo) {
        try {
            awaitEveryEmailHandedOver(testInfo);
            assertNoSecretIn(logs.all());
        } finally {
            logs.close();
            for (UUID community : communities) {
                jdbcTemplate.update("DELETE FROM supplies WHERE community_id = ?", community);
                jdbcTemplate.update("DELETE FROM community_memberships WHERE community_id = ?", community);
            }
            for (String personalId : personalIds) {
                jdbcTemplate.update("DELETE FROM community_memberships WHERE user_id IN "
                        + "(SELECT id FROM users WHERE personal_id = ?)", personalId);
                jdbcTemplate.update("DELETE FROM users WHERE personal_id = ?", personalId);
            }
            communities.forEach(id -> jdbcTemplate.update("DELETE FROM communities WHERE id = ?", id));
        }
    }

    // --- Fixtures, created the way production creates them ---

    protected Community newCommunity() {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        communities.add(community.getId());
        return community;
    }

    /**
     * An enabled account with a password and an email address, without memberships.
     */
    protected User newUser() {
        User user = UserMother.randomUser();
        user.enable();
        String rawPassword = user.getPassword();
        createUserRepository.create(user);
        personalIds.add(user.getPersonalId());
        remember(rawPassword);
        remember(user.getEmail());
        return user;
    }

    protected User memberOf(Community community, CommunityRole role) {
        User user = newUser();
        createMembershipRepository.create(community.getId(), user.getId(), role);
        return user;
    }

    /**
     * An access-closed membership (MEM-044): accepted, held by an account without a password, whose member record has
     * a contact email.
     */
    protected AccessClosedMember accessClosedMemberOf(Community community, CommunityRole role) {
        String personalId = UserMother.randomPersonalId();
        personalIds.add(personalId);
        remember(personalId);
        String fullName = "Closed " + UUID.randomUUID();
        String contactEmail = newEmail();
        UserId userId = AccessClosedTestSupport.createAccessClosedMembership(createPasswordlessUserRepository,
                createMembershipRepository, community.getId(), role, personalId, fullName, contactEmail);
        return new AccessClosedMember(userId.getId(), personalId, fullName, contactEmail);
    }

    protected record AccessClosedMember(UUID userId, String personalId, String fullName, String contactEmail) {
    }

    protected String loginAsAdminOf(Community community) throws Exception {
        return loginUser(memberOf(community, CommunityRole.COMMUNITY_ADMIN));
    }

    protected String loginAsPendingAdminOf(Community community) throws Exception {
        User admin = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        MembershipStateTestSupport.markPending(membershipJpaRepository, admin.getId(), community.getId());
        return loginUser(admin);
    }

    protected String loginAsDisabledAdminOf(Community community) throws Exception {
        User admin = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        MembershipStateTestSupport.markDisabled(membershipJpaRepository, admin.getId(), community.getId());
        return loginUser(admin);
    }

    protected String loginAsMemberOf(Community community) throws Exception {
        return loginUser(memberOf(community, CommunityRole.COMMUNITY_MEMBER));
    }

    protected String loginAsPlatformAdmin() throws Exception {
        return loginUser(newPlatformAdmin());
    }

    /**
     * A platform admin without memberships.
     */
    protected User newPlatformAdmin() {
        User admin = newUser();
        managePlatformAdminRepository.grant(UserId.of(admin.getId()));
        return admin;
    }

    /**
     * An account holding {@code personalId} as it is, created through the account creation that predates the check
     * of the identifier (#398), as accounts stored before it were created.
     */
    protected User accountWithPersonalId(String personalId) {
        User user = UserMother.randomUserWithPersonalId(personalId);
        user.enable();
        remember(user.getPassword());
        remember(user.getEmail());
        createUserRepository.create(user);
        personalIds.add(personalId);
        return user;
    }

    // --- Registering ---

    /**
     * A registration body with every field of the member record filled, and a fresh personal id and contact email.
     */
    protected Map<String, Object> newRecord() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("personalId", UserMother.randomPersonalId());
        body.put("fullName", "Lucía Pérez Gómez");
        body.put("memberNumber", 42);
        body.put("contactEmail", newEmail());
        body.put("address", "Calle Mayor 1, Luco");
        body.put("phoneNumber", "600000000");
        return body;
    }

    protected String newEmail() {
        String email = "member-" + UUID.randomUUID() + "@contact.test";
        remember(email);
        return email;
    }

    /**
     * Deletes the account with this normalised personal id, and its memberships, after the test: for accounts a
     * test creates other than through {@link #register}.
     */
    protected void deleteAfterwards(String personalId) {
        personalIds.add(personalId);
    }

    protected ResultActions register(String bearer, UUID communityId, Map<String, Object> body) throws Exception {
        if (body.get("personalId") instanceof String personalId) {
            personalIds.add(UserPersonalId.normalize(personalId));
        }
        return mockMvc.perform(post("/api/v1/communities/{communityId}/memberships/register", communityId)
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    /**
     * Registers a member with {@code body} and returns their user id.
     */
    protected UUID registered(String bearer, UUID communityId, Map<String, Object> body) throws Exception {
        String response = register(bearer, communityId, body)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(response).get("user").get("id").asText());
    }

    // --- Inviting a community admin ---

    /**
     * An admin invitation body with every field filled, and a fresh personal id and contact email.
     */
    protected Map<String, Object> newAdminRecord() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("personalId", UserMother.randomPersonalId());
        body.put("fullName", "Marta Ruiz Sanz");
        body.put("contactEmail", newEmail());
        body.put("phoneNumber", "611111111");
        return body;
    }

    protected ResultActions inviteAdmin(String bearer, UUID communityId, Map<String, Object> body) throws Exception {
        if (body.get("personalId") instanceof String personalId) {
            personalIds.add(UserPersonalId.normalize(personalId));
        }
        return mockMvc.perform(post("/api/v1/communities/{communityId}/admins/invite", communityId)
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    // --- Inviting ---

    protected ResultActions invite(String bearer, UUID communityId, UUID userId) throws Exception {
        return mockMvc.perform(post("/api/v1/communities/{communityId}/memberships/{userId}/invite",
                communityId, userId)
                .header(HttpHeaders.AUTHORIZATION, bearer));
    }

    // --- Rows ---

    protected Map<String, Object> accountRow(String personalId) {
        return jdbcTemplate.queryForMap("SELECT * FROM users WHERE personal_id = ?", personalId);
    }

    protected int accountCount(String personalId) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM users WHERE personal_id = ?", Integer.class,
                personalId);
    }

    protected Map<String, Object> membershipRow(String personalId, UUID communityId) {
        return jdbcTemplate.queryForMap("SELECT m.* FROM community_memberships m JOIN users u ON u.id = m.user_id "
                + "WHERE u.personal_id = ? AND m.community_id = ?", personalId, communityId);
    }

    protected int membershipCount(String personalId) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM community_memberships m JOIN users u "
                + "ON u.id = m.user_id WHERE u.personal_id = ?", Integer.class, personalId);
    }

    protected int tokenCount(String personalId) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM one_time_token t JOIN users u ON u.id = t.user_id "
                + "WHERE u.personal_id = ?", Integer.class, personalId);
    }

    protected List<Map<String, Object>> tokenRows(String personalId) {
        return jdbcTemplate.queryForList("SELECT t.* FROM one_time_token t JOIN users u ON u.id = t.user_id "
                + "WHERE u.personal_id = ?", personalId);
    }

    // --- Refusals ---

    /**
     * Asserts that no account was looked up with {@code personalId} once normalised.
     */
    protected void assertNotLookedUp(String personalId) {
        String normalised = UserPersonalId.normalize(personalId);
        verify(getUserRepository, never()).findByPersonalId(argThat((UserPersonalId id) ->
                id != null && normalised.equals(UserPersonalId.normalize(id.getPersonalId()))));
    }

    /**
     * An error response without its timestamp and trace id, which differ on every response.
     */
    protected JsonNode withoutTrace(String response) throws Exception {
        ObjectNode node = (ObjectNode) objectMapper.readTree(response);
        node.remove("timestamp");
        node.remove("traceId");
        return node;
    }

    // --- Emails ---

    /**
     * Waits for exactly {@code count} emails in all, and returns them.
     */
    protected MimeMessage[] awaitEmails(int count) {
        assertThat(GREEN_MAIL.waitForIncomingEmail(DELIVERY_MILLIS, count))
                .as("%d emails received", count)
                .isTrue();
        MimeMessage[] received = GREEN_MAIL.getReceivedMessages();
        assertThat(received).hasSize(count);
        return received;
    }

    /**
     * Waits for the emails the test dispatched to arrive, so that none arrives in the next test's mailbox: a change
     * to a community's admins hands over notifications a test may not wait for (#466). An email that was never
     * dispatched, because its transaction rolled back or the test made its sending fail, is not waited for. A test
     * that leaves an email undelivered fails itself (#571).
     */
    private void awaitEveryEmailHandedOver(TestInfo testInfo) {
        EmailDispatchTestSupport.assertDrained(emailSender, DELIVERY_MILLIS, nameOf(testInfo));
    }

    private static String nameOf(TestInfo testInfo) {
        return testInfo.getTestClass().map(Class::getSimpleName).orElse("") + " > " + testInfo.getDisplayName();
    }

    /**
     * The plain-text body of the email.
     */
    protected static String bodyOf(MimeMessage message) throws Exception {
        return ReceivedEmail.textOf(message);
    }

    // --- Secrets ---

    protected void remember(String secret) {
        secrets.add(secret);
        secrets.add(sha256(secret));
    }

    protected void assertNoSecretIn(String text) {
        for (String secret : secrets) {
            assertThat(text).doesNotContain(secret);
        }
    }

    private void assertNoSecretIn(List<ILoggingEvent> events) {
        for (ILoggingEvent event : events) {
            // The embedded SMTP server logs what it receives; it is not the application
            if (event.getLoggerName().startsWith(EMBEDDED_SERVER_LOGGERS)) {
                continue;
            }
            List<String> texts = new ArrayList<>();
            texts.add(event.getFormattedMessage());
            if (event.getThrowableProxy() != null) {
                texts.add(ThrowableProxyUtil.asString(event.getThrowableProxy()));
            }
            for (String text : texts) {
                for (String secret : secrets) {
                    assertThat(text)
                            .as("a line logged by %s", event.getLoggerName())
                            .doesNotContain(secret);
                }
            }
        }
    }

    protected static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
