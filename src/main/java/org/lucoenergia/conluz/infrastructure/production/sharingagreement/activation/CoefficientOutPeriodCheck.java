package org.lucoenergia.conluz.infrastructure.production.sharingagreement.activation;

import org.lucoenergia.conluz.domain.admin.supply.lock.LockSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.SupplyPartitionCoefficient;
import org.lucoenergia.conluz.domain.admin.supply.status.GetSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyOutPeriods;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusHistory;
import org.lucoenergia.conluz.domain.production.sharingagreement.activation.CoefficientActivationError;
import org.lucoenergia.conluz.domain.production.sharingagreement.activation.CoefficientActivationErrorCode;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Refuses a coefficient date write that would put a coefficient above 0 in force while its supply is out of its
 * community (SHA-021). It looks at the write's effects, not its request: every row the write saves, the cascade, the
 * joins and the leaving closures included. A row is checked only when the write places it or extends its period; a
 * write that only shortens a period never adds an overlap, so it is never refused, even on data that already breaks
 * the rule. It runs inside the caller's transaction, after the plant lock of a write.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class CoefficientOutPeriodCheck {

    private static final Comparator<SupplyPartitionCoefficient> BY_START = Comparator
            .comparing(SupplyPartitionCoefficient::getValidFrom)
            .thenComparing(row -> row.getId().toString());

    private final LockSupplyRepository lockSupplyRepository;
    private final GetSupplyStatusChangeRepository getStatusChangeRepository;
    private final CoefficientActivationErrors activationErrors;
    private final ZoneResolver zoneResolver;

    public CoefficientOutPeriodCheck(LockSupplyRepository lockSupplyRepository,
                                     GetSupplyStatusChangeRepository getStatusChangeRepository,
                                     CoefficientActivationErrors activationErrors,
                                     ZoneResolver zoneResolver) {
        this.lockSupplyRepository = lockSupplyRepository;
        this.getStatusChangeRepository = getStatusChangeRepository;
        this.activationErrors = activationErrors;
        this.zoneResolver = zoneResolver;
    }

    /**
     * For a write: locks the supplies of the rows to check against their status actions (SUP-021), in ascending order
     * of their ids, and only then reads their status changes and checks the rows. The write holds the plant lock, so
     * the rows cannot change meanwhile, and a status action on one of the supplies either has committed, and its
     * changes are read, or waits for the write.
     *
     * @param before the rows as they stood before the write, by id; a row missing from it had no period
     * @param writes the rows as the write leaves them
     * @return an error for each row checked whose period overlaps an out period of its supply, empty if there is none
     */
    public List<CoefficientActivationError> lockAndCheck(Map<UUID, SupplyPartitionCoefficient> before,
                                                         Collection<SupplyPartitionCoefficient> writes) {
        List<SupplyPartitionCoefficient> rows = placedOrExtended(before, writes);
        if (rows.isEmpty()) {
            return List.of();
        }
        Set<SupplyId> locked = lockSupplyRepository.lockAllAsReferenced(supplyIds(rows));
        // A supply that holds coefficients is never deleted (SUP-001), so this is answered as a coefficient gone
        List<CoefficientActivationError> gone = rows.stream()
                .filter(row -> !locked.contains(SupplyId.of(row.getSupplyId())))
                .map(row -> activationErrors.error(CoefficientActivationErrorCode.COEFFICIENT_NOT_IN_AGREEMENT,
                        row.getId(), null))
                .toList();
        return gone.isEmpty() ? check(rows) : gone;
    }

    /**
     * For a preview: the same check, without any lock (SHA-014).
     */
    public List<CoefficientActivationError> check(Map<UUID, SupplyPartitionCoefficient> before,
                                                  Collection<SupplyPartitionCoefficient> writes) {
        List<SupplyPartitionCoefficient> rows = placedOrExtended(before, writes);
        return rows.isEmpty() ? List.of() : check(rows);
    }

    private List<CoefficientActivationError> check(List<SupplyPartitionCoefficient> rows) {
        Map<SupplyId, SupplyStatusHistory> histories = getStatusChangeRepository.findHistories(supplyIds(rows));
        // The zone the coefficients' dates were written in
        ZoneId zone = zoneResolver.resolveApplicationZoneId();
        List<CoefficientActivationError> errors = new ArrayList<>();
        for (SupplyPartitionCoefficient row : rows) {
            SupplyStatusHistory history = histories.get(SupplyId.of(row.getSupplyId()));
            if (history != null) {
                SupplyOutPeriods.firstOverlap(row.getValidFrom(), row.getValidTo(), zone, history.outPeriods())
                        .ifPresent(period -> errors.add(activationErrors.outOfCommunity(row, period)));
            }
        }
        return errors;
    }

    /**
     * The rows above 0 whose period the write places or extends, by start: a row with no period before, a start moved
     * earlier, or an end moved later or removed.
     */
    static List<SupplyPartitionCoefficient> placedOrExtended(Map<UUID, SupplyPartitionCoefficient> before,
                                                             Collection<SupplyPartitionCoefficient> writes) {
        return writes.stream()
                .filter(row -> row.getValidFrom() != null && row.getCoefficient().signum() > 0)
                .filter(row -> placesOrExtends(before.get(row.getId()), row))
                .sorted(BY_START)
                .toList();
    }

    private static boolean placesOrExtends(SupplyPartitionCoefficient before, SupplyPartitionCoefficient after) {
        if (before == null || before.getValidFrom() == null) {
            return true;
        }
        boolean startsEarlier = after.getValidFrom().isBefore(before.getValidFrom());
        boolean endsLater = before.getValidTo() != null
                && (after.getValidTo() == null || after.getValidTo().isAfter(before.getValidTo()));
        return startsEarlier || endsLater;
    }

    private static Set<SupplyId> supplyIds(List<SupplyPartitionCoefficient> rows) {
        Set<SupplyId> ids = new LinkedHashSet<>();
        rows.forEach(row -> ids.add(SupplyId.of(row.getSupplyId())));
        return ids;
    }
}
