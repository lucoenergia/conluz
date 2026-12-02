package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException;
import org.lucoenergia.conluz.domain.admin.supply.delete.DeleteSupplyRecordService;
import org.lucoenergia.conluz.domain.admin.supply.disable.DisableSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.enable.EnableSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.status.CorrectSupplyStatusDateService;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyAlreadyDisabledException;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusDateBeforePreviousException;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.supply.create.BaseSupplyCreationRaceTest;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Races the status actions of a supply, disabling, enabling and correcting the date of its last change, against
 * each other and against its deletion (SUP-018). Commits, since the race is between two transactions; the changes
 * and their corrections go with their supply, which the base class deletes.
 */
class SupplyStatusChangeRaceIntegrationTest extends BaseSupplyCreationRaceTest {

    /** Before the test clock's today, 2026-01-01. */
    private static final LocalDate JULY_1 = LocalDate.of(2025, 7, 1);
    private static final LocalDate AUGUST_1 = LocalDate.of(2025, 8, 1);
    private static final LocalDate SEPTEMBER_1 = LocalDate.of(2025, 9, 1);
    private static final LocalDate OCTOBER_1 = LocalDate.of(2025, 10, 1);
    private static final LocalDate NOVEMBER_15 = LocalDate.of(2025, 11, 15);

    @Autowired
    private DisableSupplyService disableSupplyService;
    @Autowired
    private DeleteSupplyRecordService deleteSupplyRecordService;
    @Autowired
    private EnableSupplyService enableSupplyService;
    @Autowired
    private CorrectSupplyStatusDateService correctSupplyStatusDateService;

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
                () -> deleteSupplyRecordService.delete(SupplyId.of(supply.getId())));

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
                () -> deleteSupplyRecordService.delete(SupplyId.of(supply.getId())),
                () -> disable(supply, JULY_1, admin));

        assertThat(disable).isInstanceOf(SupplyNotFoundException.class);
        assertThat(count("SELECT count(*) FROM supplies WHERE id = ?", supply.getId())).isZero();
        assertThat(count("SELECT count(*) FROM supply_status_changes WHERE supply_id = ?", supply.getId())).isZero();
    }

    @Test
    @DisplayName("SUP-018 AC12 a disable made while the last change's date is being corrected waits, reads the "
            + "corrected date, and is refused when its own date is before it")
    void aDisableDuringACorrectionReadsTheCorrectedDate() throws Exception {
        Community community = newCommunity();
        User admin = newMemberOf(community);
        Supply supply = disabledThenEnabled(community, admin);

        Throwable disable = runWhileHeld(
                () -> correct(supply, NOVEMBER_15, admin),
                () -> disable(supply, OCTOBER_1, admin));

        assertThat(disable).isInstanceOf(SupplyStatusDateBeforePreviousException.class);
        assertThat(datesInTheOrderTheyWereRecorded(supply)).containsExactly(JULY_1, NOVEMBER_15);
    }

    @Test
    @DisplayName("SUP-018 AC12 a correction made while the supply is being disabled waits, and corrects the new last "
            + "change, bounded by the change before it")
    void aCorrectionDuringADisableCorrectsTheNewLastChange() throws Exception {
        Community community = newCommunity();
        User admin = newMemberOf(community);
        Supply supply = disabledThenEnabled(community, admin);

        Throwable correction = runWhileHeld(
                () -> disable(supply, OCTOBER_1, admin),
                () -> correct(supply, AUGUST_1, admin));

        assertThat(correction).isInstanceOf(SupplyStatusDateBeforePreviousException.class);
        assertThat(datesInTheOrderTheyWereRecorded(supply)).containsExactly(JULY_1, SEPTEMBER_1, OCTOBER_1);
        assertThat(count("SELECT count(*) FROM supply_status_change_corrections")).isZero();
    }

    /**
     * Disabled on 2025-07-01 and enabled on 2025-09-01.
     */
    private Supply disabledThenEnabled(Community community, User admin) {
        Supply supply = createSupply(newMemberOf(community), community, SupplyMother.randomCups());
        disable(supply, JULY_1, admin);
        enableSupplyService.enable(SupplyId.of(supply.getId()), SEPTEMBER_1, UserId.of(admin.getId()));
        return supply;
    }

    private void correct(Supply supply, LocalDate effectiveDate, User admin) {
        correctSupplyStatusDateService.correct(SupplyId.of(supply.getId()), effectiveDate, UserId.of(admin.getId()));
    }

    private List<LocalDate> datesInTheOrderTheyWereRecorded(Supply supply) {
        return jdbcTemplate.queryForList("SELECT effective_date FROM supply_status_changes WHERE supply_id = ? "
                + "ORDER BY recorded_sequence", LocalDate.class, supply.getId());
    }

    private void disable(Supply supply, LocalDate effectiveDate, User admin) {
        disableSupplyService.disable(SupplyId.of(supply.getId()), effectiveDate, UserId.of(admin.getId()));
    }
}
