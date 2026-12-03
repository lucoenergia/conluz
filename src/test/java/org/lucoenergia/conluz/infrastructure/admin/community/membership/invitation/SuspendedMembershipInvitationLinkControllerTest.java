package org.lucoenergia.conluz.infrastructure.admin.community.membership.invitation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Suspending a pending member revokes their invitation link, and reactivating them issues none (MEM-043): the
 * community reaches them again with a resend.
 */
class SuspendedMembershipInvitationLinkControllerTest extends BaseInvitationTest {

    @Test
    @DisplayName("MEM-043 disabling a pending member revokes their link in the same request, and logs it")
    void disablingAPendingMember_revokesTheirLink() throws Exception {
        InvitedMember member = invitedMember();
        assertThat(linkWorks(member.token())).isTrue();
        logs.clear();

        disable(member).andExpect(status().isOk());

        assertThat(linkWorks(member.token())).isFalse();
        assertThat(membershipRow(member.personalId(), member.community().getId()).get("accepted_at")).isNull();
        assertThat(logs.allOfThisThread()).anyMatch(event -> event.getFormattedMessage().equals(
                "Membership disabled: userId=" + member.userId() + ", communityId=" + member.community().getId()
                        + ", invitationRevoked=true"));
    }

    @Test
    @DisplayName("MEM-043 MEM-025 a reactivated pending member has no link until it is resent, and the resent one "
            + "works")
    void aReactivatedPendingMember_hasNoLinkUntilItIsResent() throws Exception {
        InvitedMember member = invitedMember();
        disable(member).andExpect(status().isOk());
        // While disabled, no invitation can be sent (MEM-025)
        resend(member)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("MEMBERSHIP_DISABLED"));

        enable(member).andExpect(status().isOk());

        assertThat(linkWorks(member.token())).isFalse();
        assertThat(activeInvitationTokenCount(member)).isZero();

        resend(member).andExpect(status().isOk());
        String resent = tokenFrom(awaitNextEmails(1)[0]);
        assertThat(linkWorks(resent)).isTrue();
        assertThat(linkWorks(member.token())).isFalse();
    }

    private int activeInvitationTokenCount(InvitedMember member) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM one_time_token t "
                        + "JOIN community_memberships m ON m.id = t.membership_id "
                        + "WHERE m.user_id = ? AND m.community_id = ? AND t.purpose = 'INVITATION' "
                        + "AND t.used_at IS NULL AND t.revoked_at IS NULL",
                Integer.class, member.userId(), member.community().getId());
    }

    private ResultActions disable(InvitedMember member) throws Exception {
        return stateChange(member, "disable");
    }

    private ResultActions enable(InvitedMember member) throws Exception {
        return stateChange(member, "enable");
    }

    private ResultActions stateChange(InvitedMember member, String action) throws Exception {
        UUID communityId = member.community().getId();
        return mockMvc.perform(post("/api/v1/communities/{communityId}/memberships/{userId}/" + action, communityId,
                member.userId())
                .header(HttpHeaders.AUTHORIZATION, member.bearer()));
    }
}
