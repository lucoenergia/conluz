package org.lucoenergia.conluz.infrastructure.admin.community.membership.accept;

import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.auth.AuthRepository;
import org.lucoenergia.conluz.domain.admin.user.auth.Token;
import org.lucoenergia.conluz.domain.shared.email.Email;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * What a deregistration commits: the notice to the other admins, and the way back through an invitation (ACC-025,
 * ADR-0009 §4).
 */
class DeregisteredMemberControllerTest extends BaseInvitationAcceptanceTest {

    @Autowired
    private AuthRepository authRepository;

    private final List<String> blacklistedSessions = new ArrayList<>();

    /**
     * Deregistering blacklists the session it was called with. No port deletes one blacklisted token: production only
     * deletes the expired ones, so the row is deleted with SQL.
     */
    @AfterEach
    void deleteTheBlacklistedTokens() {
        for (String session : blacklistedSessions) {
            authRepository.getJtiFromToken(Token.of(session.substring("Bearer ".length())))
                    .ifPresent(jti -> jdbcTemplate.update("DELETE FROM blacklisted_token WHERE jti = ?", jti));
        }
    }

    @Test
    @DisplayName("MEM-035 an active admin's deregistration is told to the other active admins of each of their "
            + "communities, and to nobody else")
    void anActiveAdminsDeregistration_isToldToTheOtherActiveAdmins() throws Exception {
        Community administered = newCommunity();
        Community alsoAdministered = newCommunity();
        Community joined = newCommunity();
        User leaving = memberOf(administered, CommunityRole.COMMUNITY_ADMIN);
        createMembershipRepository.create(alsoAdministered.getId(), leaving.getId(), CommunityRole.COMMUNITY_ADMIN);
        createMembershipRepository.create(joined.getId(), leaving.getId(), CommunityRole.COMMUNITY_MEMBER);
        User peer = memberOf(administered, CommunityRole.COMMUNITY_ADMIN);
        User otherPeer = memberOf(alsoAdministered, CommunityRole.COMMUNITY_ADMIN);
        AccessClosedMember closedPeer = accessClosedMemberOf(administered, CommunityRole.COMMUNITY_ADMIN);
        User member = memberOf(administered, CommunityRole.COMMUNITY_MEMBER);
        User joinedAdmin = memberOf(joined, CommunityRole.COMMUNITY_ADMIN);
        nextAdminChangeNotifications();
        awaitNextEmailsHandedOver();

        deregister(login(leaving), leaving.getPassword()).andExpect(status().isNoContent());

        List<Email> notifications = nextAdminChangeNotifications();
        assertThat(recipients(notifications)).containsExactlyInAnyOrder(peer.getEmail(), otherPeer.getEmail())
                .doesNotContain(leaving.getEmail(), closedPeer.contactEmail(), member.getEmail(),
                        joinedAdmin.getEmail());
        assertThat(bodyTo(notifications, peer.getEmail())).contains(leaving.getFullName()
                + " se ha dado de baja de Conluz y ya no puede entrar, aunque sigue siendo administrador de "
                + administered.getName() + ". Puedes enviarle una invitación para que vuelva a entrar.");
        assertThat(bodyTo(notifications, otherPeer.getEmail())).contains(alsoAdministered.getName());
        awaitNextEmailsHandedOver();
    }

