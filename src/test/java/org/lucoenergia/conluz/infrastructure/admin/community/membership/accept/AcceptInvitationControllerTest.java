package org.lucoenergia.conluz.infrastructure.admin.community.membership.accept;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.infrastructure.admin.community.MembershipStateTestSupport;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.sql.Timestamp;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AcceptInvitationControllerTest extends BaseInvitationAcceptanceTest {

    @Test
    @DisplayName("MEM-016 a passwordless account accepts by setting its first password, then logs in and reaches its community")
    void aPasswordlessAccount_setsItsFirstPassword_becomesActive_andUsesUpTheLink() throws Exception {
        InvitedMember member = invitedMember();
        UUID communityId = member.community().getId();
        String password = newPassword();

        inspect(member.token(), "192.0.2.20")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loginRequired").value(false));

        MvcResult result = accept(member.token(), password, "192.0.2.20")
                .andExpect(status().isNoContent())
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).isEmpty();
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE)).isNull();

        Map<String, Object> account = accountRow(member.personalId());
        assertThat(account.get("password")).isNotNull();
        assertThat(account.get("must_change_password")).isEqualTo(false);
        assertThat(((Timestamp) account.get("password_changed_at")).toInstant())
                .as("taken from the clock session tokens are compared with").isEqualTo(clock.instant());
        assertThat(acceptedAt(member.personalId(), communityId)).isEqualTo(clock.instant());
        assertThat(logs.allOfThisThread()).anyMatch(event -> event.getFormattedMessage().equals(
                "Invitation accepted: userId=" + member.userId() + ", communityId=" + communityId
                        + ", endpoint=public"));

        // The link is used up
        assertThat(linkWorks(member.token())).isFalse();
        accept(member.token(), newPassword(), "192.0.2.21")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("MEMBERSHIP_INVITATION_TOKEN_INVALID"));

        // The person can log in, and the membership grants access
        String bearer = bearerOf(login(member.personalId(), password));
        currentUser(bearer)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberships['" + communityId + "']").value("COMMUNITY_MEMBER"));
        community(bearer, communityId).andExpect(status().isOk());
    }

    @Test
    @DisplayName("MEM-016 an account with a password is told to log in, and nothing changes")
    void anAccountWithAPassword_isToldToLogIn_andNothingChanges() throws Exception {
        InvitedAccount invited = invitedAccountWithPassword();
        InvitedMember member = invited.member();
        Map<String, Object> accountBefore = accountRow(member.personalId());

        String response = accept(member.token(), newPassword(), "192.0.2.22")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("MEMBERSHIP_INVITATION_LOGIN_REQUIRED"))
                .andReturn().getResponse().getContentAsString();

        assertNoSecretIn(response);
        assertThat(accountRow(member.personalId())).isEqualTo(accountBefore);
        assertThat(acceptedAt(member.personalId(), member.community().getId())).isNull();
        assertThat(linkWorks(member.token())).isTrue();
        verify(consumeOneTimeTokenService, never()).consumeForMembership(any(), any());
        assertThat(anyThrottleLine()).as("not counted against the client address").isFalse();
        // The old password still works
        login(invited.user().getPersonalId(), invited.user().getPassword()).andExpect(status().isOk());
    }

    @Test
    @DisplayName("MEM-016 a new password that breaks the policy changes nothing, and the same link then succeeds")
    void aPolicyViolation_changesNothing_andTheLinkStillWorks() throws Exception {
        InvitedMember member = invitedMember();
        Map<String, Object> accountBefore = accountRow(member.personalId());

        accept(member.token(), "too short", "192.0.2.23")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("USER_PASSWORD_POLICY_VIOLATION"))
                .andExpect(jsonPath("$.errors[0].params.rule").value("TOO_SHORT"));

        assertThat(accountRow(member.personalId())).isEqualTo(accountBefore);
        assertThat(acceptedAt(member.personalId(), member.community().getId())).isNull();
        assertThat(linkWorks(member.token())).isTrue();
        // The token is never even consumed: a rollback would undo that, but only while the consumption shares the
        // acceptance's transaction
        verify(consumeOneTimeTokenService, never()).consumeForMembership(any(), any());
        assertThat(anyThrottleLine()).as("not counted against the client address").isFalse();

        accept(member.token(), newPassword(), "192.0.2.23").andExpect(status().isNoContent());
        assertThat(acceptedAt(member.personalId(), member.community().getId())).isNotNull();
    }

    @Test
    @DisplayName("ACC-021 acceptInvitation refuses a password of 9 code points as too short, and accepts one of 10")
    void aPasswordOf9CodePoints_isTooShort_andOneOf10IsAccepted() throws Exception {
        InvitedMember member = invitedMember();
        Map<String, Object> accountBefore = accountRow(member.personalId());
        String nine = UUID.randomUUID().toString().replace("-", "").substring(0, 9);
        String ten = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        remember(nine);
        remember(ten);

        accept(member.token(), nine, "192.0.2.25")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("USER_PASSWORD_POLICY_VIOLATION"))
                .andExpect(jsonPath("$.errors[0].params.rule").value("TOO_SHORT"));
        assertThat(accountRow(member.personalId())).isEqualTo(accountBefore);

        accept(member.token(), ten, "192.0.2.25").andExpect(status().isNoContent());
        login(member.personalId(), ten).andExpect(status().isOk());
    }

    @Test
    @DisplayName("ACC-022 acceptInvitation refuses a compromised password, changes nothing, and the same link then "
            + "accepts another")
    void aCompromisedPassword_isRefused_andTheSameLinkAcceptsAnother() throws Exception {
        InvitedMember member = invitedMember();
        Map<String, Object> accountBefore = accountRow(member.personalId());
        String compromised = "lucoenergia1";
        remember(compromised);

        accept(member.token(), compromised, "192.0.2.27")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("USER_PASSWORD_POLICY_VIOLATION"))
                .andExpect(jsonPath("$.errors[0].params.rule").value("COMPROMISED"));
        assertThat(accountRow(member.personalId())).isEqualTo(accountBefore);
        assertThat(acceptedAt(member.personalId(), member.community().getId())).isNull();

        String valid = newPassword();
        accept(member.token(), valid, "192.0.2.27").andExpect(status().isNoContent());
        login(member.personalId(), valid).andExpect(status().isOk());
    }

    @Test
    @DisplayName("ACC-022 acceptInvitation does not count a compromised password against the client address, nor "
            + "reset the account counter of the invited user")
    void aCompromisedPassword_isNotCounted_andDoesNotResetTheAccountCounter() throws Exception {
        InvitedMember member = invitedMember();
        String clientIp = "192.0.2.28";
        for (int i = 0; i < 5; i++) {
            login(member.personalId(), "a wrong password, " + i).andExpect(status().isUnauthorized());
        }
        for (int i = 0; i < 19; i++) {
            accept("unknown-" + i, newPassword(), clientIp).andExpect(status().isBadRequest());
        }
        String compromised = "lucoenergia1";
        remember(compromised);

        accept(member.token(), compromised, clientIp)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("USER_PASSWORD_POLICY_VIOLATION"))
                .andExpect(jsonPath("$.errors[0].params.rule").value("COMPROMISED"));

        // Not reset: the account is still throttled
        login(member.personalId(), newPassword()).andExpect(status().isTooManyRequests());
        // Not counted: the address takes a twentieth failure before it is throttled
        accept("unknown-19", newPassword(), clientIp)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("MEMBERSHIP_INVITATION_TOKEN_INVALID"));
        accept("unknown-20", newPassword(), clientIp).andExpect(status().isTooManyRequests());
    }

    @Test
    @DisplayName("ACC-007 a passwordless account without an email takes the accepted record's contact email")
    void anAccountWithoutAnEmail_takesTheContactEmailOfTheAcceptedRecord() throws Exception {
        Community first = newCommunity();
        Map<String, Object> withoutEmail = newRecord();
        withoutEmail.remove("contactEmail");
        String personalId = (String) withoutEmail.get("personalId");
        UUID userId = registered(loginAsAdminOf(first), first.getId(), withoutEmail);
        assertThat(accountRow(personalId).get("email")).isNull();

        Community second = newCommunity();
        String secondAdmin = loginAsAdminOf(second);
        Map<String, Object> withEmail = newRecord();
        withEmail.put("personalId", personalId);
        registered(secondAdmin, second.getId(), withEmail);
        invite(secondAdmin, second.getId(), userId).andExpect(status().isOk());
        String token = tokenFrom(awaitNextEmails(1)[0]);

        accept(token, newPassword(), "192.0.2.24").andExpect(status().isNoContent());

        assertThat(accountRow(personalId).get("email")).isEqualTo(withEmail.get("contactEmail"));
    }

    @Test
    @DisplayName("ACC-007 a passwordless account that has an email keeps it")
    void anAccountWithAnEmail_keepsIt() throws Exception {
        Community first = newCommunity();
        Map<String, Object> firstRecord = newRecord();
        String personalId = (String) firstRecord.get("personalId");
        UUID userId = registered(loginAsAdminOf(first), first.getId(), firstRecord);

        Community second = newCommunity();
        String secondAdmin = loginAsAdminOf(second);
        Map<String, Object> secondRecord = newRecord();
        secondRecord.put("personalId", personalId);
        registered(secondAdmin, second.getId(), secondRecord);
        invite(secondAdmin, second.getId(), userId).andExpect(status().isOk());
        String token = tokenFrom(awaitNextEmails(1)[0]);

        accept(token, newPassword(), "192.0.2.25").andExpect(status().isNoContent());

        assertThat(accountRow(personalId).get("email")).isEqualTo(firstRecord.get("contactEmail"));
    }

    @Test
    @DisplayName("MEM-015 an unrevoked link of a disabled membership is an invalid token, and nothing is written")
    void aDisabledMembershipsLink_isAnInvalidToken_andNothingIsWritten() throws Exception {
        InvitedMember member = invitedMember();
        UUID communityId = member.community().getId();
        // Only the flag, as a membership disabled before MEM-043 revoked its link
        MembershipStateTestSupport.markDisabled(membershipJpaRepository, member.userId(), communityId);
        Map<String, Object> accountBefore = accountRow(member.personalId());
        Map<String, Object> membershipBefore = membershipRow(member.personalId(), communityId);

        accept(member.token(), newPassword(), "192.0.2.26")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("MEMBERSHIP_INVITATION_TOKEN_INVALID"));

        assertThat(accountRow(member.personalId())).isEqualTo(accountBefore);
        assertThat(membershipRow(member.personalId(), communityId)).isEqualTo(membershipBefore);
        verify(consumeOneTimeTokenService, never()).consumeForMembership(any(), any());
    }

    @Test
    void aMissingTokenOrPassword_isABadRequest() throws Exception {
        for (String body : new String[]{"{}", "{\"token\": \"x\"}", "{\"newPassword\": \"a long enough password\"}"}) {
            mockMvc.perform(post("/api/v1/invitations/accept")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest());
        }
    }
}
