package org.lucoenergia.conluz.infrastructure.admin.supply.get;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.CreateMembershipRepository;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.disable.DisableSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.UserPersonalId;
import org.lucoenergia.conluz.infrastructure.shared.BaseIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The check of one membership (MEM-029) and the state reported on a whole roster (MEM-042) answer the same question:
 * whether the member owns a supply in the community, enabled or not.
 */
@Transactional
class SupplyOwnershipInCommunityRepositoryTest extends BaseIntegrationTest {

    @Autowired
    private GetSupplyRepository getSupplyRepository;
    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateCommunityRepository createCommunityRepository;
    @Autowired
    private CreateMembershipRepository createMembershipRepository;
    @Autowired
    private CreateSupplyService createSupplyService;
    @Autowired
    private DisableSupplyService disableSupplyService;

    @Test
    @DisplayName("MEM-042 MEM-029 the owners of a community are exactly the members for whom the single check answers "
            + "true")
    void theOwnersAreExactlyThoseTheSingleCheckFinds() {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        Community other = createCommunityRepository.create(CommunityMother.random().build());
        User admin = memberOf(community);
        User ownerOfEnabled = memberOf(community);
        User ownerOfTwo = memberOf(community);
        User ownerOfDisabled = memberOf(community);
        User ownerElsewhere = memberOf(community, other);
        User withoutSupplies = memberOf(community);
        supplyOf(ownerOfEnabled, community);
        supplyOf(ownerOfTwo, community);
        supplyOf(ownerOfTwo, community);
        Supply disabled = supplyOf(ownerOfDisabled, community);
        disableSupplyService.disable(SupplyId.of(disabled.getId()), LocalDate.of(2025, 7, 1),
                UserId.of(admin.getId()));
        supplyOf(ownerElsewhere, other);
        List<User> members = List.of(admin, ownerOfEnabled, ownerOfTwo, ownerOfDisabled, ownerElsewhere,
                withoutSupplies);

        Set<UserId> owners = getSupplyRepository.findOwnersInCommunity(community.getId());

        Set<UserId> checked = members.stream()
                .map(member -> UserId.of(member.getId()))
                .filter(member -> getSupplyRepository.existsByOwnerAndCommunity(member, community.getId()))
                .collect(Collectors.toSet());
        assertThat(owners).isEqualTo(checked).containsExactlyInAnyOrder(UserId.of(ownerOfEnabled.getId()),
                UserId.of(ownerOfTwo.getId()), UserId.of(ownerOfDisabled.getId()));
    }

    private User memberOf(Community... communities) {
        User user = UserMother.randomUser();
        user.setEnabled(true);
        createUserRepository.create(user);
        for (Community community : communities) {
            createMembershipRepository.create(community.getId(), user.getId(), CommunityRole.COMMUNITY_MEMBER);
        }
        return user;
    }

    private Supply supplyOf(User owner, Community community) {
        return createSupplyService.create(SupplyMother.random(owner).withCode(SupplyMother.randomCups()).build(),
                UserPersonalId.of(owner.getPersonalId()), community.getId());
    }
}
