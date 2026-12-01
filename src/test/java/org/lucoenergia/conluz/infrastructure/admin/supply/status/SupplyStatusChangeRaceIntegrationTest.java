package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException;
import org.lucoenergia.conluz.domain.admin.supply.delete.DeleteSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.disable.DisableSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyAlreadyDisabledException;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.supply.create.BaseSupplyCreationRaceTest;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Races the status actions of a supply against each other and against its deletion (SUP-018). Commits, since the race
 * is between two transactions; the changes go with their supply, which the base class deletes.
 */
class SupplyStatusChangeRaceIntegrationTest extends BaseSupplyCreationRaceTest {

    /** Before the test clock's today, 2026-01-01. */
    private static final LocalDate JULY_1 = LocalDate.of(2025, 7, 1);
    private static final LocalDate SEPTEMBER_1 = LocalDate.of(2025, 9, 1);

    @Autowired
    private DisableSupplyService disableSupplyService;
    @Autowired
    private DeleteSupplyService deleteSupplyService;

    @Test
    @DisplayName("SUP-018 AC12 two disables of the same supply run one after the other: the second waits, finds the "
            + "supply disabled and is refused, and one change is recorded")
    void twoDisablesRunOneAfterTheOther() throws Exception {
        Community community = newCommunity();
        User admin = newMemberOf(community);
        Supply supply = createSupply(newMemberOf(community), community, SupplyMother.randomCups());

        Throwable second = runWhileHeld(
                () -> disable(supply, JULY_1, admin),
                () -> disable(supply, SEPTEMBER_1, admin));

        assertThat(second).isInstanceOf(SupplyAlreadyDisabledException.class);
        assertThat(count("SELECT count(*) FROM supply_status_changes WHERE supply_id = ?", supply.getId()))
                .isEqualTo(1);
        assertThat(count("SELECT count(*) FROM supply_status_changes WHERE supply_id = ? AND effective_date = ?",
                supply.getId(), JULY_1)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM supplies WHERE id = ? AND enabled = false", supply.getId()))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("SUP-018 AC12 a supply deleted while it is being disabled waits, and is then deleted with its "
            + "changes, with no foreign-key error")
    void aDeletionDuringADisableWaitsAndDeletesTheChanges() throws Exception {
        Community community = newCommunity();
        User admin = newMemberOf(community);
        Supply supply = createSupply(newMemberOf(community), community, SupplyMother.randomCups());

        Throwable deletion = runWhileHeld(
                () -> disable(supply, JULY_1, admin),
                () -> deleteSupplyService.delete(SupplyId.of(supply.getId())));

        assertThat(deletion).isNull();
        assertThat(count("SELECT count(*) FROM supplies WHERE id = ?", supply.getId())).isZero();
        assertThat(count("SELECT count(*) FROM supply_status_changes WHERE supply_id = ?", supply.getId())).isZero();
    }

    @Test
    @DisplayName("SUP-018 AC12 a supply disabled while it is being deleted waits, finds it gone, and is answered as "
            + "not found, with no foreign-key error")
    void aDisableDuringADeletionFindsTheSupplyGone() throws Exception {
        Community community = newCommunity();
        User admin = newMemberOf(community);
        Supply supply = createSupply(newMemberOf(community), community, SupplyMother.randomCups());

        Throwable disable = runWhileHeld(
                () -> deleteSupplyService.delete(SupplyId.of(supply.getId())),
                () -> disable(supply, JULY_1, admin));

        assertThat(disable).isInstanceOf(SupplyNotFoundException.class);
        assertThat(count("SELECT count(*) FROM supplies WHERE id = ?", supply.getId())).isZero();
        assertThat(count("SELECT count(*) FROM supply_status_changes WHERE supply_id = ?", supply.getId())).isZero();
    }

    private void disable(Supply supply, LocalDate effectiveDate, User admin) {
        disableSupplyService.disable(SupplyId.of(supply.getId()), effectiveDate, UserId.of(admin.getId()));
    }
}
