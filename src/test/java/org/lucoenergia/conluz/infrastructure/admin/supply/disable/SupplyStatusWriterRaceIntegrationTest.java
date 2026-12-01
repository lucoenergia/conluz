package org.lucoenergia.conluz.infrastructure.admin.supply.disable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.disable.DisableSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.update.UpdateSupplyDto;
import org.lucoenergia.conluz.domain.admin.supply.update.UpdateSupplyService;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.UserPersonalId;
import org.lucoenergia.conluz.infrastructure.admin.supply.create.BaseSupplyCreationRaceTest;
import org.lucoenergia.conluz.infrastructure.admin.supply.sync.DatadisSupplyUpdateStep;
import org.lucoenergia.conluz.infrastructure.admin.supply.DatadisSupplyMother;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Races a status change of a supply against the other writers of the supply row (SUP-017): each writer reads the
 * supply before the status change commits, and writes it after. Commits, since the race is between two transactions.
 */
class SupplyStatusWriterRaceIntegrationTest extends BaseSupplyCreationRaceTest {

    @Autowired
    private DisableSupplyService disableSupplyService;
    @Autowired
    private UpdateSupplyService updateSupplyService;
    @Autowired
    private DatadisSupplyUpdateStep datadisSupplyUpdateStep;

    @Test
    @DisplayName("SUP-017 AC11 an update of a supply that read it before a disable committed, and writes it after, "
            + "keeps it disabled")
    void anUpdateWrittenAfterADisableKeepsTheSupplyDisabled() throws Exception {
        Community community = newCommunity();
        Supply supply = createSupply(newMemberOf(community), community, SupplyMother.randomCups());

        Throwable update = runWhileHeld(
                () -> disable(supply),
                () -> updateSupplyService.update(SupplyId.of(supply.getId()), new UpdateSupplyDto.Builder()
                        .code(supply.getCode()).name(supply.getName()).address("Calle Nueva 2")
                        .addressRef(supply.getAddressRef()).build()));

        assertThat(update).isNull();
        assertThat(jdbcTemplate.queryForObject("SELECT address FROM supplies WHERE id = ?", String.class,
                supply.getId())).isEqualTo("Calle Nueva 2");
        assertThat(enabled(supply)).isFalse();
    }

    @Test
    @DisplayName("SUP-017 AC11 a Datadis supply sync that read the supply before a disable committed, and writes it "
            + "after, keeps it disabled")
    void aDatadisSyncWrittenAfterADisableKeepsTheSupplyDisabled() throws Exception {
        Community community = newCommunity();
        User owner = newMemberOf(community);
        // A blank address is one the sync fills from Datadis, so the sync writes the supply row itself
        Supply supply = createSupplyService.create(SupplyMother.random(owner)
                        .withCode(SupplyMother.randomCups()).withAddress(" ").build(),
                UserPersonalId.of(owner.getPersonalId()), community.getId());

        Throwable sync = runWhileHeld(
                () -> disable(supply),
                () -> datadisSupplyUpdateStep.update(SupplyId.of(supply.getId()), DatadisSupplyMother
                        .random(supply.getCode()).withAddress("Calle Datadis 1").withDistributor("DISTRIBUTOR")
                        .build()));

        assertThat(sync).isNull();
        assertThat(jdbcTemplate.queryForObject("SELECT address FROM supplies WHERE id = ?", String.class,
                supply.getId())).isEqualTo("Calle Datadis 1");
        assertThat(enabled(supply)).isFalse();
    }

    private void disable(Supply supply) {
        disableSupplyService.disable(SupplyId.of(supply.getId()), LocalDate.of(2025, 12, 1),
                UserId.of(supply.getUser().getId()));
    }

    private boolean enabled(Supply supply) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("SELECT enabled FROM supplies WHERE id = ?",
                Boolean.class, supply.getId()));
    }
}
