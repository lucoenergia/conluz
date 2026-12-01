package org.lucoenergia.conluz.domain.admin.supply.status;

import org.lucoenergia.conluz.domain.shared.SupplyId;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Collection;
import java.util.Map;

/**
 * Resolves the part of a period during which each of a set of supplies is in its community (ADR-0007 §4): the single
 * place every figure that counts a supply only while it is active obtains that cut from. It knows nothing about who
 * owns the supplies, so a figure of any scope can use it.
 */
public interface SupplyActivityResolver {

    /**
     * The activity of each supply during the half-open period {@code [from, toExclusive)}, with the days of its out
     * periods starting at midnight in {@code zone}. The supplies' histories are read in a single query; an empty
     * collection issues none.
     *
     * @return the activity by supply id, one entry for every requested supply; a supply that does not exist has no
     *         active hour
     */
    Map<SupplyId, SupplyActivity> activity(Collection<SupplyId> supplyIds, Instant from, Instant toExclusive,
                                           ZoneId zone);
}
