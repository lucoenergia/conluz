package org.lucoenergia.conluz.infrastructure.admin.community.membership.accept;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.infrastructure.shared.email.ReceivedEmail;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A community invites back a member who closed their own access to the platform: an accepted membership whose account
 * has no password (ADR-0009 §4, #674).
 */
class AccessClosedInvitationControllerTest extends BaseInvitationAcceptanceTest {

    private static final String BACK_SUBJECT = "Vuelve a entrar en Conluz";

    // --- Sending ---

    @Test
    @DisplayName("MEM-009 an access-closed membership with no link is sent one at its contact email, inviting the "
            + "person back rather than to join")
    void anAccessClosedMembership_isInvitedBack() throws Exception {
        Community community = newCommunity();
        String bearer = loginAsAdminOf(community);
        AccessClosedMember closed = accessClosedMemberOf(community, CommunityRole.COMMUNITY_MEMBER);

        invite(bearer, community.getId(), closed.userId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invitedAt").value(clock.instant().toString()));

        MimeMessage email = awaitEmailTo(closed.contactEmail());
        assertThat(email.getAllRecipients()).containsExactly(new InternetAddress(closed.contactEmail()));
        assertIsTheBackInvitation(email, community);
        String token = tokenFrom(email);
        List<Map<String, Object>> tokens = tokenRows(closed.personalId());
        assertThat(tokens).hasSize(1);
        assertThat(tokens.get(0).get("purpose")).isEqualTo("INVITATION");
        assertThat(tokens.get(0).get("token_hash")).isEqualTo(sha256(token));
        assertThat(((Timestamp) membershipRow(closed.personalId(), community.getId()).get("invited_at"))
                .toInstant()).isEqualTo(clock.instant());
    }

    @Test
    @DisplayName("EML-001 the invitation back is multipart/alternative, plain text then HTML, both UTF-8, both "
            + "carrying the link, which the HTML shows as a button")
    void theInvitationBackIsTextAndHtml_bothWithTheLink() throws Exception {
        Community community = newCommunity();
        String bearer = loginAsAdminOf(community);
        AccessClosedMember closed = accessClosedMemberOf(community, CommunityRole.COMMUNITY_MEMBER);

        invite(bearer, community.getId(), closed.userId()).andExpect(status().isOk());

        MimeMessage email = awaitEmailTo(closed.contactEmail());
        assertThat(email.getContentType()).startsWith("multipart/alternative");
        // Each part is checked to be of its type, in its position, in UTF-8
        String link = PUBLIC_WEB_URL + "/accept-invitation#" + tokenFrom(email);
        assertThat(ReceivedEmail.textOf(email)).contains("Crea una contraseña nueva con este enlace:\n" + link + "\n");
        assertThat(ReceivedEmail.htmlOf(email))
                .containsPattern("<a href=\"" + Pattern.quote(link) + "\"[^>]*>Crear contraseña nueva</a>")
                .contains(">" + link + "</a>");
    }

    @Test
    @DisplayName("MEM-009 a pending membership is still sent the invitation to join, while an access-closed one of the "
            + "same community is invited back")
    void aPendingMembership_keepsTheInvitationToJoin() throws Exception {
        Community community = newCommunity();
        String bearer = loginAsAdminOf(community);
        Map<String, Object> record = newRecord();
        UUID pending = registered(bearer, community.getId(), record);
        AccessClosedMember closed = accessClosedMemberOf(community, CommunityRole.COMMUNITY_MEMBER);

        invite(bearer, community.getId(), pending).andExpect(status().isOk());
        invite(bearer, community.getId(), closed.userId()).andExpect(status().isOk());

        MimeMessage[] emails = awaitNextEmails(2);
        assertThat(emailTo(emails, (String) record.get("contactEmail")).getSubject())
                .isEqualTo("Te han invitado a " + community.getName() + " en Conluz");
        assertIsTheBackInvitation(emailTo(emails, closed.contactEmail()), community);
    }

    @Test
    @DisplayName("MEM-009 an access-closed membership whose link can still be used is answered 409 as already "
            + "invited, and nothing more is issued or sent")
    void anAccessClosedMembershipWithALink_isAnsweredAsAlreadyInvited() throws Exception {
        Community community = newCommunity();
        String bearer = loginAsAdminOf(community);
        AccessClosedMember closed = accessClosedMemberOf(community, CommunityRole.COMMUNITY_MEMBER);
        invite(bearer, community.getId(), closed.userId()).andExpect(status().isOk());
        awaitEmailTo(closed.contactEmail());
        Map<String, Object> membershipBefore = membershipRow(closed.personalId(), community.getId());
        List<Map<String, Object>> tokensBefore = tokenRows(closed.personalId());
        clearInvocations(emailSender);

        invite(bearer, community.getId(), closed.userId())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("MEMBERSHIP_ALREADY_INVITED"));

        assertThat(membershipRow(closed.personalId(), community.getId())).isEqualTo(membershipBefore);
        assertThat(tokenRows(closed.personalId())).isEqualTo(tokensBefore);
        verify(emailSender, never()).send(any());
    }

    @Test
    @DisplayName("MEM-009 an access-closed membership whose link was revoked is sent a new one")
    void anAccessClosedMembershipWhoseLinkWasRevoked_isSentANewOne() throws Exception {
        Community community = newCommunity();
        String bearer = loginAsAdminOf(community);
        AccessClosedMember closed = accessClosedMemberOf(community, CommunityRole.COMMUNITY_MEMBER);
        invite(bearer, community.getId(), closed.userId()).andExpect(status().isOk());
        awaitEmailTo(closed.contactEmail());
        revoke(bearer, community.getId(), closed.userId()).andExpect(status().isOk());

        invite(bearer, community.getId(), closed.userId()).andExpect(status().isOk());

        assertIsTheBackInvitation(awaitEmailTo(closed.contactEmail()), community);
        assertThat(activeTokens(closed.personalId())).isEqualTo(1);
    }

    @Test
    @DisplayName("MEM-009 an accepted membership whose account has a password is still answered 409 as an existing "
            + "one, by sending and by resending")
    void anAcceptedMembershipWithAPassword_isStillAnExistingOne() throws Exception {
        Community community = newCommunity();
        String bearer = loginAsAdminOf(community);
        User member = memberOf(community, CommunityRole.COMMUNITY_MEMBER);

        invite(bearer, community.getId(), member.getId())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("MEMBERSHIP_ALREADY_EXISTS"));
        resend(bearer, community.getId(), member.getId())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("MEMBERSHIP_ALREADY_EXISTS"));

        assertThat(tokenCount(member.getPersonalId())).isZero();
        verify(emailSender, never()).send(any());
    }

    // --- Resending ---

    @Test
    @DisplayName("MEM-010 resending an access-closed membership's invitation replaces its link and invites back")
    void resendingAnAccessClosedMembership_replacesTheLink() throws Exception {
        Community community = newCommunity();
        String bearer = loginAsAdminOf(community);
        AccessClosedMember closed = accessClosedMemberOf(community, CommunityRole.COMMUNITY_MEMBER);
        invite(bearer, community.getId(), closed.userId()).andExpect(status().isOk());
        String first = tokenFrom(awaitEmailTo(closed.contactEmail()));

        resend(bearer, community.getId(), closed.userId()).andExpect(status().isOk());

        MimeMessage email = awaitEmailTo(closed.contactEmail());
        assertIsTheBackInvitation(email, community);
        String second = tokenFrom(email);
        assertThat(second).isNotEqualTo(first);
        assertThat(activeTokens(closed.personalId())).isEqualTo(1);
        inspect(first, "192.0.2.31").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("MEMBERSHIP_INVITATION_TOKEN_INVALID"));
        inspect(second, "192.0.2.31").andExpect(status().isOk());
    }

    @Test
    @DisplayName("MEM-010 an access-closed membership is sent at most 4 invitations in 24 hours, the first included")
    void anAccessClosedMembership_isHeldToTheResendLimit() throws Exception {
        Community community = newCommunity();
        String bearer = loginAsAdminOf(community);
        AccessClosedMember closed = accessClosedMemberOf(community, CommunityRole.COMMUNITY_MEMBER);
        invite(bearer, community.getId(), closed.userId()).andExpect(status().isOk());
        for (int i = 0; i < 3; i++) {
            resend(bearer, community.getId(), closed.userId()).andExpect(status().isOk());
        }
        awaitNextEmails(4);
        clearInvocations(emailSender);

        resend(bearer, community.getId(), closed.userId())
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errors[0].code").value("MEMBERSHIP_INVITATION_RESEND_LIMIT_REACHED"));

        verify(emailSender, never()).send(any());
    }

    @Test
    @DisplayName("MEM-010 an access-closed membership never invited is answered 409 as not invited when resent")
    void resendingAnAccessClosedMembershipNeverInvited_isRefused() throws Exception {
        Community community = newCommunity();
        AccessClosedMember closed = accessClosedMemberOf(community, CommunityRole.COMMUNITY_MEMBER);

        resend(loginAsAdminOf(community), community.getId(), closed.userId())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("MEMBERSHIP_NOT_INVITED"));

        assertThat(tokenCount(closed.personalId())).isZero();
        verify(emailSender, never()).send(any());
    }

    @Test
    @DisplayName("MEM-025 a disabled access-closed membership is not sent nor resent an invitation")
    void aDisabledAccessClosedMembership_isNotInvited() throws Exception {
        Community community = newCommunity();
        String bearer = loginAsAdminOf(community);
        AccessClosedMember closed = accessClosedMemberOf(community, CommunityRole.COMMUNITY_MEMBER);
        invite(bearer, community.getId(), closed.userId()).andExpect(status().isOk());
        awaitEmailTo(closed.contactEmail());
        disable(bearer, community.getId(), closed.userId()).andExpect(status().isOk());
        clearInvocations(emailSender);

        invite(bearer, community.getId(), closed.userId())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("MEMBERSHIP_DISABLED"));
        resend(bearer, community.getId(), closed.userId())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("MEMBERSHIP_DISABLED"));

        assertThat(activeTokens(closed.personalId())).isZero();
        verify(emailSender, never()).send(any());
    }

    // --- Withdrawing the link ---

    @Test
    @DisplayName("MEM-011 revoking an access-closed membership's invitation withdraws its link and keeps it accepted")
    void revokingAnAccessClosedMembershipsInvitation_withdrawsTheLink() throws Exception {
        Community community = newCommunity();
        String bearer = loginAsAdminOf(community);
        AccessClosedMember closed = accessClosedMemberOf(community, CommunityRole.COMMUNITY_MEMBER);
        Instant acceptedAt = acceptedAt(closed.personalId(), community.getId());
        invite(bearer, community.getId(), closed.userId()).andExpect(status().isOk());
        String token = tokenFrom(awaitEmailTo(closed.contactEmail()));

        revoke(bearer, community.getId(), closed.userId()).andExpect(status().isOk());

        assertThat(activeTokens(closed.personalId())).isZero();
        assertThat(acceptedAt(closed.personalId(), community.getId())).isEqualTo(acceptedAt);
        inspect(token, "192.0.2.32").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("MEM-043 disabling an access-closed membership revokes its invitation link")
    void disablingAnAccessClosedMembership_revokesItsLink() throws Exception {
        Community community = newCommunity();
        String bearer = loginAsAdminOf(community);
        AccessClosedMember closed = accessClosedMemberOf(community, CommunityRole.COMMUNITY_MEMBER);
        invite(bearer, community.getId(), closed.userId()).andExpect(status().isOk());
        awaitEmailTo(closed.contactEmail());

        disable(bearer, community.getId(), closed.userId()).andExpect(status().isOk());

        assertThat(activeTokens(closed.personalId())).isZero();
    }

    @Test
    @DisplayName("MEM-028 changing an access-closed membership's contact email revokes the link sent to the old one")
    void changingAnAccessClosedMembershipsContactEmail_revokesItsLink() throws Exception {
        Community community = newCommunity();
        String bearer = loginAsAdminOf(community);
        AccessClosedMember closed = accessClosedMemberOf(community, CommunityRole.COMMUNITY_MEMBER);
        invite(bearer, community.getId(), closed.userId()).andExpect(status().isOk());
        awaitEmailTo(closed.contactEmail());
        Map<String, Object> record = new HashMap<>();
        record.put("fullName", closed.fullName());
        record.put("memberNumber", null);
        record.put("contactEmail", newEmail());
        record.put("address", null);
        record.put("phoneNumber", null);

        mockMvc.perform(put("/api/v1/communities/{communityId}/memberships/{userId}/record", community.getId(),
                        closed.userId())
                        .header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(record)))
                .andExpect(status().isOk());

        assertThat(activeTokens(closed.personalId())).isZero();
    }

    // --- Bulk sending ---

    @Test
    @DisplayName("MEM-037 a selected access-closed member is invited back, and a selected pending member is invited "
            + "to join")
    void selectedSending_invitesAnAccessClosedMemberBack() throws Exception {
        Community community = newCommunity();
        String bearer = loginAsAdminOf(community);
        Map<String, Object> record = newRecord();
        UUID pending = registered(bearer, community.getId(), record);
        AccessClosedMember neverInvited = accessClosedMemberOf(community, CommunityRole.COMMUNITY_MEMBER);
        AccessClosedMember invited = accessClosedMemberOf(community, CommunityRole.COMMUNITY_MEMBER);
        invite(bearer, community.getId(), invited.userId()).andExpect(status().isOk());
        awaitEmailTo(invited.contactEmail());

        JsonNode response = objectMapper.readTree(sendInvitations(bearer, community.getId(),
                        List.of(pending, neverInvited.userId(), invited.userId()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());

        JsonNode results = response.get("results");
        assertThat(results.get(0).get("outcome").asText()).isEqualTo("SENT");
        assertThat(results.get(1).get("outcome").asText()).isEqualTo("SENT");
        assertThat(results.get(2).get("outcome").asText()).isEqualTo("RESENT");
        MimeMessage[] emails = awaitNextEmails(3);
        assertThat(emailTo(emails, (String) record.get("contactEmail")).getSubject())
                .isEqualTo("Te han invitado a " + community.getName() + " en Conluz");
        assertIsTheBackInvitation(emailTo(emails, neverInvited.contactEmail()), community);
        assertIsTheBackInvitation(emailTo(emails, invited.contactEmail()), community);
    }

    @Test
    @DisplayName("MEM-012 bulk first-sending never picks an access-closed member, nor counts it as remaining")
    void bulkFirstSending_skipsAccessClosedMembers() throws Exception {
        Community community = newCommunity();
        String bearer = loginAsAdminOf(community);
        Map<String, Object> record = newRecord();
        registered(bearer, community.getId(), record);
        AccessClosedMember closed = accessClosedMemberOf(community, CommunityRole.COMMUNITY_MEMBER);

        JsonNode response = objectMapper.readTree(sendInvitations(bearer, community.getId())
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());

        assertThat(response.get("sent").asInt()).isEqualTo(1);
        assertThat(response.get("remaining").asLong()).isZero();
        awaitEmailTo((String) record.get("contactEmail"));
        assertThat(tokenCount(closed.personalId())).isZero();
        assertThat(membershipRow(closed.personalId(), community.getId()).get("invited_at")).isNull();
    }

    // --- Accepting ---

    @Test
    @DisplayName("MEM-015 an access-closed membership's link is usable: inspecting it asks for a new password, not "
            + "a login")
    void anAccessClosedMembershipsLink_isUsable() throws Exception {
        Community community = newCommunity();
        AccessClosedMember closed = accessClosedMemberOf(community, CommunityRole.COMMUNITY_MEMBER);
        invite(loginAsAdminOf(community), community.getId(), closed.userId()).andExpect(status().isOk());
        String token = tokenFrom(awaitEmailTo(closed.contactEmail()));

        inspect(token, "192.0.2.33")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loginRequired").value(false));
    }

    @Test
    @DisplayName("MEM-016 accepting an access-closed membership's invitation sets the password and keeps the instant "
            + "it was first accepted")
    void acceptingAnAccessClosedMembership_setsThePassword_andKeepsTheAcceptanceInstant() throws Exception {
        Community community = newCommunity();
        AccessClosedMember closed = accessClosedMemberOf(community, CommunityRole.COMMUNITY_MEMBER);
        Instant acceptedAt = acceptedAt(closed.personalId(), community.getId());
        invite(loginAsAdminOf(community), community.getId(), closed.userId()).andExpect(status().isOk());
        String token = tokenFrom(awaitEmailTo(closed.contactEmail()));
        clock.advance(Duration.ofHours(1));
        String password = newPassword();

        accept(token, password, "192.0.2.34").andExpect(status().isNoContent());

        assertThat(acceptedAt(closed.personalId(), community.getId())).isEqualTo(acceptedAt);
        Map<String, Object> account = accountRow(closed.personalId());
        assertThat(account.get("password")).isNotNull();
        assertThat(account.get("must_change_password")).isEqualTo(false);
        assertThat(((Timestamp) account.get("password_changed_at")).toInstant()).isEqualTo(clock.instant());
        assertThat(activeTokens(closed.personalId())).isZero();
        String member = bearerOf(login(closed.personalId(), password));
        community(member, community.getId()).andExpect(status().isOk());
    }

    // --- Helpers ---

    private static void assertIsTheBackInvitation(MimeMessage email, Community community) throws Exception {
        assertThat(email.getSubject()).isEqualTo(BACK_SUBJECT);
        String text = bodyOf(email);
        assertThat(text).contains(community.getName() + " te invita a volver a entrar en Conluz");
        assertThat(text).contains("Sigues siendo miembro de la comunidad y tus datos se han conservado.");
        assertThat(text).contains("Crea una contraseña nueva con este enlace:");
        assertThat(text).contains("El enlace caduca en 7 días");
        assertThat(LINK.matcher(text).find()).isTrue();
    }

    private ResultActions disable(String bearer, UUID communityId, UUID userId) throws Exception {
        return mockMvc.perform(post("/api/v1/communities/{communityId}/memberships/{userId}/disable", communityId,
                userId)
                .header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private int activeTokens(String personalId) {
        return (int) tokenRows(personalId).stream()
                .filter(row -> row.get("used_at") == null && row.get("revoked_at") == null)
                .filter(row -> ((Timestamp) row.get("expires_at")).toInstant().isAfter(clock.instant()))
                .count();
    }
}