    @Test
    @DisplayName("MEM-035 an admin who deregistered is told to the other admins as invited back when invited, resent "
            + "the invitation and accepting it, not as a new admin")
    void anAdminInvitedBack_isToldAsInvitedBack() throws Exception {
        Community community = newCommunity();
        User returning = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        User inviting = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        User watching = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        deregister(login(returning), returning.getPassword()).andExpect(status().isNoContent());
        String invitingSession = bearerOf(login(inviting.getPersonalId(), inviting.getPassword()));
        awaitNextEmailsHandedOver();
        nextAdminChangeNotifications();

        invite(invitingSession, community.getId(), returning.getId()).andExpect(status().isOk());
        List<Email> invited = nextAdminChangeNotifications();
        assertThat(recipients(invited)).containsExactly(watching.getEmail());
        assertThat(bodyTo(invited, watching.getEmail())).contains(inviting.getFullName() + " ha enviado a "
                + returning.getFullName() + " una invitación para que vuelva a entrar en Conluz y administre de nuevo "
                + community.getName() + ".");
        awaitEmailTo(returning.getEmail());

        resend(invitingSession, community.getId(), returning.getId()).andExpect(status().isOk());
        List<Email> resent = nextAdminChangeNotifications();
        assertThat(bodyTo(resent, watching.getEmail())).contains(inviting.getFullName() + " ha vuelto a enviar a "
                + returning.getFullName() + " la invitación para que vuelva a entrar en Conluz y administre de nuevo "
                + community.getName() + ".");
        String token = tokenFrom(awaitEmailTo(returning.getEmail()));

        accept(token, newPassword(), "192.0.2.42").andExpect(status().isNoContent());
        List<Email> accepted = nextAdminChangeNotifications();
        assertThat(recipients(accepted)).containsExactlyInAnyOrder(inviting.getEmail(), watching.getEmail());
        assertThat(bodyTo(accepted, watching.getEmail())).contains(returning.getFullName()
                + " ha vuelto a entrar en Conluz y administra de nuevo " + community.getName() + ".");
        awaitNextEmailsHandedOver();
    }

    @Test
    @DisplayName("MEM-035 a member's deregistration is told to nobody")
    void aMembersDeregistration_isToldToNobody() throws Exception {
        Community community = newCommunity();
        memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        User member = memberOf(community, CommunityRole.COMMUNITY_MEMBER);
        nextAdminChangeNotifications();
        awaitNextEmailsHandedOver();

        deregister(login(member), member.getPassword()).andExpect(status().isNoContent());

        assertThat(nextAdminChangeNotifications()).isEmpty();
    }

    @Test
    @DisplayName("MEM-016 a deregistered member invited back accepts with a new password, takes the record's contact "
            + "email as the account email, keeps when each membership was accepted, and logs in again")
    void aDeregisteredMember_isInvitedBack_andLogsInAgain() throws Exception {
        Community community = newCommunity();
        Community other = newCommunity();
        String adminSession = loginAsAdminOf(community);
        User member = memberOf(community, CommunityRole.COMMUNITY_MEMBER);
        createMembershipRepository.create(other.getId(), member.getId(), CommunityRole.COMMUNITY_MEMBER);
        Instant acceptedAt = acceptedAt(member.getPersonalId(), community.getId());
        Map<String, Object> otherMembership = membershipRow(member.getPersonalId(), other.getId());
        deregister(login(member), member.getPassword()).andExpect(status().isNoContent());
        assertThat(accountRow(member.getPersonalId()).get("email")).isNull();
        clock.advance(Duration.ofHours(1));

        invite(adminSession, community.getId(), member.getId()).andExpect(status().isOk());
        MimeMessage email = awaitEmailTo(member.getEmail());
        assertThat(email.getSubject()).isEqualTo("Vuelve a entrar en Conluz");
        String password = newPassword();
        accept(tokenFrom(email), password, "192.0.2.41").andExpect(status().isNoContent());

        Map<String, Object> account = accountRow(member.getPersonalId());
        assertThat(account.get("email")).isEqualTo(member.getEmail());
        assertThat(account.get("password")).isNotNull();
        assertThat(acceptedAt(member.getPersonalId(), community.getId())).isEqualTo(acceptedAt);
        assertThat(membershipRow(member.getPersonalId(), other.getId())).isEqualTo(otherMembership);
        String session = bearerOf(login(member.getPersonalId(), password));
        community(session, community.getId()).andExpect(status().isOk());
        community(session, other.getId()).andExpect(status().isOk());
    }

    private String login(User user) throws Exception {
        String session = bearerOf(login(user.getPersonalId(), user.getPassword()));
        blacklistedSessions.add(session);
        return session;
    }

    private ResultActions deregister(String session, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/users/current/deregister")
                .header(HttpHeaders.AUTHORIZATION, session)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("password", password))));
    }
}
