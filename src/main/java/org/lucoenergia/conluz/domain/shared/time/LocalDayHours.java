package org.lucoenergia.conluz.domain.shared.time;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * The hours of a local calendar day and the instant each of them starts at.
 *
 * <p>A local day lasts 23 hours when the clocks go forward, 25 when they go back and 24 otherwise, so its hours are
 * identified by their position from the day's start rather than by a local time: the n-th hour starts (n - 1) hours
 * after local midnight. Local times repeat on the day the clocks go back and are skipped on the day they go forward;
 * elapsed time from the day's start never is.</p>
 */
public final class LocalDayHours {

    private static final Duration ONE_HOUR = Duration.ofHours(1);

    private LocalDayHours() {
    }

    /**
     * @return the instant the local day starts at: its local midnight in {@code zone}
     */
    public static Instant startOf(LocalDate date, ZoneId zone) {
        return date.atStartOfDay(zone).toInstant();
    }

    /**
     * @return the number of hours of the local day in {@code zone}: 23, 24 or 25
     */
    public static int hoursIn(LocalDate date, ZoneId zone) {
        return (int) Duration.between(startOf(date, zone), startOf(date.plusDays(1), zone)).toHours();
    }

    /**
     * @param position the 1-based position of the hour in the local day
     * @return the instant the hour at {@code position} starts at: the day's start plus (position - 1) hours
     */
    public static Instant startOfHour(LocalDate date, int position, ZoneId zone) {
        return startOfHour(startOf(date, zone), position);
    }

    /**
     * @param dayStart the instant the local day starts at, as {@link #startOf} gives it
     * @param position the 1-based position of the hour in the local day
     * @return the instant the hour at {@code position} starts at: {@code dayStart} plus (position - 1) hours
     */
    public static Instant startOfHour(Instant dayStart, int position) {
        return dayStart.plus(ONE_HOUR.multipliedBy(position - 1L));
    }
}
