package org.lucoenergia.conluz.infrastructure.consumption;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException;
import org.lucoenergia.conluz.domain.admin.supply.status.ActiveInterval;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivity;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivityResolver;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.consumption.datadis.metrics.DatadisConsumptionAggregate;
import org.lucoenergia.conluz.domain.consumption.datadis.metrics.GetDatadisConsumptionAggregateRepository;
import org.lucoenergia.conluz.domain.consumption.GetSupplyEnergyMetricsService;
import org.lucoenergia.conluz.domain.consumption.MonthlyPublication;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriod;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriodValidator;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsReferencePeriod;
import org.lucoenergia.conluz.domain.consumption.RecordedConsumptionPeriod;
import org.lucoenergia.conluz.domain.consumption.PlantSupplyPublishedMonthResolver;
import org.lucoenergia.conluz.domain.consumption.ReferenceMonthResolver;
import org.lucoenergia.conluz.domain.consumption.SupplyEnergyMetrics;
import org.lucoenergia.conluz.domain.consumption.SupplySavings;
import org.lucoenergia.conluz.domain.consumption.savings.SupplySavingsCalculator;
import org.lucoenergia.conluz.domain.production.plant.get.GetPlantRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.lucoenergia.conluz.infrastructure.shared.time.DateConverter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@Transactional(readOnly = true)
public class GetSupplyEnergyMetricsServiceImpl implements GetSupplyEnergyMetricsService {

    private final GetDatadisConsumptionAggregateRepository getDatadisConsumptionAggregateRepository;
    private final GetSupplyRepository getSupplyRepository;
    private final GetPlantRepository getPlantRepository;
    private final DateConverter dateConverter;
    private final SupplySavingsCalculator supplySavingsCalculator;
    private final ReferenceMonthResolver referenceMonthResolver;
    private final PlantSupplyPublishedMonthResolver plantSupplyPublishedMonthResolver;
    private final SupplyActivityResolver supplyActivityResolver;
    private final ZoneResolver zoneResolver;
    private final Clock clock;

    public GetSupplyEnergyMetricsServiceImpl(
            GetDatadisConsumptionAggregateRepository getDatadisConsumptionAggregateRepository,
            GetSupplyRepository getSupplyRepository,
            GetPlantRepository getPlantRepository,
            DateConverter dateConverter,
            SupplySavingsCalculator supplySavingsCalculator,
            ReferenceMonthResolver referenceMonthResolver,
            PlantSupplyPublishedMonthResolver plantSupplyPublishedMonthResolver,
            SupplyActivityResolver supplyActivityResolver,
            ZoneResolver zoneResolver,
            Clock clock) {
        this.getDatadisConsumptionAggregateRepository = getDatadisConsumptionAggregateRepository;
        this.getSupplyRepository = getSupplyRepository;
        this.getPlantRepository = getPlantRepository;
        this.dateConverter = dateConverter;
        this.supplySavingsCalculator = supplySavingsCalculator;
        this.referenceMonthResolver = referenceMonthResolver;
        this.plantSupplyPublishedMonthResolver = plantSupplyPublishedMonthResolver;
        this.supplyActivityResolver = supplyActivityResolver;
        this.zoneResolver = zoneResolver;
        this.clock = clock;
    }

    @Override
    public SupplyEnergyMetrics getEnergyMetrics(SupplyId supplyId, OffsetDateTime startDate, OffsetDateTime endDate) {
        return getEnergyMetrics(supplyId, startDate, endDate, null);
    }

