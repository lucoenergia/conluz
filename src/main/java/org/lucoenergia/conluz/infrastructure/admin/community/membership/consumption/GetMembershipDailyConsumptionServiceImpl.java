package org.lucoenergia.conluz.infrastructure.admin.community.membership.consumption;

import org.lucoenergia.conluz.domain.admin.community.membership.consumption.GetMembershipDailyConsumptionService;
import org.lucoenergia.conluz.domain.admin.community.membership.consumption.MembershipDailyConsumptionBucket;
import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.MembershipEnergyMetricsScope;
import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.MembershipEnergyMetricsScopeResolver;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriod;
import org.lucoenergia.conluz.domain.consumption.SupplyConsumptionBucket;
import org.lucoenergia.conluz.domain.consumption.datadis.get.GetDatadisConsumptionService;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.lucoenergia.conluz.infrastructure.shared.time.DateConverter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Resolves the membership and its supplies through the same scope resolver as the aggregated energy
 * metrics and the membership monthly series, reads every supply's daily series through the
 * per-supply service -- so each supply's day is exactly the bucket the per-supply series reports,
 * edge days clipped, energy and savings alike -- and folds them day by day.
 *
 * <p>A supply contributes to a day only when it has data that day: its records carrying
 * self-consumption reach the publication threshold of the day's hours inside the period, as the
 * per-supply series reports on each bucket. Datadis publishes a month's self-consumption some days
 * after the month ends; until then the supply's records carry consumption but no self-consumption,
 * which is not a measured zero.
 *
 * <p>The days are not taken from the records: every local day of the community's time zone that
 * overlaps the period is emitted. The per-supply series labels its days in the supply's zone; both
 * zones resolve to the application zone today, so a supply's day and the membership's day are the
 * same date.
 *
 * <h2>Query cost</h2>
 *
 * <p>Two relational queries (membership, supplies), then per supply what one call to the per-supply
 * daily series costs: one supply lookup, one InfluxDB read of the hourly measurement grouped by day,
 * and the pricing of each day, which issues further queries only for a day straddling a tariff
 * change. It grows with the number of supplies times the number of days, never with a query per
 * day.
 */
@Service
@Transactional(readOnly = true)
public class GetMembershipDailyConsumptionServiceImpl implements GetMembershipDailyConsumptionService {

    private final MembershipEnergyMetricsScopeResolver membershipEnergyMetricsScopeResolver;
    private final GetDatadisConsumptionService getDatadisConsumptionService;
    private final ZoneResolver zoneResolver;

    public GetMembershipDailyConsumptionServiceImpl(
            MembershipEnergyMetricsScopeResolver membershipEnergyMetricsScopeResolver,
            GetDatadisConsumptionService getDatadisConsumptionService,
            ZoneResolver zoneResolver) {
        this.membershipEnergyMetricsScopeResolver = membershipEnergyMetricsScopeResolver;
        this.getDatadisConsumptionService = getDatadisConsumptionService;
        this.zoneResolver = zoneResolver;
    }

    @Override
    public List<MembershipDailyConsumptionBucket> getDailySeries(UUID communityId, UUID userId,
                                                                 OffsetDateTime startDate,
                                                                 OffsetDateTime endDate) {

        MembershipEnergyMetricsScope scope =
                membershipEnergyMetricsScopeResolver.resolve(communityId, userId, startDate, endDate, null);

        // Explicit dates always resolve a period, its end clipped to the current hour; every supply
        // and the days emitted follow that one period rather than the dates as requested. A scope
        // without one is a broken invariant, not an empty series.
        return scope.getPeriod()
                .map(period -> getDailySeries(communityId, scope, period))
                .orElseThrow(() -> new IllegalStateException(
                        "The membership daily consumption series resolved a scope from explicit bounds without a "
                        + "period; explicit bounds always resolve one"));
    }

    private List<MembershipDailyConsumptionBucket> getDailySeries(UUID communityId, MembershipEnergyMetricsScope scope,
                                                                  EnergyMetricsPeriod period) {
        List<Supply> supplies = scope.getSupplies();
        Map<LocalDate, Map<SupplyId, List<SupplyConsumptionBucket>>> contributionsByDay = new HashMap<>();
        for (Supply supply : supplies) {
            SupplyId supplyId = SupplyId.of(supply.getId());
            for (SupplyConsumptionBucket bucket : getDatadisConsumptionService.getDailySeriesBySupply(
                    supplyId, period.getStartDate(), period.getEndDate(), scope.getActivity(supply))) {
                if (!bucket.hasPublishedData()) {
                    continue;
                }
                contributionsByDay
                        .computeIfAbsent(dayOf(bucket), day -> new LinkedHashMap<>())
                        .computeIfAbsent(supplyId, id -> new ArrayList<>())
                        .add(bucket);
            }
        }

        ZoneId zone = zoneResolver.resolveZoneIdForCommunity(communityId);
        return period.daysOverlapping(zone).stream()
                .map(day -> MembershipDailyConsumptionBucket.of(day,
                        activeSupplies(scope, EnergyMetricsPeriod.ofDay(day, zone)),
                        contributionsByDay.getOrDefault(day, Map.of())))
                .toList();
    }

    /**
     * How many of the scope's supplies are in their community during any part of {@code bucket} inside the period
     * (ENM-010): a supply out of it for the whole bucket is neither with data nor missing there. Each activity is
     * already cut to the period, so a bucket the period starts or ends inside counts only its hours inside it.
     */
    private static int activeSupplies(MembershipEnergyMetricsScope scope, EnergyMetricsPeriod bucket) {
        return (int) scope.getSupplies().stream()
                .filter(supply -> scope.getActivity(supply).within(bucket.getStartDate().toInstant(),
                        bucket.getEndDate().toInstant()).isActiveInPeriod())
                .count();
    }

    /**
     * The local day a per-supply bucket belongs to, read from its label exactly as the per-supply
     * series reads it to price the bucket.
     */
    private static LocalDate dayOf(SupplyConsumptionBucket bucket) {
        return DateConverter.convertStringToLocalDate(bucket.getConsumption().getDate());
    }
}
