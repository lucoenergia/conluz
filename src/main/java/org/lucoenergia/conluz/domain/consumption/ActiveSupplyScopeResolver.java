package org.lucoenergia.conluz.domain.consumption;

import org.lucoenergia.conluz.domain.admin.supply.Supply;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * Resolves the single period a figure over a set of supplies is computed over, and keeps the supplies in their
 * community during at least one hour of it (ENM-010), so that every figure that counts a supply only while it is
 * active resolves both the same way, whoever owns the supplies.
 */
public interface ActiveSupplyScopeResolver {

    /**
     * The supplies with an active hour in the resolved period, the period, and each one's activity over it.
     *
     * <p>The period is resolved in one of three ways: the explicit {@code startDate}, inclusive, and {@code endDate},
     * exclusive, with an end after {@code startOfCurrentHour} clipped to it; the {@code referencePeriod}; or, when
     * neither is supplied, from the earliest to the latest record stored for any of the supplies, each read only in its
     * active hours. An explicit period always resolves, even without supplies. When no period resolves, the scope
     * keeps the supplies with an active hour in the range searched for one.</p>
     *
     * <p>The supplies' histories are read once. The period is expected to have been validated already.</p>
     *
     * @param referencePeriod the reference period to resolve, or null when none is requested
     * @param zone            the zone the period's calendar units and the out periods' days are read in
     */
    ActiveSupplyScope resolve(List<Supply> supplies, OffsetDateTime startDate, OffsetDateTime endDate,
                              EnergyMetricsReferencePeriod referencePeriod, OffsetDateTime startOfCurrentHour,
                              ZoneId zone);
}
