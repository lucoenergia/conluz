package org.lucoenergia.conluz.domain.admin.supply.status;

import java.time.LocalDate;

/**
 * A period during which a supply is out of its community (ADR-0007), half-open: {@code [from, to)}.
 *
 * @param from the day the supply left, or {@code null} when it was out from the start of its history (SUP-016)
 * @param to   the day the supply rejoined, or {@code null} when it is still out
 */
public record SupplyOutPeriod(LocalDate from, LocalDate to) {

    public SupplyOutPeriod {
        if (from != null && to != null && !from.isBefore(to)) {
            throw new IllegalArgumentException("An out period must not be empty: " + from + " to " + to);
        }
    }

    /**
     * Whether this period overlaps the half-open period {@code [validFrom, validTo)}.
     *
     * @param validFrom the first day of the other period
     * @param validTo   the day after the other period, or {@code null} when it is open
     */
    public boolean overlaps(LocalDate validFrom, LocalDate validTo) {
        boolean startsBeforeItEnds = from == null || validTo == null || from.isBefore(validTo);
        boolean endsAfterItStarts = to == null || validFrom.isBefore(to);
        return startsBeforeItEnds && endsAfterItStarts;
    }
}
