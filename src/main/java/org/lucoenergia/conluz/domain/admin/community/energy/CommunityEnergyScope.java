package org.lucoenergia.conluz.domain.admin.community.energy;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivity;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriod;
import org.lucoenergia.conluz.domain.shared.SupplyId;

import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What the energy figures of a community are computed over: the community's supplies that are in it during at least
 * one hour of the period, whatever the membership status of their owner (CEM-002), the community's time zone, the one
 * period all of them share, or no period when none could be resolved, and the part of the period each supply is in its
 * community (ENM-010).
 */
public class CommunityEnergyScope {

    private final List<Supply> supplies;
    private final ZoneId zone;
    private final EnergyMetricsPeriod period;
    private final Map<SupplyId, SupplyActivity> activities;

    /**
     * A scope whose supplies are in their community during the whole period.
     *
     * <p>Not for production code, which must resolve each supply's activity (ADR-0007 §4);
     * {@code SupplyActivityDefaultsArchTest} enforces that.
     */
    public CommunityEnergyScope(List<Supply> supplies, ZoneId zone, EnergyMetricsPeriod period) {
        this(supplies, zone, period, activeThroughout(supplies, period));
    }

    /**
     * @param activities the activity of every supply over the period; ignored when there is no period
     */
    public CommunityEnergyScope(List<Supply> supplies, ZoneId zone, EnergyMetricsPeriod period,
                                Map<SupplyId, SupplyActivity> activities) {
        this.supplies = List.copyOf(supplies);
        this.zone = zone;
        this.period = period;
        this.activities = Map.copyOf(activities);
    }

    /**
     * The supplies the figures count: the community's supplies with an active hour in the period, or, when no period
     * could be resolved, in the range searched for one, whatever the membership status of their owner.
     */
    public List<Supply> getSupplies() {
        return supplies;
    }

    /**
     * The community's time zone, the one the period and its buckets are read in.
     */
    public ZoneId getZone() {
        return zone;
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

    /**
     * How many of the supplies are in their community during any part of the bucket {@code [from, toExclusive)} -- an
     * hour, a day or a month of a series -- inside the period (ENM-010): a supply out of it for the whole bucket is
     * neither with data nor missing there. A bucket the period starts or ends inside counts only its part inside it.
     */
    public int countActiveIn(Instant from, Instant toExclusive) {
        return (int) supplies.stream()
                .filter(supply -> getActivity(supply).within(from, toExclusive).isActiveInPeriod())
                .count();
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
