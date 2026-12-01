package org.lucoenergia.conluz.infrastructure.admin.community.membership.energymetrics.hourlyprofile;

import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.MembershipEnergyMetricsCoverage;
import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.MembershipEnergyMetricsScope;
import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.MembershipEnergyMetricsScopeResolver;
import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.hourlyprofile.GetMembershipHourlyProfileService;
import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.hourlyprofile.HourlyProfileAccumulator;
import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.hourlyprofile.MembershipHourlyProfile;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivity;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriod;
import org.lucoenergia.conluz.domain.consumption.SupplyCoverage;
import org.lucoenergia.conluz.domain.consumption.datadis.metrics.GetDatadisConsumptionAggregateRepository;
import org.lucoenergia.conluz.domain.consumption.datadis.metrics.GetDatadisHourlyRecordsRepository;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Resolves the membership's latest published month through the same scope resolver as the
 * aggregated energy metrics, then streams every supply's records over it into one accumulator.
 *
 * <p>Coverage is counted by the same aggregate query the aggregated energy metrics count it with,
 * rather than from the streamed records, so both endpoints report the same figures by construction.
 *
 * <h2>Query cost</h2>
 *
 * <p>The cost of resolving the scope (see
 * {@link org.lucoenergia.conluz.infrastructure.admin.community.membership.energymetrics.MembershipEnergyMetricsScopeResolverImpl}),
 * one zone lookup, then per supply one aggregate query per active part of the month and one
 * streamed read of its records in the month, about 744 of them, skipping those in out hours. Memory stays bounded by the read's chunk and the 24 buckets.
 */
@Service
@Transactional(readOnly = true)
public class GetMembershipHourlyProfileServiceImpl implements GetMembershipHourlyProfileService {

    private final MembershipEnergyMetricsScopeResolver membershipEnergyMetricsScopeResolver;
    private final GetDatadisConsumptionAggregateRepository getDatadisConsumptionAggregateRepository;
    private final GetDatadisHourlyRecordsRepository getDatadisHourlyRecordsRepository;
    private final ZoneResolver zoneResolver;

    public GetMembershipHourlyProfileServiceImpl(
            MembershipEnergyMetricsScopeResolver membershipEnergyMetricsScopeResolver,
            GetDatadisConsumptionAggregateRepository getDatadisConsumptionAggregateRepository,
            GetDatadisHourlyRecordsRepository getDatadisHourlyRecordsRepository,
            ZoneResolver zoneResolver) {
        this.membershipEnergyMetricsScopeResolver = membershipEnergyMetricsScopeResolver;
        this.getDatadisConsumptionAggregateRepository = getDatadisConsumptionAggregateRepository;
        this.getDatadisHourlyRecordsRepository = getDatadisHourlyRecordsRepository;
        this.zoneResolver = zoneResolver;
    }

    @Override
    public MembershipHourlyProfile getHourlyProfile(UUID communityId, UUID userId) {

        MembershipEnergyMetricsScope scope =
                membershipEnergyMetricsScopeResolver.resolveLatestPublishedMonth(communityId, userId);

        Optional<EnergyMetricsPeriod> resolved = scope.getPeriod();
        if (resolved.isEmpty()) {
            return MembershipHourlyProfile.withoutPeriod(scope.getSupplies().size());
        }
        EnergyMetricsPeriod period = resolved.get();

        ZoneId zone = zoneResolver.resolveZoneIdForCommunity(communityId);
        HourlyProfileAccumulator accumulator = new HourlyProfileAccumulator(zone);
        List<SupplyCoverage> coverage = scope.getSupplies().stream()
                .map(supply -> accumulate(supply, period, scope.getActivity(supply), zone, accumulator))
                .toList();

        return MembershipHourlyProfile.of(period, MembershipEnergyMetricsCoverage.of(coverage),
                accumulator.getBuckets());
    }

    /**
     * Folds the supply's records in its active hours of the period into the accumulator and reports
     * how much of those hours they cover (ENM-010): a record in an out hour is skipped, and the hours
     * expected of the supply are its active hours.
     */
    private SupplyCoverage accumulate(Supply supply, EnergyMetricsPeriod period, SupplyActivity activity,
                                      ZoneId zone, HourlyProfileAccumulator accumulator) {
        long hoursWithData = 0L;
        for (EnergyMetricsPeriod part : period.activeParts(activity, zone)) {
            hoursWithData += getDatadisConsumptionAggregateRepository
                    .aggregateByRangeOfDates(supply, part.getStartDate(), part.getEndDate())
                    .getHoursWithData();
        }
        // One streamed read for the whole period, filtered as it streams: a read per active part would cost more.
        getDatadisHourlyRecordsRepository.forEachRecord(supply, period.getStartDate(), period.getEndDate(),
                record -> {
                    if (activity.isActiveAt(record.getTime())) {
                        accumulator.add(record);
                    }
                });
        return new SupplyCoverage(hoursWithData, activity.activeHours());
    }
}
