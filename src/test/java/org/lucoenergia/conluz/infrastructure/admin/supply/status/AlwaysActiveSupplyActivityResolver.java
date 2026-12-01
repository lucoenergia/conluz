package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivity;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivityResolver;
import org.lucoenergia.conluz.domain.shared.SupplyId;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A resolver for unit tests of figures written before supplies had out periods (#652): every supply is in its
 * community during the whole period, as every supply was before, so those tests keep their expectations.
 */
public class AlwaysActiveSupplyActivityResolver implements SupplyActivityResolver {

    @Override
    public Map<SupplyId, SupplyActivity> activity(Collection<SupplyId> supplyIds, Instant from, Instant toExclusive,
                                                  ZoneId zone) {
        Map<SupplyId, SupplyActivity> activity = new LinkedHashMap<>();
        supplyIds.forEach(supplyId -> activity.put(supplyId, SupplyActivity.always(from, toExclusive)));
        return activity;
    }
}
