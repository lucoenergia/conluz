package org.lucoenergia.conluz.infrastructure.admin.user.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMembership;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SuspendedMembershipResponseTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("MEM-006 a suspended membership is reported by its community's id and name, and nothing else")
    void aSuspendedMembership_carriesOnlyItsCommunitysIdAndName() {
        Community community = CommunityMother.random().build();
        CommunityMembership membership = new CommunityMembership.Builder()
                .withCommunity(community)
                .withRole(CommunityRole.COMMUNITY_ADMIN)
                .withAcceptedAt(Instant.parse("2026-01-01T00:00:00Z"))
                .withEnabled(false)
                .withInvestmentEur(new BigDecimal("1500.00"))
                .build();

        JsonNode json = objectMapper.valueToTree(new SuspendedMembershipResponse(membership));

        assertThat(fieldNames(json)).containsExactly("community");
        assertThat(fieldNames(json.get("community"))).containsExactlyInAnyOrder("id", "name");
        assertThat(json.get("community").get("id").asText()).isEqualTo(community.getId().toString());
        assertThat(json.get("community").get("name").asText()).isEqualTo(community.getName());
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
