package org.lucoenergia.conluz.domain.admin.supply.status;

import org.lucoenergia.conluz.domain.shared.SupplyId;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * A supply's current status and every status change recorded for it, from which its out periods are derived.
 *
 * @param supplyId the supply
 * @param enabled  the supply's current status
 * @param changes  its changes, ordered by effective date and then by the order they were recorded (SUP-014)
 */
public record SupplyStatusHistory(SupplyId supplyId, boolean enabled, List<SupplyStatusChange> changes) {

    public SupplyStatusHistory {
        changes = List.copyOf(changes);
    }

    /**
     * The periods during which the supply is out of its community, in date order (SUP-016).
     */
    public List<SupplyOutPeriod> outPeriods() {
        return SupplyOutPeriods.of(changes, enabled);
    }

    /**
     * The history as a new status change at {@code effectiveDate} would leave it. The date is expected not to be
     * before the last change's (SUP-014), so the change is the last one.
     */
    public SupplyStatusHistory withChange(boolean enabled, LocalDate effectiveDate) {
        List<SupplyStatusChange> next = new ArrayList<>(changes);
        next.add(change(enabled, effectiveDate));
        return new SupplyStatusHistory(supplyId, enabled, next);
    }

    /**
     * The history as correcting the date of its last change to {@code effectiveDate} would leave it (SUP-015). The date
     * is expected not to be before the change before it, so the corrected change stays the last one.
     */
    public SupplyStatusHistory withLastDateCorrected(LocalDate effectiveDate) {
        if (changes.isEmpty()) {
            throw new IllegalStateException("A supply without status changes has no date to correct");
        }
        List<SupplyStatusChange> next = new ArrayList<>(changes);
        SupplyStatusChange last = next.remove(next.size() - 1);
        next.add(change(last.isEnabled(), effectiveDate));
        return new SupplyStatusHistory(supplyId, enabled, next);
    }

    private SupplyStatusChange change(boolean enabled, LocalDate effectiveDate) {
        return new SupplyStatusChange.Builder()
                .withSupplyId(supplyId)
                .withEnabled(enabled)
                .withEffectiveDate(effectiveDate)
                .build();
    }
}
