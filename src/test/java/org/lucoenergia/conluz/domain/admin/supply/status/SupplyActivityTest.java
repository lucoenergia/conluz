package org.lucoenergia.conluz.domain.admin.supply.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.shared.SupplyId;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The period most cases use is July 2026 in Madrid, {@code [2026-07-01T00:00+02:00, 2026-08-01T00:00+02:00)}: 744
 * hours. A supply out since 15 July keeps the 14 days before, 336 hours (#652).
 */
class SupplyActivityTest {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final SupplyId SUPPLY = SupplyId.of(UUID.randomUUID());
    private static final Instant JULY = midnight("2026-07-01");
    private static final Instant AUGUST = midnight("2026-08-01");

    @Test
    @DisplayName("ENM-010 a supply never out is active during the whole period")
    void aSupplyNeverOutIsActiveDuringTheWholePeriod() {
        SupplyActivity activity = SupplyActivity.of(List.of(), JULY, AUGUST, MADRID);

        assertEquals(List.of(new ActiveInterval(JULY, AUGUST)), activity.intervals());
        assertEquals(744, activity.activeHours());
        assertTrue(activity.isActiveThroughout());
    }

    @Test
    @DisplayName("ENM-010 a supply that leaves mid-period is active until local midnight of its exit")
    void aSupplyThatLeavesMidPeriodIsActiveUntilItsExit() {
        SupplyActivity activity = SupplyActivity.of(List.of(out("2026-07-15", null)), JULY, AUGUST, MADRID);

        assertEquals(List.of(new ActiveInterval(JULY, midnight("2026-07-15"))), activity.intervals());
        assertEquals(336, activity.activeHours());
        assertTrue(activity.isActiveAt(Instant.parse("2026-07-14T21:59:59Z")));
        assertFalse(activity.isActiveAt(Instant.parse("2026-07-14T22:00:00Z")));
        assertFalse(activity.isActiveThroughout());
    }

    @Test
    @DisplayName("ENM-010 a supply that leaves on the first day of the period has no active hour in it")
    void aSupplyThatLeavesAtThePeriodStartHasNoActiveHour() {
        SupplyActivity activity = SupplyActivity.of(List.of(out("2026-07-01", null)), JULY, AUGUST, MADRID);

        assertEquals(List.of(), activity.intervals());
        assertEquals(0, activity.activeHours());
        assertFalse(activity.hasActiveHour());
    }

    @Test
    @DisplayName("ENM-010 a supply that leaves on the day after the period is active during all of it")
    void aSupplyThatLeavesAtThePeriodEndIsActiveDuringAllOfIt() {
        SupplyActivity activity = SupplyActivity.of(List.of(out("2026-08-01", null)), JULY, AUGUST, MADRID);

        assertEquals(List.of(new ActiveInterval(JULY, AUGUST)), activity.intervals());
        assertTrue(activity.isActiveThroughout());
    }

    @Test
    @DisplayName("ENM-010 a supply that rejoins is active again from local midnight of its return")
    void aSupplyThatRejoinsIsActiveAgainFromItsReturn() {
        SupplyActivity activity = SupplyActivity.of(List.of(out("2026-07-15", "2026-09-01")), JULY,
                midnight("2026-10-01"), MADRID);

        assertEquals(List.of(new ActiveInterval(JULY, midnight("2026-07-15")),
                new ActiveInterval(midnight("2026-09-01"), midnight("2026-10-01"))), activity.intervals());
        assertEquals(336 + 720, activity.activeHours());
    }

    @Test
    @DisplayName("ENM-010 several out periods leave the hours between them active")
    void severalOutPeriodsLeaveTheHoursBetweenThemActive() {
        SupplyActivity activity = SupplyActivity.of(List.of(out("2026-07-03", "2026-07-05"),
                out("2026-07-10", "2026-07-20"), out("2026-07-25", null)), JULY, AUGUST, MADRID);

        assertEquals(List.of(new ActiveInterval(JULY, midnight("2026-07-03")),
                new ActiveInterval(midnight("2026-07-05"), midnight("2026-07-10")),
                new ActiveInterval(midnight("2026-07-20"), midnight("2026-07-25"))), activity.intervals());
        assertEquals((2 + 5 + 5) * 24, activity.activeHours());
    }

    @Test
    @DisplayName("ENM-010 SUP-016 a legacy disabled supply with no change has no active hour in any period")
    void aLegacyDisabledSupplyHasNoActiveHour() {
        List<SupplyOutPeriod> outPeriods = SupplyOutPeriods.of(List.of(), false);

        assertEquals(List.of(), SupplyActivity.of(outPeriods, JULY, AUGUST, MADRID).intervals());
        assertEquals(List.of(), SupplyActivity.of(outPeriods, Instant.EPOCH, AUGUST, MADRID).intervals());
    }

    @Test
    @DisplayName("ENM-010 SUP-016 a supply out from the start of its history is active from its first enable")
    void aSupplyOutFromTheStartIsActiveFromItsFirstEnable() {
        SupplyActivity activity = SupplyActivity.of(List.of(out(null, "2026-07-20")), JULY, AUGUST, MADRID);

        assertEquals(List.of(new ActiveInterval(midnight("2026-07-20"), AUGUST)), activity.intervals());
    }

    @Test
    @DisplayName("ENM-010 a change undone the same day leaves the supply active as if never disabled")
    void aSameDayUndoLeavesTheSupplyActive() {
        List<SupplyOutPeriod> outPeriods = SupplyOutPeriods.of(List.of(change(false, "2026-07-15"),
                change(true, "2026-07-15")), true);

        assertEquals(SupplyActivity.of(List.of(), JULY, AUGUST, MADRID),
                SupplyActivity.of(outPeriods, JULY, AUGUST, MADRID));
    }

    @Test
    @DisplayName("ENM-010 the day the clocks go forward has 23 active hours, the day they go back 25")
    void daylightSavingDaysHave23And25ActiveHours() {
        SupplyActivity spring = SupplyActivity.of(List.of(out(null, "2026-03-29"), out("2026-03-30", null)),
                midnight("2026-03-28"), midnight("2026-03-31"), MADRID);
        SupplyActivity autumn = SupplyActivity.of(List.of(out(null, "2026-10-25"), out("2026-10-26", null)),
                midnight("2026-10-24"), midnight("2026-10-27"), MADRID);

        assertEquals(23, spring.activeHours());
        assertEquals(25, autumn.activeHours());
        assertEquals(List.of(new ActiveInterval(Instant.parse("2026-10-24T22:00:00Z"),
                Instant.parse("2026-10-25T23:00:00Z"))), autumn.intervals());
    }

    @Test
    @DisplayName("ENM-010 a bucket counts only the active hours it holds, clipped to the period")
    void aBucketCountsOnlyItsActiveHours() {
        SupplyActivity activity = SupplyActivity.of(List.of(out("2026-07-15", null)), JULY, AUGUST, MADRID);

        assertEquals(24, activity.activeHours(midnight("2026-07-14"), midnight("2026-07-15")));
        assertEquals(0, activity.activeHours(midnight("2026-07-15"), midnight("2026-07-16")));
        assertEquals(336, activity.activeHours(midnight("2026-06-01"), midnight("2026-09-01")));
        assertEquals(List.of(new ActiveInterval(midnight("2026-07-10"), midnight("2026-07-15"))),
                activity.within(midnight("2026-07-10"), midnight("2026-07-20")).intervals());
    }

    @Test
    @DisplayName("A period that does not start at midnight is cut at the out periods' midnights only")
    void aPeriodThatDoesNotStartAtMidnightIsCutOnlyAtMidnights() {
        Instant start = Instant.parse("2026-07-14T08:30:00Z");
        SupplyActivity activity = SupplyActivity.of(List.of(out("2026-07-15", null)), start, AUGUST, MADRID);

        assertEquals(List.of(new ActiveInterval(start, midnight("2026-07-15"))), activity.intervals());
        assertEquals(13, activity.activeHours());
    }

    private static SupplyOutPeriod out(String from, String to) {
        return new SupplyOutPeriod(from == null ? null : LocalDate.parse(from),
                to == null ? null : LocalDate.parse(to));
    }

    private static SupplyStatusChange change(boolean enabled, String date) {
        return new SupplyStatusChange.Builder()
                .withId(UUID.randomUUID())
                .withSupplyId(SUPPLY)
                .withEnabled(enabled)
                .withEffectiveDate(LocalDate.parse(date))
                .build();
    }

    private static Instant midnight(String date) {
        return LocalDate.parse(date).atStartOfDay(MADRID).toInstant();
    }
}
