package org.lucoenergia.conluz.infrastructure.admin.supply.get;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.CreateMembershipRepository;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.delete.DeleteSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplySeriesKeys;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplySeriesKeysInUse;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.shelly.SupplyShelly;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.shared.BaseIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Which stored supplies make a deleted supply's tag values "in use" (SUP-022). Supplies are written through the
 * repository: codes stored before SUP-006 cannot be written through the service any more.
 */
class FindSeriesKeysInUseRepositoryDatabaseTest extends BaseIntegrationTest {

    @Autowired
    private GetSupplyRepository getSupplyRepository;
    @Autowired
    private CreateSupplyRepository createSupplyRepository;
    @Autowired
    private DeleteSupplyRepository deleteSupplyRepository;
    @Autowired
    private CreateCommunityRepository createCommunityRepository;
    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateMembershipRepository createMembershipRepository;

    private final List<Supply> supplies = new ArrayList<>();

    @AfterEach
    void removeTheSupplies() {
        supplies.forEach(supply -> deleteSupplyRepository.delete(SupplyId.of(supply.getId())));
    }

    @Test
    @DisplayName("SUP-022 a stored code with the same 20-character root, in either length and any case, uses the "
            + "deleted CUPS; one of 21 characters does not")
    void aCodeWithTheSameRootUsesTheCups() {
        String root = SupplyMother.randomCups().substring(0, 20);

        assertEquals(inUse(false, false), findFor(root + "0F", null));
        store(root + "1p", null);
        assertEquals(inUse(true, false), findFor(root + "0F", null));
        assertEquals(inUse(true, false), findFor(root, null));

        String other = SupplyMother.randomCups().substring(0, 20);
        store(other.toLowerCase(), null);
        assertEquals(inUse(true, false), findFor(other + "0F", null));

        String third = SupplyMother.randomCups().substring(0, 20);
        store(third + "0", null);
        assertEquals(inUse(false, false), findFor(third + "0F", null));
    }

    @Test
    @DisplayName("SUP-022 a code stored before SUP-006 is used only by the same code, and LIKE wildcards in it are "
            + "read literally")
    void aLegacyCodeIsMatchedExactly() {
        String marker = UUID.randomUUID().toString().substring(0, 8);
        store("legacy_%" + marker + "x", null);

        assertEquals(inUse(false, false), findFor("legacy_%" + marker, null));
        assertEquals(inUse(false, false), findFor("legacyA%" + marker + "x", null));
        assertEquals(inUse(true, false), findFor("LEGACY_%" + marker + "X", null));
    }

    @Test
    @DisplayName("SUP-022 a prefix is used only by a supply with the same prefix, exactly; no prefix is never in use")
    void aPrefixIsMatchedExactly() {
        String prefix = "shelly-" + UUID.randomUUID();
        store(SupplyMother.randomCups(), prefix);

        assertEquals(inUse(false, true), findFor(SupplyMother.randomCups(), prefix));
        assertEquals(inUse(false, false), findFor(SupplyMother.randomCups(), prefix.toUpperCase()));
        assertEquals(inUse(false, false), findFor(SupplyMother.randomCups(), null));
    }

    private SupplySeriesKeysInUse findFor(String code, String prefix) {
        return getSupplyRepository.findSeriesKeysInUse(
                new SupplySeriesKeys(SupplyId.of(UUID.randomUUID()), code, prefix));
    }

    private static SupplySeriesKeysInUse inUse(boolean cups, boolean prefix) {
        return new SupplySeriesKeysInUse(cups, prefix);
    }

    private void store(String code, String prefix) {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        User owner = UserMother.randomUser();
        owner.enable();
        createUserRepository.create(owner);
        createMembershipRepository.create(community.getId(), owner.getId(), CommunityRole.COMMUNITY_MEMBER);
        Supply supply = createSupplyRepository.create(SupplyMother.random(owner).withCode(code)
                        .withShelly(prefix == null ? null : new SupplyShelly.Builder().withMqttPrefix(prefix).build())
                        .build(),
                UserId.of(owner.getId()), community.getId());
        supplies.add(supply);
    }
}
