package org.lucoenergia.conluz.infrastructure.admin.community.admins;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.disable.DisableSupplyService;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.UserPersonalId;
import org.lucoenergia.conluz.domain.shared.email.Email;
import org.lucoenergia.conluz.infrastructure.admin.community.MembershipStateTestSupport;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ResponseContractAssertions.assertMatchesContract;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The platform admin deleting a community admin's membership (MEM-041), and the state that tells a client in advance
 * whether a membership can be deleted (MEM-042).
 */
class DeleteCommunityAdminControllerTest extends BaseCommunityAdminTest {

    @Autowired
    private CreateSupplyService createSupplyService;
    @Autowired
    private DisableSupplyService disableSupplyService;

    @Test
    @DisplayName("MEM-041 MEM-031 MEM-034 MEM-035 MEM-040 the platform admin, without a membership of the community, "
            + "deletes its last active admin, who is told as removed by the platform operator, and whose account goes "
            + "with the membership")
    void thePlatformAdminDeletesTheLastActiveAdmin() throws Exception {
        Community community = newCommunity();
        User admin = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        String platformAdmin = loginAsPlatformAdmin();
        nextAdminChangeNotifications();
        logs.clear();

        deleteAdmin(platformAdmin, community.getId(), admin.getId()).andExpect(status().isOk());

        assertThat(count("SELECT count(*) FROM community_memberships WHERE user_id = ?", admin.getId())).isZero();
        assertThat(count("SELECT count(*) FROM users WHERE id = ?", admin.getId())).isZero();
        List<Email> notifications = nextAdminChangeNotifications();
        assertThat(recipients(notifications)).containsExactly(admin.getEmail());
        assertThat(bodyTo(notifications, admin.getEmail())).contains("El operador de la plataforma");
        assertThat(logs.all())
                .filteredOn(event -> event.getLoggerName().endsWith("DeleteCommunityAdminServiceImpl"))
                .extracting(ILoggingEvent::getLevel, ILoggingEvent::getFormattedMessage)
                .containsExactly(tuple(Level.INFO, "Community admin deleted: userId="
                        + admin.getId() + ", communityId=" + community.getId()));
    }

    @Test
    @DisplayName("MEM-041 MEM-035 a deleted admin whose account goes with the membership receives the same notice, "
            + "and the other admins the same, as when the account is kept")
    void theNoticeIsTheSameWhetherOrNotTheAccountIsDeleted() throws Exception {
        List<String> deleted = noticesOfDeletingAnAdmin(false);
        List<String> kept = noticesOfDeletingAnAdmin(true);

        assertThat(kept).isEqualTo(deleted).hasSize(2);
    }

    @Test
    @DisplayName("MEM-041 MEM-034 a platform admin who is an admin of the community deletes their own admin "
            + "membership through the admins endpoint, which the self rule of the memberships endpoint does not reach")
    void thePlatformAdminDeletesTheirOwnAdminMembership() throws Exception {
        Community community = newCommunity();
        User other = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        User platformAdmin = newPlatformAdmin();
        createMembershipRepository.create(community.getId(), platformAdmin.getId(), CommunityRole.COMMUNITY_ADMIN);

        deleteAdmin(loginUser(platformAdmin), community.getId(), platformAdmin.getId()).andExpect(status().isOk());

        assertThat(count("SELECT count(*) FROM community_memberships WHERE user_id = ? AND community_id = ?",
                platformAdmin.getId(), community.getId())).isZero();
        assertThat(count("SELECT count(*) FROM users WHERE id = ? AND is_platform_admin",
                platformAdmin.getId())).isOne();
        assertThat(count("SELECT count(*) FROM community_memberships WHERE user_id = ?", other.getId())).isOne();
    }

    @Test
    @DisplayName("MEM-041 the platform admin deletes a pending admin")
    void thePlatformAdminDeletesAPendingAdmin() throws Exception {
        Community community = newCommunity();
        User active = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        User pending = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        MembershipStateTestSupport.markPending(membershipJpaRepository, pending.getId(), community.getId());
        String platformAdmin = loginAsPlatformAdmin();
        nextAdminChangeNotifications();

        deleteAdmin(platformAdmin, community.getId(), pending.getId()).andExpect(status().isOk());

        assertThat(count("SELECT count(*) FROM community_memberships WHERE user_id = ?", pending.getId())).isZero();
        assertThat(recipients(nextAdminChangeNotifications())).containsExactly(active.getEmail());
    }

