package org.lucoenergia.conluz.domain.admin.supply.status;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The part of a period during which a supply is in its community: the period minus the supply's out periods
 * (SUP-013, SUP-016), as half-open intervals of instants in chronological order. Possibly empty, possibly split in
 * several pieces. It is the single cut every figure that counts a supply only while it is active applies (ADR-0007 §4).
 *
 * <p>The days of the out periods start at midnight in the zone the activity is built in, converted as every local day
 * of a figure is ({@code LocalDate.atStartOfDay(zone)}), so a day boundary means the same in the cut and in the
 * figure's buckets. Hours are counted on the instant line, so a day with a daylight saving change has 23 or 25.
 */
public final class SupplyActivity {

    private final Instant from;
    private final Instant toExclusive;
    private final List<ActiveInterval> intervals;

    private SupplyActivity(Instant from, Instant toExclusive, List<ActiveInterval> intervals) {
        this.from = from;
        this.toExclusive = toExclusive;
        this.intervals = List.copyOf(intervals);
    }

    /**
     * The active part of the half-open period {@code [from, toExclusive)} of a supply with the given out periods.
     *
     * @param outPeriods the supply's out periods, in date order, as {@link SupplyOutPeriods#of} derives them
     * @param zone       the zone the out periods' days start at midnight in
     */
    public static SupplyActivity of(List<SupplyOutPeriod> outPeriods, Instant from, Instant toExclusive,
                                    ZoneId zone) {
        requirePeriod(from, toExclusive);
        List<ActiveInterval> intervals = new ArrayList<>();
        Instant cursor = from;
        for (SupplyOutPeriod out : outPeriods) {
            Instant outFrom = out.from() == null ? null : out.from().atStartOfDay(zone).toInstant();
            Instant outTo = out.to() == null ? null : out.to().atStartOfDay(zone).toInstant();
            if (outFrom != null && outFrom.isAfter(cursor)) {
                add(intervals, cursor, min(outFrom, toExclusive));
            }
            if (outTo == null) {
                cursor = toExclusive;
                break;
            }
            cursor = max(cursor, outTo);
            if (!cursor.isBefore(toExclusive)) {
                break;
            }
        }
        add(intervals, cursor, toExclusive);
        return new SupplyActivity(from, toExclusive, intervals);
    }

    /**
     * The whole period, for a supply that is in its community during all of it.
     *
     * <p>Not for production figures: a figure that calls it ignores the supply's out periods, which ADR-0007 §4
     * forbids. Only tests, the test-only scope constructors, and the reference month resolution kept for the plant
     * surplus claim, which counts every supply by design, may call it; {@code SupplyActivityDefaultsArchTest} enforces
     * that.
     */
    public static SupplyActivity always(Instant from, Instant toExclusive) {
        requirePeriod(from, toExclusive);
        List<ActiveInterval> intervals = new ArrayList<>();
        add(intervals, from, toExclusive);
        return new SupplyActivity(from, toExclusive, intervals);
    }

    /**
     * The active part of the sub-period {@code [subFrom, subToExclusive)}, clipped to this activity's period: the same
     * cut, without reading the out periods again.
     */
    public SupplyActivity within(Instant subFrom, Instant subToExclusive) {
        Instant clippedFrom = max(from, subFrom);
        Instant clippedTo = min(toExclusive, subToExclusive);
        if (!clippedFrom.isBefore(clippedTo)) {
            // A sub-period outside this one: an empty period, anchored at its start.
            return new SupplyActivity(subFrom, subFrom, List.of());
        }
        List<ActiveInterval> clipped = new ArrayList<>();
        for (ActiveInterval interval : intervals) {
            add(clipped, max(interval.from(), clippedFrom), min(interval.toExclusive(), clippedTo));
        }
        return new SupplyActivity(clippedFrom, clippedTo, clipped);
    }

    /**
     * The first instant of the period, inclusive.
     */
    public Instant getFrom() {
        return from;
    }

    /**
     * The first instant after the period.
     */
    public Instant getToExclusive() {
        return toExclusive;
    }

    /**
     * The active intervals, in chronological order, disjoint and never touching.
     */
    public List<ActiveInterval> intervals() {
        return intervals;
    }

    /**
     * Whether the supply is in its community at {@code instant}. An instant outside the period is not active.
     */
    public boolean isActiveAt(Instant instant) {
        return intervals.stream().anyMatch(interval -> interval.contains(instant));
    }

    /**
     * Whether the supply is in its community during any part of the period. Its active intervals start and end at
     * local midnight or at the period's own bounds, so in a period of whole hours this is having an active hour; only
     * a period shorter than an hour can be active without one.
     */
    public boolean isActiveInPeriod() {
        return !intervals.isEmpty();
    }

    /**
     * Whether the supply is in its community during the whole period.
     */
    public boolean isActiveThroughout() {
        return intervals.size() == 1 && intervals.get(0).from().equals(from)
                && intervals.get(0).toExclusive().equals(toExclusive);
    }

    /**
     * The supply's active hours in the period: the whole hours of each active interval, counted on the instant line.
     * For a supply active during the whole period it is the period's own hour count.
     */
    public long activeHours() {
        return intervals.stream().mapToLong(ActiveInterval::hours).sum();
    }

    /**
     * The supply's active hours in the bucket {@code [bucketFrom, bucketToExclusive)} -- a day, a month or an hour of a
     * series -- clipped to the period.
     */
    public long activeHours(Instant bucketFrom, Instant bucketToExclusive) {
        return within(bucketFrom, bucketToExclusive).activeHours();
    }

    private static void requirePeriod(Instant from, Instant toExclusive) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(toExclusive, "toExclusive");
        if (toExclusive.isBefore(from)) {
            throw new IllegalArgumentException("A period must not end before it starts: " + from + " to "
                    + toExclusive);
        }
    }

    private static void add(List<ActiveInterval> intervals, Instant from, Instant toExclusive) {
        if (from.isBefore(toExclusive)) {
            intervals.add(new ActiveInterval(from, toExclusive));
        }
    }

    private static Instant min(Instant left, Instant right) {
        return left.isBefore(right) ? left : right;
    }

    private static Instant max(Instant left, Instant right) {
        return left.isAfter(right) ? left : right;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof SupplyActivity that)) {
            return false;
        }
        return from.equals(that.from) && toExclusive.equals(that.toExclusive) && intervals.equals(that.intervals);
    }

    @Override
    public int hashCode() {
        return Objects.hash(from, toExclusive, intervals);
    }

    @Override
    public String toString() {
        return "SupplyActivity{from=" + from + ", toExclusive=" + toExclusive + ", intervals=" + intervals + '}';
    }
}
