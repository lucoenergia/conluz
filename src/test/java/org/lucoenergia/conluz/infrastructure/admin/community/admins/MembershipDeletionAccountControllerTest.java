package org.lucoenergia.conluz.infrastructure.admin.community.admins;

import ch.qos.logback.classic.spi.ILoggingEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyService;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.invitation.CreatePlatformAdminInvitationRepository;
import org.lucoenergia.conluz.domain.admin.user.token.CreateOneTimeTokenService;
import org.lucoenergia.conluz.domain.admin.user.token.OneTimeTokenPurpose;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.UserPersonalId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;

/**
 * Deleting a membership deletes the account left with no membership, unless it is a platform admin or owns a supply
 * (MEM-040), and nobody can tell from the outcome which happened.
 */
class MembershipDeletionAccountControllerTest extends BaseCommunityAdminTest {

    @Autowired
    private CreateOneTimeTokenService createOneTimeTokenService;
    @Autowired
    private CreatePlatformAdminInvitationRepository createPlatformAdminInvitationRepository;
    @Autowired
    private CreateSupplyService createSupplyService;

    @Test
    @DisplayName("MEM-040 deleting the last membership of an account deletes the account, its tokens and its pending "
            + "platform-admin invitation")
    void deletingTheLastMembershipDeletesTheAccount() throws Exception {
        Community community = newCommunity();
        String admin = loginAsAdminOf(community);
        User member = memberOf(community, CommunityRole.COMMUNITY_MEMBER);
        createOneTimeTokenService.issue(UserId.of(member.getId()), OneTimeTokenPurpose.PASSWORD_RESET);
        invitedToThePlatform(member);

        MockHttpServletResponse response = remove(admin, community, member);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(count("SELECT count(*) FROM community_memberships WHERE user_id = ?", member.getId())).isZero();
        assertThat(count("SELECT count(*) FROM users WHERE id = ?", member.getId())).isZero();
        assertThat(count("SELECT count(*) FROM one_time_token WHERE user_id = ?", member.getId())).isZero();
        assertThat(count("SELECT count(*) FROM platform_admin_invitation WHERE user_id = ?", member.getId())).isZero();
    }

    @Test
    @DisplayName("MEM-040 an account that keeps another membership is kept, and the response, the log lines and the "
            + "notifications are the same as when the account is deleted")
    void theOutcomeIsTheSameWhetherOrNotTheAccountIsDeleted() throws Exception {
        Outcome deleted = removeAnAdmin(false);
        Outcome kept = removeAnAdmin(true);

        assertThat(count("SELECT count(*) FROM users WHERE id = ?", deleted.target())).isZero();
        assertThat(count("SELECT count(*) FROM users WHERE id = ?", kept.target())).isOne();
        assertThat(count("SELECT count(*) FROM community_memberships WHERE user_id = ?", kept.target())).isOne();
        assertThat(kept.status()).isEqualTo(deleted.status()).isEqualTo(200);
        assertThat(kept.body()).isEqualTo(deleted.body());
        assertThat(kept.logLines()).isEqualTo(deleted.logLines()).isNotEmpty();
        assertThat(kept.notifications()).isEqualTo(deleted.notifications()).hasSize(2);
    }

    @Test
    @DisplayName("MEM-040 a platform admin whose last membership is deleted keeps the account and the role")
    void aPlatformAdminKeepsTheAccountAndTheRole() throws Exception {
        Community community = newCommunity();
        String admin = loginAsAdminOf(community);
        User platformAdmin = newPlatformAdmin();
        createMembershipRepository.create(community.getId(), platformAdmin.getId(), CommunityRole.COMMUNITY_MEMBER);

        assertThat(remove(admin, community, platformAdmin).getStatus()).isEqualTo(200);

        assertThat(count("SELECT count(*) FROM community_memberships WHERE user_id = ?", platformAdmin.getId()))
                .isZero();
        assertThat(count("SELECT count(*) FROM users WHERE id = ? AND is_platform_admin", platformAdmin.getId()))
                .isOne();
    }

