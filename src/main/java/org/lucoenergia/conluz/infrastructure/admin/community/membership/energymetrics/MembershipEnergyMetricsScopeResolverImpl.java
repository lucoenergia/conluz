package org.lucoenergia.conluz.infrastructure.admin.community.membership.energymetrics;

import org.lucoenergia.conluz.domain.admin.community.MembershipNotFoundException;
import org.lucoenergia.conluz.domain.admin.community.membership.GetMembershipsRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.MembershipEnergyMetricsScope;
import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.MembershipEnergyMetricsScopeResolver;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.ActiveInterval;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivity;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivityResolver;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriod;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriodValidator;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsReferencePeriod;
import org.lucoenergia.conluz.domain.consumption.MonthlyPublication;
import org.lucoenergia.conluz.domain.consumption.RecordedConsumptionPeriod;
import org.lucoenergia.conluz.domain.consumption.ReferenceMonthResolver;
import org.lucoenergia.conluz.domain.consumption.datadis.metrics.GetDatadisConsumptionAggregateRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.lucoenergia.conluz.infrastructure.shared.time.DateConverter;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Validates the requested period before anything is read, then looks up the membership, its
 * supplies and their activity, resolves the period for them, and keeps the supplies in their
 * community during at least one hour of it (ENM-010).
 *
 * <p>The activity is read once, over a range that holds whatever is resolved from it: the explicit
 * period, the search window of the latest published month, or, for the stored records, every hour
 * up to the current one or to the last stored record, whichever is later. The period and each supply's activity are cut from it without reading it
 * again.
 *
 * <h2>Query cost</h2>
 *
 * <p>Three relational queries (membership, supplies, their histories). Resolving the period adds,
 * for the reference month, what {@link org.lucoenergia.conluz.infrastructure.consumption.ReferenceMonthResolverImpl}
 * costs -- two queries per supply and usually a single count -- or two per supply for the recorded
 * range; an explicit period adds none.
 */
@Component
public class MembershipEnergyMetricsScopeResolverImpl implements MembershipEnergyMetricsScopeResolver {

    private final GetMembershipsRepository getMembershipsRepository;
    private final GetSupplyRepository getSupplyRepository;
    private final GetDatadisConsumptionAggregateRepository getDatadisConsumptionAggregateRepository;
    private final ReferenceMonthResolver referenceMonthResolver;
    private final SupplyActivityResolver supplyActivityResolver;
    private final ZoneResolver zoneResolver;
    private final DateConverter dateConverter;
    private final Clock clock;

    public MembershipEnergyMetricsScopeResolverImpl(
            GetMembershipsRepository getMembershipsRepository,
            GetSupplyRepository getSupplyRepository,
            GetDatadisConsumptionAggregateRepository getDatadisConsumptionAggregateRepository,
            ReferenceMonthResolver referenceMonthResolver,
            SupplyActivityResolver supplyActivityResolver,
            ZoneResolver zoneResolver,
            DateConverter dateConverter,
            Clock clock) {
        this.getMembershipsRepository = getMembershipsRepository;
        this.getSupplyRepository = getSupplyRepository;
        this.getDatadisConsumptionAggregateRepository = getDatadisConsumptionAggregateRepository;
        this.referenceMonthResolver = referenceMonthResolver;
        this.supplyActivityResolver = supplyActivityResolver;
        this.zoneResolver = zoneResolver;
        this.dateConverter = dateConverter;
        this.clock = clock;
    }

    @Override
    public MembershipEnergyMetricsScope resolve(UUID communityId, UUID userId, OffsetDateTime startDate,
                                                OffsetDateTime endDate,
                                                EnergyMetricsReferencePeriod referencePeriod) {
        return resolve(communityId, userId, startDate, endDate, referencePeriod, EnergyMetricsPeriodValidator.MAX_LENGTH);
    }

    @Override
    public MembershipEnergyMetricsScope resolve(UUID communityId, UUID userId, OffsetDateTime startDate,
                                                OffsetDateTime endDate,
                                                EnergyMetricsReferencePeriod referencePeriod,
                                                Period maxLength) {

        ZoneId zone = zoneResolver.resolveZoneIdForCommunity(communityId);
        OffsetDateTime startOfCurrentHour = EnergyMetricsPeriod.startOfCurrentHour(clock, zone);
        EnergyMetricsPeriodValidator.validate(startDate, endDate, referencePeriod, startOfCurrentHour, zone,
                maxLength);

        getMembershipsRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseThrow(() -> new MembershipNotFoundException(communityId, userId));

        List<Supply> supplies = getSupplyRepository.findAllByOwnerAndCommunityId(UserId.of(userId), communityId);

        if (startDate != null) {
            // An end after the current hour is clipped to it, so no supply reads or expects an
            // hour that has not happened. An explicit period always resolves.
            EnergyMetricsPeriod period = new EnergyMetricsPeriod(startDate, endDate)
                    .endingNoLaterThan(startOfCurrentHour);
            return scopeOver(period, activities(supplies, period, zone));
        }
        if (referencePeriod == EnergyMetricsReferencePeriod.LATEST_PUBLISHED_MONTH) {
            EnergyMetricsPeriod window = MonthlyPublication.searchWindow(YearMonth.from(startOfCurrentHour), zone);
            Map<Supply, SupplyActivity> searched = activeIn(activities(supplies, window, zone));
            Optional<YearMonth> month = referenceMonthResolver.resolveLatestPublishedMonth(
                    List.copyOf(searched.keySet()), byId(searched), zone);
            return month.map(resolved -> scopeOver(EnergyMetricsPeriod.ofMonth(resolved, zone), searched))
                    .orElseGet(() -> withoutPeriod(searched));
        }
        Map<Supply, RecordedConsumptionPeriod> stored = storedPeriods(supplies);
        // Every hour up to the current one, or to the last stored record when one is stamped later, holds every
        // record that can bound the period.
        Instant end = stored.values().stream()
                .map(recorded -> recorded.getLastRecord().plus(1, ChronoUnit.HOURS))
                .filter(lastHourEnd -> lastHourEnd.isAfter(startOfCurrentHour.toInstant()))
                .max(Instant::compareTo)
                .orElse(startOfCurrentHour.toInstant());
        EnergyMetricsPeriod everything = new EnergyMetricsPeriod(Instant.EPOCH.atZone(zone).toOffsetDateTime(),
                end.atZone(zone).toOffsetDateTime());
        Map<Supply, SupplyActivity> searched = activeIn(activities(supplies, everything, zone));
        return recordedPeriod(stored, searched)
                .map(period -> scopeOver(period, searched))
                .orElseGet(() -> withoutPeriod(searched));
    }

