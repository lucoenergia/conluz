package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.lucoenergia.conluz.domain.admin.supply.status.GetSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivity;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivityResolver;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyOutPeriod;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusHistory;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the histories of every supply at once and cuts the period at their out periods.
 *
 * <p>A {@code @Component} rather than a {@code @Service}, as {@code ReferenceMonthResolverImpl} is: it touches no JPA
 * entity itself, and its one read runs in the repository's own read-only transaction or in the caller's.
 *
 * <h2>Query cost</h2>
 *
 * <p>One query, whatever the number of supplies.
 */
@Component
public class SupplyActivityResolverImpl implements SupplyActivityResolver {

    /** The out periods of a supply that no longer exists: it has no active hour. */
    private static final List<SupplyOutPeriod> OUT_FOR_EVER = List.of(new SupplyOutPeriod(null, null));

    private final GetSupplyStatusChangeRepository getSupplyStatusChangeRepository;

    public SupplyActivityResolverImpl(GetSupplyStatusChangeRepository getSupplyStatusChangeRepository) {
        this.getSupplyStatusChangeRepository = getSupplyStatusChangeRepository;
    }

    @Override
    public Map<SupplyId, SupplyActivity> activity(Collection<SupplyId> supplyIds, Instant from, Instant toExclusive,
                                                  ZoneId zone) {
        if (supplyIds.isEmpty()) {
            return Map.of();
        }
        Map<SupplyId, SupplyStatusHistory> histories = getSupplyStatusChangeRepository.findHistories(supplyIds);
        Map<SupplyId, SupplyActivity> activity = new LinkedHashMap<>();
        for (SupplyId supplyId : supplyIds) {
            SupplyStatusHistory history = histories.get(supplyId);
            List<SupplyOutPeriod> outPeriods = history == null ? OUT_FOR_EVER : history.outPeriods();
            activity.put(supplyId, SupplyActivity.of(outPeriods, from, toExclusive, zone));
        }
        return activity;
    }
}