    @Override
    public SupplyEnergyMetrics getEnergyMetrics(SupplyId supplyId, OffsetDateTime startDate, OffsetDateTime endDate,
                                                EnergyMetricsReferencePeriod referencePeriod) {

        ZoneId zone = zoneResolver.resolveZoneIdForSupply(supplyId.getId());
        OffsetDateTime startOfCurrentHour = EnergyMetricsPeriod.startOfCurrentHour(clock, zone);
        EnergyMetricsPeriodValidator.validate(startDate, endDate, referencePeriod, startOfCurrentHour, zone);

        Supply supply = getSupplyOrThrow(supplyId);
        // Read once, before any branch, so every resolution, the empty ones included, carries it (SEM-003).
        boolean plantSupply = getPlantRepository.existsBySupply(supplyId);

        // The supply counts only while it is in its community (SEM-005): its activity is read once, over a range
        // holding whatever period is resolved from it.
        if (referencePeriod == EnergyMetricsReferencePeriod.LATEST_PUBLISHED_MONTH) {
            EnergyMetricsPeriod window = MonthlyPublication.searchWindow(YearMonth.from(startOfCurrentHour), zone);
            SupplyActivity activity = activity(supplyId, window, zone);
            Optional<EnergyMetricsPeriod> latestPublishedMonth = latestPublishedMonth(supply, plantSupply, activity,
                    zone);
            if (latestPublishedMonth.isEmpty()) {
                // No month in the search window is published for this supply. The same empty
                // result as a supply without any record, not an error.
                return SupplyEnergyMetrics.empty(supply, null, null, 0L, plantSupply);
            }
            return metricsOver(supply, plantSupply, latestPublishedMonth.get(), activity, zone);
        }
        if (startDate == null) {
            Optional<RecordedConsumptionPeriod> stored = getDatadisConsumptionAggregateRepository
                    .findRecordedPeriod(supply);
            if (stored.isEmpty()) {
                // The supply has never stored a consumption record, so there is no period to
                // report. This is an empty result, not a missing supply.
                return SupplyEnergyMetrics.empty(supply, null, null, 0L, plantSupply);
            }
            SupplyActivity activity = activity(supplyId, new EnergyMetricsPeriod(
                    Instant.EPOCH.atZone(zone).toOffsetDateTime(),
                    stored.get().getLastRecord().plus(1, ChronoUnit.HOURS).atZone(zone).toOffsetDateTime()), zone);
            Optional<EnergyMetricsPeriod> recorded = recordedPeriod(stored.get(), activity);
            if (recorded.isEmpty()) {
                // Every record the supply stored is from while it was out of its community: there is
                // no period to report either.
                return SupplyEnergyMetrics.empty(supply, null, null, 0L, plantSupply);
            }
            return metricsOver(supply, plantSupply, recorded.get(), activity, zone);
        }
        // An explicit end after the current hour is clipped to it before anything is read, so no
        // hour that has not happened is summed or expected, and the response reports the end used.
        EnergyMetricsPeriod period = new EnergyMetricsPeriod(startDate, endDate).endingNoLaterThan(startOfCurrentHour);
        return metricsOver(supply, plantSupply, period, activity(supplyId, period, zone), zone);
    }

    @Override
    public SupplyEnergyMetrics getEnergyMetricsOverActiveHours(SupplyId supplyId, OffsetDateTime startDate,
                                                               OffsetDateTime endDate, SupplyActivity activity) {
        ZoneId zone = zoneResolver.resolveZoneIdForSupply(supplyId.getId());
        Supply supply = getSupplyOrThrow(supplyId);
        boolean plantSupply = getPlantRepository.existsBySupply(supplyId);
        return metricsOver(supply, plantSupply, new EnergyMetricsPeriod(startDate, endDate), activity, zone);
    }

    /**
     * The supply's metrics over the period, counting it only in its active hours there (ENM-010, SEM-005): each
     * active part is summed and priced on its own, and an out hour is neither summed, nor expected, nor priced.
     */
    private SupplyEnergyMetrics metricsOver(Supply supply, boolean plantSupply, EnergyMetricsPeriod period,
                                            SupplyActivity activity, ZoneId zone) {
        SupplyActivity inPeriod = activity.within(period.getStartDate().toInstant(), period.getEndDate().toInstant());

        DatadisConsumptionAggregate aggregate = DatadisConsumptionAggregate.empty();
        List<SupplySavings> savings = new ArrayList<>();
        for (EnergyMetricsPeriod part : period.activeParts(inPeriod, zone)) {
            DatadisConsumptionAggregate partAggregate = getDatadisConsumptionAggregateRepository
                    .aggregateByRangeOfDates(supply, part.getStartDate(), part.getEndDate());
            aggregate = savings.isEmpty() ? partAggregate : aggregate.plus(partAggregate);
            savings.add(estimateSavings(supply, part.getStartDate(), part.getEndDate(),
                    partAggregate.getSelfConsumptionEnergyKWh()));
        }

        return new SupplyEnergyMetrics(
                supply,
                period.getStartDate(),
                period.getEndDate(),
                aggregate.getHoursWithData(),
                inPeriod.activeHours(),
                aggregate.getConsumptionKWh(),
                aggregate.getSelfConsumptionEnergyKWh(),
                aggregate.getSurplusEnergyKWh(),
                // A single part is the period's own pricing; none is a period with nothing to price.
                savings.size() == 1 ? savings.get(0) : SupplySavings.total(savings),
                plantSupply);
    }