    @Override
    public MembershipEnergyMetricsScope resolveLatestPublishedMonth(UUID communityId, UUID userId) {
        return resolve(communityId, userId, null, null, EnergyMetricsReferencePeriod.LATEST_PUBLISHED_MONTH);
    }

    /**
     * The activity of every supply over {@code range}, in the order of the supplies, read in one query.
     */
    private Map<Supply, SupplyActivity> activities(List<Supply> supplies, EnergyMetricsPeriod range, ZoneId zone) {
        Map<SupplyId, SupplyActivity> byId = supplyActivityResolver.activity(
                supplies.stream().map(supply -> SupplyId.of(supply.getId())).toList(),
                range.getStartDate().toInstant(), range.getEndDate().toInstant(), zone);
        Map<Supply, SupplyActivity> activities = new LinkedHashMap<>();
        supplies.forEach(supply -> activities.put(supply, byId.get(SupplyId.of(supply.getId()))));
        return activities;
    }

    /**
     * The scope over {@code period}: the supplies with an active hour in it, each with its activity cut to it.
     */
    private static MembershipEnergyMetricsScope scopeOver(EnergyMetricsPeriod period,
                                                          Map<Supply, SupplyActivity> activities) {
        Instant from = period.getStartDate().toInstant();
        Instant toExclusive = period.getEndDate().toInstant();
        Map<Supply, SupplyActivity> inPeriod = new LinkedHashMap<>();
        activities.forEach((supply, activity) -> inPeriod.put(supply, activity.within(from, toExclusive)));
        Map<Supply, SupplyActivity> active = activeIn(inPeriod);
        return new MembershipEnergyMetricsScope(List.copyOf(active.keySet()), period, byId(active));
    }

    /**
     * No period could be resolved: the scope counts the supplies with an active hour in the range searched.
     */
    private static MembershipEnergyMetricsScope withoutPeriod(Map<Supply, SupplyActivity> searched) {
        return new MembershipEnergyMetricsScope(List.copyOf(searched.keySet()), null, Map.of());
    }

    private static Map<Supply, SupplyActivity> activeIn(Map<Supply, SupplyActivity> activities) {
        Map<Supply, SupplyActivity> active = new LinkedHashMap<>();
        activities.forEach((supply, activity) -> {
            if (activity.isActiveInPeriod()) {
                active.put(supply, activity);
            }
        });
        return active;
    }

    private static Map<SupplyId, SupplyActivity> byId(Map<Supply, SupplyActivity> activities) {
        Map<SupplyId, SupplyActivity> byId = new LinkedHashMap<>();
        activities.forEach((supply, activity) -> byId.put(SupplyId.of(supply.getId()), activity));
        return byId;
    }

    /**
     * The period covered by the records stored for each supply, read per supply; a supply without any record is
     * absent.
     */
    private Map<Supply, RecordedConsumptionPeriod> storedPeriods(List<Supply> supplies) {
        Map<Supply, RecordedConsumptionPeriod> stored = new LinkedHashMap<>();
        supplies.forEach(supply -> getDatadisConsumptionAggregateRepository.findRecordedPeriod(supply)
                .ifPresent(recorded -> stored.put(supply, recorded)));
        return stored;
    }

    /**
     * From the earliest record stored for any of the supplies to the end of the hour of the latest,
     * each supply's records read only in its active hours, or empty when none of them has stored a
     * record there. A supply's stored range is cut to its active intervals, so records in its out
     * hours bound nothing.
     */
    private Optional<EnergyMetricsPeriod> recordedPeriod(Map<Supply, RecordedConsumptionPeriod> stored,
                                                         Map<Supply, SupplyActivity> supplies) {
        Instant start = null;
        Instant end = null;
        for (Map.Entry<Supply, SupplyActivity> supply : supplies.entrySet()) {
            RecordedConsumptionPeriod recorded = stored.get(supply.getKey());
            if (recorded == null) {
                continue;
            }
            List<ActiveInterval> active = supply.getValue().within(recorded.getFirstRecord(),
                    recorded.getLastRecord().plus(1, ChronoUnit.HOURS)).intervals();
            if (active.isEmpty()) {
                continue;
            }
            Instant first = active.get(0).from();
            Instant last = active.get(active.size() - 1).toExclusive();
            start = start == null || first.isBefore(start) ? first : start;
            end = end == null || last.isAfter(end) ? last : end;
        }
        if (start == null) {
            return Optional.empty();
        }
        // Read back as the hour of the last record plus one, as the stored records bound it.
        return Optional.of(EnergyMetricsPeriod.ofRecords(
                dateConverter.convertInstantToOffsetDateTime(start),
                dateConverter.convertInstantToOffsetDateTime(end.minus(1, ChronoUnit.HOURS))));
    }
}