    @Test
    @DisplayName("MEM-040 an account that owns a supply in another community keeps that membership and the account")
    void anAccountOwningASupplyElsewhereIsKept() throws Exception {
        Community community = newCommunity();
        Community other = newCommunity();
        String admin = loginAsAdminOf(community);
        User member = memberOf(community, CommunityRole.COMMUNITY_MEMBER);
        createMembershipRepository.create(other.getId(), member.getId(), CommunityRole.COMMUNITY_MEMBER);
        createSupplyService.create(SupplyMother.random(member).withCode(SupplyMother.randomCups()).build(),
                UserPersonalId.of(member.getPersonalId()), other.getId());

        assertThat(remove(admin, community, member).getStatus()).isEqualTo(200);

        assertThat(count("SELECT count(*) FROM users WHERE id = ?", member.getId())).isOne();
        assertThat(count("SELECT count(*) FROM community_memberships WHERE user_id = ? AND community_id = ?",
                member.getId(), other.getId())).isOne();
    }

    private record Outcome(UUID target, int status, String body, List<String> logLines, List<String> notifications) {
    }

    /**
     * A community admin removes another admin of the community, who also has a membership in a second community or
     * not. Every value that differs between two runs (ids, names, addresses) is replaced by a placeholder, so what
     * remains is what a caller or a recipient could tell apart.
     */
    private Outcome removeAnAdmin(boolean memberElsewhere) throws Exception {
        Community community = newCommunity();
        User actor = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        User otherAdmin = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        User target = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        if (memberElsewhere) {
            createMembershipRepository.create(newCommunity().getId(), target.getId(), CommunityRole.COMMUNITY_MEMBER);
        }
        String bearer = loginUser(actor);
        nextAdminChangeNotifications();
        logs.clear();

        MockHttpServletResponse response = remove(bearer, community, target);

        Map<String, String> placeholders = new LinkedHashMap<>();
        placeholders.put(community.getId().toString(), "<community>");
        placeholders.put(community.getName(), "<community name>");
        for (Map.Entry<String, User> person : Map.of("actor", actor, "other", otherAdmin, "target", target)
                .entrySet()) {
            User user = person.getValue();
            placeholders.put(user.getId().toString(), "<" + person.getKey() + ">");
            placeholders.put(user.getFullName(), "<" + person.getKey() + " name>");
            placeholders.put(user.getEmail(), "<" + person.getKey() + " email>");
        }
        List<String> logLines = logs.all().stream()
                .filter(event -> event.getLoggerName().startsWith("org.lucoenergia"))
                .map(ILoggingEvent::getFormattedMessage)
                .map(line -> replace(line, placeholders))
                .toList();
        List<String> notifications = nextAdminChangeNotifications().stream()
                .map(email -> replace(email.recipient() + "\n" + email.subject() + "\n" + email.body(), placeholders))
                .sorted()
                .toList();
        return new Outcome(target.getId(), response.getStatus(), response.getContentAsString(), logLines,
                notifications);
    }

    private static String replace(String text, Map<String, String> placeholders) {
        String result = text;
        for (Map.Entry<String, String> placeholder : placeholders.entrySet()) {
            result = result.replace(placeholder.getKey(), placeholder.getValue());
        }
        return result;
    }

    private void invitedToThePlatform(User user) {
        User platformAdmin = newPlatformAdmin();
        createPlatformAdminInvitationRepository.create(UUID.randomUUID(), UserId.of(user.getId()), user.getEmail(),
                user.getFullName(), UserId.of(platformAdmin.getId()), Instant.now(), "f".repeat(64));
    }

    private MockHttpServletResponse remove(String bearer, Community community, User user) throws Exception {
        return mockMvc.perform(delete("/api/v1/communities/{communityId}/memberships/{userId}", community.getId(),
                        user.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andReturn().getResponse();
    }

    private int count(String sql, Object... parameters) {
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, parameters);
        return count == null ? 0 : count;
    }
}