    /**
     * The supply's activity over {@code range}, in a single read.
     */
    private SupplyActivity activity(SupplyId supplyId, EnergyMetricsPeriod range, ZoneId zone) {
        return supplyActivityResolver.activity(List.of(supplyId), range.getStartDate().toInstant(),
                range.getEndDate().toInstant(), zone).get(supplyId);
    }

    /**
     * From the supply's first stored record to the end of the hour of its last, both read only in its active hours,
     * or empty when it has stored none there.
     *
     * @param activity the supply's activity over a range holding every stored record
     */
    private Optional<EnergyMetricsPeriod> recordedPeriod(RecordedConsumptionPeriod recorded, SupplyActivity activity) {
        List<ActiveInterval> active = activity.within(recorded.getFirstRecord(),
                recorded.getLastRecord().plus(1, ChronoUnit.HOURS)).intervals();
        if (active.isEmpty()) {
            return Optional.empty();
        }
        // Read back as the hour of the last record plus one, as the stored records bound it.
        return Optional.of(EnergyMetricsPeriod.ofRecords(
                dateConverter.convertInstantToOffsetDateTime(active.get(0).from()),
                dateConverter.convertInstantToOffsetDateTime(
                        active.get(active.size() - 1).toExclusive().minus(1, ChronoUnit.HOURS))));
    }

    /**
     * Prices the self-consumed energy of the resolved period.
     *
     * <p>The period is half-open, as the aggregate's, and the calculator consumes that one instant
     * pair for the civil range it resolves a tariff for, for the clamping of each segment and for
     * its half-open sums -- so the priced instants and the instants the aggregate already summed
     * are the same set by construction.
     *
     * <p>The aggregate's own total is handed over so a period covered by a single tariff segment
     * reports an amount consistent with the {@code selfConsumptionKWh} beside it, without a
     * second query for energy already counted.
     */
    private SupplySavings estimateSavings(Supply supply, OffsetDateTime startDate, OffsetDateTime endDate,
                                          double totalSelfConsumptionKWh) {
        return supplySavingsCalculator.estimate(
                supply,
                startDate.toInstant(),
                endDate.toInstant(),
                totalSelfConsumptionKWh);
    }

    /**
     * The latest month published for this supply alone, over its active hours (SEM-001, SEM-005):
     * its owner's other supplies never lend it a month it has not published itself. A plant's own supply never carries self-consumption, so
     * its month is resolved from its production instead (ENM-009).
     */
    private Optional<EnergyMetricsPeriod> latestPublishedMonth(Supply supply, boolean plantSupply,
                                                               SupplyActivity activity, ZoneId zone) {
        // A plant's own supply cannot leave its community (ADR-0007 §3), so its month is resolved from its production
        // alone; its figures over the month are still cut like any supply's.
        Optional<YearMonth> month = plantSupply
                ? plantSupplyPublishedMonthResolver.resolveLatestPublishedMonth(supply, zone)
                : referenceMonthResolver.resolveLatestPublishedMonth(List.of(supply),
                Map.of(SupplyId.of(supply.getId()), activity), zone);
        return month.map(resolved -> EnergyMetricsPeriod.ofMonth(resolved, zone));
    }

    private Supply getSupplyOrThrow(SupplyId supplyId) {
        return getSupplyRepository.findById(supplyId)
                .orElseThrow(() -> new SupplyNotFoundException(supplyId));
    }
}
