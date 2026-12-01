package org.lucoenergia.conluz.domain.admin.community.membership.energymetrics;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivity;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriod;
import org.lucoenergia.conluz.domain.shared.SupplyId;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What the energy metrics of a membership are computed over: the supplies the member owns in the community that are
 * in it during at least one hour of the period, the one period all of them share, or no period when none could be
 * resolved, and the part of the period each supply is in its community (ENM-010).
 */
public class MembershipEnergyMetricsScope {

    private final List<Supply> supplies;
    private final EnergyMetricsPeriod period;
    private final Map<SupplyId, SupplyActivity> activities;

    /**
     * A scope whose supplies are in their community during the whole period.
     *
     * <p>Not for production code, which must resolve each supply's activity (ADR-0007 §4);
     * {@code SupplyActivityDefaultsArchTest} enforces that.
     */
    public MembershipEnergyMetricsScope(List<Supply> supplies, EnergyMetricsPeriod period) {
        this(supplies, period, activeThroughout(supplies, period));
    }

    /**
     * @param activities the activity of every supply over the period; ignored when there is no period
     */
    public MembershipEnergyMetricsScope(List<Supply> supplies, EnergyMetricsPeriod period,
                                        Map<SupplyId, SupplyActivity> activities) {
        this.supplies = List.copyOf(supplies);
        this.period = period;
        this.activities = Map.copyOf(activities);
    }

    /**
     * The supplies the figures count: those with an active hour in the period, or, when no period could be resolved,
     * in the range searched for one.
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
     * The part of the period during which {@code supply} is in its community.
     *
     * @throws IllegalStateException when the scope has no period, or the supply is not one of its supplies
     */
    public SupplyActivity getActivity(Supply supply) {
        SupplyActivity activity = activities.get(SupplyId.of(supply.getId()));
        if (period == null || activity == null) {
            throw new IllegalStateException("The scope has no activity for supply " + supply.getId());
        }
        return activity;
    }

    private static Map<SupplyId, SupplyActivity> activeThroughout(List<Supply> supplies, EnergyMetricsPeriod period) {
        Map<SupplyId, SupplyActivity> activities = new HashMap<>();
        if (period != null) {
            supplies.forEach(supply -> activities.put(SupplyId.of(supply.getId()), SupplyActivity.always(
                    period.getStartDate().toInstant(), period.getEndDate().toInstant())));
        }
        return activities;
    }
}
