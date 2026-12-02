package org.lucoenergia.conluz.domain.consumption;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivity;
import org.lucoenergia.conluz.domain.shared.SupplyId;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A set of supplies resolved for a figure that counts each supply only while it is in its community (ENM-010): the
 * supplies with an active hour in the period, the period, or no period when none could be resolved, and the part of
 * the period each supply is in its community.
 */
public class ActiveSupplyScope {

    private final List<Supply> supplies;
    private final EnergyMetricsPeriod period;
    private final Map<SupplyId, SupplyActivity> activities;

    /**
     * @param activities the activity of every supply over the period; empty when there is no period
     */
    public ActiveSupplyScope(List<Supply> supplies, EnergyMetricsPeriod period,
                             Map<SupplyId, SupplyActivity> activities) {
        this.supplies = List.copyOf(supplies);
        this.period = period;
        this.activities = Map.copyOf(activities);
    }

    /**
     * The supplies with an active hour in the period, or, when no period could be resolved, in the range searched for
     * one, in the order they were given.
     */
    public List<Supply> getSupplies() {
        return supplies;
    }

    /**
     * The period every supply is computed over, or empty when none could be resolved.
     */
    public Optional<EnergyMetricsPeriod> getPeriod() {
        return Optional.ofNullable(period);
    }

    /**
     * The activity of every supply over the period, cut to it; empty when there is no period.
     */
    public Map<SupplyId, SupplyActivity> getActivities() {
        return activities;
    }
}
