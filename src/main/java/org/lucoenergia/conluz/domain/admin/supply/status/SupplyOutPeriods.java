package org.lucoenergia.conluz.domain.admin.supply.status;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Derives the periods during which a supply is out of its community from its status changes (SUP-013, SUP-016), and
 * finds the first of them that a coefficient period overlaps. It is the single definition of a supply's out periods:
 * the status actions and the coefficient date writes both use it.
 */
public final class SupplyOutPeriods {

    private SupplyOutPeriods() {
    }

    /**
     * The supply's out periods, in date order.
     *
     * <p>A supply with no change keeps its current status for its whole history (SUP-016): out from the start if it is
     * disabled, never out if it is enabled. Otherwise, its status before its first change is the opposite of that
     * change, so a first change that enables the supply at E means it was out until E. A period left empty by a change
     * undone the same day is dropped, and two periods that meet are one.
     *
     * @param changes          the supply's changes, ordered by effective date and then by the order they were recorded
     * @param currentlyEnabled the supply's current status, which only counts when it has no change
     */
    public static List<SupplyOutPeriod> of(List<SupplyStatusChange> changes, boolean currentlyEnabled) {
        if (changes.isEmpty()) {
            return currentlyEnabled ? List.of() : List.of(new SupplyOutPeriod(null, null));
        }
        List<SupplyOutPeriod> periods = new ArrayList<>();
        boolean out = changes.get(0).isEnabled();
        LocalDate outSince = null;
        for (SupplyStatusChange change : changes) {
            LocalDate date = change.getEffectiveDate();
            if (!change.isEnabled() && !out) {
                out = true;
                outSince = date;
            } else if (change.isEnabled() && out) {
                out = false;
                add(periods, outSince, date);
            }
        }
        if (out) {
            add(periods, outSince, null);
        }
        return List.copyOf(periods);
    }

    /**
     * The first out period that the half-open period {@code [validFrom, validTo)} overlaps.
     *
     * @param validFrom  the first day of the period
     * @param validTo    the day after the period, or {@code null} when it is open
     * @param outPeriods the out periods, in date order
     */
    public static Optional<SupplyOutPeriod> firstOverlap(LocalDate validFrom, LocalDate validTo,
                                                         List<SupplyOutPeriod> outPeriods) {
        return outPeriods.stream().filter(period -> period.overlaps(validFrom, validTo)).findFirst();
    }

    /**
     * The first out period that the half-open period of instants {@code [validFrom, validTo)} overlaps, such as a
     * coefficient's, with each day of the out periods starting at midnight in {@code zone}.
     *
     * @param validFrom  the first instant of the period
     * @param validTo    the first instant after the period, or {@code null} when it is open
     * @param zone       the zone the out periods' days are in
     * @param outPeriods the out periods, in date order
     */
    public static Optional<SupplyOutPeriod> firstOverlap(Instant validFrom, Instant validTo, ZoneId zone,
                                                         List<SupplyOutPeriod> outPeriods) {
        return outPeriods.stream().filter(period -> period.overlaps(validFrom, validTo, zone)).findFirst();
    }

    private static void add(List<SupplyOutPeriod> periods, LocalDate from, LocalDate to) {
        if (from != null && to != null && !from.isBefore(to)) {
            return;
        }
        if (!periods.isEmpty()) {
            SupplyOutPeriod last = periods.get(periods.size() - 1);
            if (last.to() != null && last.to().equals(from)) {
                periods.set(periods.size() - 1, new SupplyOutPeriod(last.from(), to));
                return;
            }
        }
        periods.add(new SupplyOutPeriod(from, to));
    }
}
