package org.lucoenergia.conluz.domain.admin.supply.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.shared.SupplyId;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SupplyOutPeriodsTest {

    private static final SupplyId SUPPLY = SupplyId.of(UUID.randomUUID());

    @Test
    @DisplayName("SUP-016 an enabled supply with no change is never out")
    void anEnabledSupplyWithNoChangeIsNeverOut() {
        assertEquals(List.of(), SupplyOutPeriods.of(List.of(), true));
    }

    @Test
    @DisplayName("SUP-016 a disabled supply with no change is out for its whole history")
    void aDisabledSupplyWithNoChangeIsOutForItsWholeHistory() {
        assertEquals(List.of(new SupplyOutPeriod(null, null)), SupplyOutPeriods.of(List.of(), false));
    }

    @Test
    @DisplayName("SUP-016 a supply whose first change enables it was out until that change")
    void aSupplyWhoseFirstChangeEnablesItWasOutUntilThatChange() {
        List<SupplyStatusChange> changes = changes(enable("2024-03-01"), disable("2026-07-01"));

        assertEquals(List.of(period(null, "2024-03-01"), period("2026-07-01", null)),
                SupplyOutPeriods.of(changes, false));
    }

    @Test
    @DisplayName("SUP-019 every exit and re-entry gives one half-open period, the last one open while the supply is out")
    void everyExitAndReEntryGivesOnePeriod() {
        List<SupplyStatusChange> changes = changes(disable("2025-02-01"), enable("2025-04-01"),
                disable("2025-09-01"), enable("2025-11-01"), disable("2026-03-01"));

        assertEquals(List.of(period("2025-02-01", "2025-04-01"), period("2025-09-01", "2025-11-01"),
                period("2026-03-01", null)), SupplyOutPeriods.of(changes, false));
    }

    @Test
    @DisplayName("SUP-019 a supply enabled after its last exit has no open period")
    void aSupplyEnabledAfterItsLastExitHasNoOpenPeriod() {
        List<SupplyStatusChange> changes = changes(disable("2025-02-01"), enable("2025-04-01"));

        assertEquals(List.of(period("2025-02-01", "2025-04-01")), SupplyOutPeriods.of(changes, true));
    }

    @Test
    @DisplayName("SUP-019 an exit undone the same day leaves no period")
    void anExitUndoneTheSameDayLeavesNoPeriod() {
        List<SupplyStatusChange> changes = changes(disable("2025-02-01"), enable("2025-04-01"),
                disable("2025-06-01"), enable("2025-06-01"));

        assertEquals(List.of(period("2025-02-01", "2025-04-01")), SupplyOutPeriods.of(changes, true));
    }

    @Test
    @DisplayName("SUP-019 a re-entry undone the same day joins the periods on both sides")
    void aReEntryUndoneTheSameDayJoinsThePeriods() {
        List<SupplyStatusChange> changes = changes(disable("2025-02-01"), enable("2025-04-01"),
                disable("2025-04-01"), enable("2025-08-01"));

        assertEquals(List.of(period("2025-02-01", "2025-08-01")), SupplyOutPeriods.of(changes, true));
    }

    @Test
    @DisplayName("SUP-019 a coefficient that ends on the day the supply leaves does not overlap its exit")
    void aCoefficientEndingAtTheExitDoesNotOverlap() {
        List<SupplyOutPeriod> periods = List.of(period("2025-02-01", "2025-04-01"), period("2026-07-01", null));

        assertEquals(Optional.empty(), SupplyOutPeriods.firstOverlap(date("2025-04-01"), date("2026-07-01"), periods));
    }

    @Test
    @DisplayName("SUP-019 a coefficient that starts on the day the supply rejoins does not overlap its absence")
    void aCoefficientStartingAtTheReEntryDoesNotOverlap() {
        List<SupplyOutPeriod> periods = List.of(period(null, "2024-03-01"), period("2025-02-01", "2025-04-01"));

        assertEquals(Optional.empty(), SupplyOutPeriods.firstOverlap(date("2025-04-01"), null, periods));
    }

    @Test
    @DisplayName("SUP-019 an open coefficient overlaps an exit after its start, however far")
    void anOpenCoefficientOverlapsALaterExit() {
        List<SupplyOutPeriod> periods = List.of(period(null, "2024-03-01"), period("2030-01-01", null));

        assertEquals(Optional.of(period("2030-01-01", null)),
                SupplyOutPeriods.firstOverlap(date("2024-03-01"), null, periods));
    }

    @Test
    @DisplayName("SUP-019 a coefficient overlaps a period out since the start of history when it starts before the re-entry")
    void aCoefficientOverlapsAnUnboundedStart() {
        List<SupplyOutPeriod> periods = List.of(period(null, "2024-06-01"));

        assertEquals(Optional.of(period(null, "2024-06-01")),
                SupplyOutPeriods.firstOverlap(date("2024-03-01"), date("2024-04-01"), periods));
    }

    @Test
    @DisplayName("SUP-019 a supply out for its whole history overlaps any coefficient")
    void aSupplyOutForItsWholeHistoryOverlapsAnyCoefficient() {
        List<SupplyOutPeriod> periods = List.of(new SupplyOutPeriod(null, null));

        assertTrue(SupplyOutPeriods.firstOverlap(date("2020-01-01"), date("2020-01-02"), periods).isPresent());
    }

    @Test
    @DisplayName("SHA-021 the first of several overlapped out periods is the one reported")
    void theFirstOverlappedPeriodIsReported() {
        List<SupplyOutPeriod> periods = List.of(period("2025-02-01", "2025-04-01"), period("2025-06-01", "2025-07-01"),
                period("2025-09-01", null));

        assertEquals(Optional.of(period("2025-06-01", "2025-07-01")),
                SupplyOutPeriods.firstOverlap(date("2025-05-01"), null, periods));
    }

    @Test
    @DisplayName("SHA-021 a coefficient between two out periods overlaps neither")
    void aCoefficientBetweenTwoPeriodsOverlapsNeither() {
        List<SupplyOutPeriod> periods = List.of(period("2025-02-01", "2025-04-01"), period("2025-09-01", null));

        assertEquals(Optional.empty(), SupplyOutPeriods.firstOverlap(date("2025-04-01"), date("2025-09-01"), periods));
    }

    @Test
    @DisplayName("SUP-019 a history with a new change gives the out periods that change would leave")
    void aHistoryWithANewChangeGivesTheResultingPeriods() {
        SupplyStatusHistory history = new SupplyStatusHistory(SUPPLY, true,
                changes(disable("2025-02-01"), enable("2025-04-01")));

        SupplyStatusHistory next = history.withChange(false, date("2026-07-01"));

        assertEquals(List.of(period("2025-02-01", "2025-04-01"), period("2026-07-01", null)), next.outPeriods());
        assertEquals(List.of(period("2025-02-01", "2025-04-01")), history.outPeriods());
    }

    @Test
    @DisplayName("SUP-019 a history with its last date corrected gives the out periods the correction would leave")
    void aHistoryWithItsLastDateCorrectedGivesTheResultingPeriods() {
        SupplyStatusHistory history = new SupplyStatusHistory(SUPPLY, true,
                changes(disable("2026-09-01"), enable("2026-11-01")));

        assertEquals(List.of(period("2026-09-01", "2026-11-15")),
                history.withLastDateCorrected(date("2026-11-15")).outPeriods());
    }

    @Test
    @DisplayName("SUP-016 enabling a legacy disabled supply leaves it out until the enable date")
    void enablingALegacyDisabledSupplyLeavesItOutUntilTheEnableDate() {
        SupplyStatusHistory legacy = new SupplyStatusHistory(SUPPLY, false, List.of());

        assertEquals(List.of(period(null, "2024-06-01")), legacy.withChange(true, date("2024-06-01")).outPeriods());
    }

    @Test
    @DisplayName("SUP-015 a history without changes has no date to correct")
    void aHistoryWithoutChangesHasNoDateToCorrect() {
        SupplyStatusHistory legacy = new SupplyStatusHistory(SUPPLY, false, List.of());

        assertThrows(IllegalStateException.class, () -> legacy.withLastDateCorrected(date("2024-06-01")));
    }

    @Test
    @DisplayName("SHA-021 a coefficient's instants are compared with the out days starting at midnight in the zone")
    void aCoefficientsInstantsAreComparedAtMidnightInTheZone() {
        ZoneId madrid = ZoneId.of("Europe/Madrid");
        List<SupplyOutPeriod> periods = List.of(period("2025-02-01", "2025-04-01"), period("2026-07-01", null));
        Instant exit = date("2026-07-01").atStartOfDay(madrid).toInstant();
        Instant reEntry = date("2025-04-01").atStartOfDay(madrid).toInstant();

        assertEquals(Optional.empty(), SupplyOutPeriods.firstOverlap(reEntry, exit, madrid, periods));
        assertEquals(Optional.of(period("2026-07-01", null)),
                SupplyOutPeriods.firstOverlap(reEntry, exit.plusSeconds(1), madrid, periods));
        assertEquals(Optional.of(period("2025-02-01", "2025-04-01")),
                SupplyOutPeriods.firstOverlap(reEntry.minusSeconds(1), null, madrid, periods));
    }

    @Test
    @DisplayName("An out period is never empty")
    void anOutPeriodIsNeverEmpty() {
        assertThrows(IllegalArgumentException.class, () -> period("2025-02-01", "2025-02-01"));
    }

    private static List<SupplyStatusChange> changes(SupplyStatusChange... changes) {
        return new ArrayList<>(List.of(changes));
    }

    private static SupplyStatusChange disable(String date) {
        return change(false, date);
    }

    private static SupplyStatusChange enable(String date) {
        return change(true, date);
    }

    private static SupplyStatusChange change(boolean enabled, String date) {
        return new SupplyStatusChange.Builder()
                .withId(UUID.randomUUID())
                .withSupplyId(SUPPLY)
                .withEnabled(enabled)
                .withEffectiveDate(date(date))
                .build();
    }

    private static SupplyOutPeriod period(String from, String to) {
        return new SupplyOutPeriod(from == null ? null : date(from), to == null ? null : date(to));
    }

    private static LocalDate date(String date) {
        return LocalDate.parse(date);
    }
}