    @Test
    @DisplayName("MEM-041 MEM-029 an admin who owns a supply in the community is refused with "
            + "MEMBERSHIP_OWNS_SUPPLIES, and nothing changes")
    void anAdminWhoOwnsASupplyIsRefused() throws Exception {
        Community community = newCommunity();
        User admin = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        supplyOf(admin, community);
        String platformAdmin = loginAsPlatformAdmin();
        nextAdminChangeNotifications();

        deleteAdmin(platformAdmin, community.getId(), admin.getId())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("MEMBERSHIP_OWNS_SUPPLIES"));

        assertThat(count("SELECT count(*) FROM community_memberships WHERE user_id = ? AND community_id = ?",
                admin.getId(), community.getId())).isOne();
        assertThat(nextAdminChangeNotifications()).isEmpty();
    }

    @Test
    @DisplayName("MEM-041 a member's membership, an unknown user and an unknown community are answered 404, and "
            + "nothing changes")
    void aMembershipThatIsNotAnAdminsIsNotFound() throws Exception {
        Community community = newCommunity();
        User member = memberOf(community, CommunityRole.COMMUNITY_MEMBER);
        String platformAdmin = loginAsPlatformAdmin();

        deleteAdmin(platformAdmin, community.getId(), member.getId()).andExpect(status().isNotFound());
        deleteAdmin(platformAdmin, community.getId(), UUID.randomUUID()).andExpect(status().isNotFound());
        deleteAdmin(platformAdmin, UUID.randomUUID(), member.getId()).andExpect(status().isNotFound());

        assertThat(count("SELECT count(*) FROM community_memberships WHERE user_id = ? AND community_id = ?",
                member.getId(), community.getId())).isOne();
    }

    @Test
    @DisplayName("MEM-041 only a platform admin may delete a community admin: a community admin is refused with 403, "
            + "and an anonymous caller with 401")
    void onlyAPlatformAdminMayDeleteACommunityAdmin() throws Exception {
        Community community = newCommunity();
        User admin = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        String peer = loginAsAdminOf(community);

        deleteAdmin(peer, community.getId(), admin.getId()).andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/communities/{communityId}/admins/{userId}", community.getId(),
                admin.getId())).andExpect(status().isUnauthorized());

        assertThat(count("SELECT count(*) FROM community_memberships WHERE user_id = ? AND community_id = ?",
                admin.getId(), community.getId())).isOne();
    }

    @Test
    @DisplayName("MEM-042 the roster reports which members own supplies in the community, enabled or not, and "
            + "canDelete does not change with it, being false only on the caller's own row (MEM-034)")
    void theRosterReportsWhoOwnsSupplies() throws Exception {
        Community community = newCommunity();
        Community other = newCommunity();
        User admin = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        User ownerOfEnabled = memberOf(community, CommunityRole.COMMUNITY_MEMBER);
        User ownerOfDisabled = memberOf(community, CommunityRole.COMMUNITY_MEMBER);
        User ownerElsewhere = memberOf(community, CommunityRole.COMMUNITY_MEMBER);
        createMembershipRepository.create(other.getId(), ownerElsewhere.getId(), CommunityRole.COMMUNITY_MEMBER);
        User withoutSupplies = memberOf(community, CommunityRole.COMMUNITY_MEMBER);
        supplyOf(ownerOfEnabled, community);
        Supply disabled = supplyOf(ownerOfDisabled, community);
        disableSupplyService.disable(SupplyId.of(disabled.getId()), LocalDate.of(2025, 7, 1),
                UserId.of(admin.getId()));
        supplyOf(ownerElsewhere, other);

        String body = mockMvc.perform(get("/api/v1/communities/{communityId}/memberships", community.getId())
                        .header(HttpHeaders.AUTHORIZATION, loginUser(admin)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode roster = objectMapper.readTree(body);
        Map<UUID, Boolean> expected = new LinkedHashMap<>();
        expected.put(admin.getId(), false);
        expected.put(ownerOfEnabled.getId(), true);
        expected.put(ownerOfDisabled.getId(), true);
        expected.put(ownerElsewhere.getId(), false);
        expected.put(withoutSupplies.getId(), false);
        for (Map.Entry<UUID, Boolean> member : expected.entrySet()) {
            JsonNode entry = entryOf(roster, member.getKey());
            assertThat(entry.get("ownsSupplies").asBoolean()).as("ownsSupplies of %s", member.getKey())
                    .isEqualTo(member.getValue());
            assertThat(entry.get("capabilities").get("canDelete").asBoolean()).as("canDelete of %s", member.getKey())
                    .isEqualTo(!member.getKey().equals(admin.getId()));
            assertMatchesContract(mockMvc, objectMapper, "MembershipResponse", entry.toString());
        }
    }

    @Test
    @DisplayName("MEM-042 the list of a community's admins reports which admins own supplies in the community")
    void theAdminListReportsWhoOwnsSupplies() throws Exception {
        Community community = newCommunity();
        Community other = newCommunity();
        User owner = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        User ownerElsewhere = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        createMembershipRepository.create(other.getId(), ownerElsewhere.getId(), CommunityRole.COMMUNITY_MEMBER);
        User withoutSupplies = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        supplyOf(owner, community);
        supplyOf(ownerElsewhere, other);

        JsonNode admins = adminList(loginAsPlatformAdmin(), community.getId());

        assertThat(entryOf(admins, owner.getId()).get("ownsSupplies").asBoolean()).isTrue();
        assertThat(entryOf(admins, ownerElsewhere.getId()).get("ownsSupplies").asBoolean()).isFalse();
        assertThat(entryOf(admins, withoutSupplies.getId()).get("ownsSupplies").asBoolean()).isFalse();
        for (JsonNode entry : admins) {
            assertMatchesContract(mockMvc, objectMapper, "CommunityAdminResponse", entry.toString());
        }
    }

    /**
     * The platform admin deletes one of two active admins, who also has a membership in a second community or not,
     * and returns the notices handed over, with every value that differs between two runs replaced.
     */
    private List<String> noticesOfDeletingAnAdmin(boolean memberElsewhere) throws Exception {
        Community community = newCommunity();
        User remaining = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        User target = memberOf(community, CommunityRole.COMMUNITY_ADMIN);
        if (memberElsewhere) {
            createMembershipRepository.create(newCommunity().getId(), target.getId(), CommunityRole.COMMUNITY_MEMBER);
        }
        String platformAdmin = loginAsPlatformAdmin();
        nextAdminChangeNotifications();

        deleteAdmin(platformAdmin, community.getId(), target.getId()).andExpect(status().isOk());

        assertThat(count("SELECT count(*) FROM users WHERE id = ?", target.getId()))
                .isEqualTo(memberElsewhere ? 1 : 0);
        Map<String, String> placeholders = new LinkedHashMap<>();
        placeholders.put(community.getName(), "<community>");
        placeholders.put(remaining.getEmail(), "<remaining email>");
        placeholders.put(remaining.getFullName(), "<remaining>");
        placeholders.put(target.getEmail(), "<target email>");
        placeholders.put(target.getFullName(), "<target>");
        return nextAdminChangeNotifications().stream()
                .map(email -> {
                    String text = email.recipient() + "\n" + email.subject() + "\n" + email.body();
                    for (Map.Entry<String, String> placeholder : placeholders.entrySet()) {
                        text = text.replace(placeholder.getKey(), placeholder.getValue());
                    }
                    return text;
                })
                .sorted()
                .toList();
    }

    private ResultActions deleteAdmin(String bearer, UUID communityId, UUID userId) throws Exception {
        return mockMvc.perform(delete("/api/v1/communities/{communityId}/admins/{userId}", communityId, userId)
                .header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private Supply supplyOf(User owner, Community community) {
        return createSupplyService.create(SupplyMother.random(owner).withCode(SupplyMother.randomCups()).build(),
                UserPersonalId.of(owner.getPersonalId()), community.getId());
    }

    private int count(String sql, Object... parameters) {
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, parameters);
        return count == null ? 0 : count;
    }
}
