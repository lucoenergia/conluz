package org.lucoenergia.conluz.infrastructure.admin.community.energy;

import org.lucoenergia.conluz.domain.admin.community.energy.AvoidedEmissions;
import org.lucoenergia.conluz.domain.admin.community.energy.CommunityEnergyMetrics;
import org.lucoenergia.conluz.domain.admin.community.energy.CommunityEnergyScope;
import org.lucoenergia.conluz.domain.admin.community.energy.CommunityEnergyScopeResolver;
import org.lucoenergia.conluz.domain.admin.community.energy.GetCommunityEnergyMetricsService;
import org.lucoenergia.conluz.domain.admin.community.energy.SurplusIncome;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.status.ActiveInterval;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivity;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriod;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriodValidator;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsReferencePeriod;
import org.lucoenergia.conluz.domain.consumption.PublicationThreshold;
import org.lucoenergia.conluz.domain.consumption.datadis.metrics.DatadisConsumptionAggregate;
import org.lucoenergia.conluz.domain.consumption.datadis.metrics.GetDatadisConsumptionAggregateRepository;
import org.lucoenergia.conluz.domain.production.datadis.get.GetDatadisProductionAggregateRepository;
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.domain.price.get.GetPriceRepository;
import org.lucoenergia.conluz.domain.production.plant.get.GetPlantRepository;
import org.lucoenergia.conluz.domain.shared.emission.EmissionFactors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Resolves one period for the whole community, totals every supply in scope over its active hours in
 * it, counts the supplies with data, and reads every plant's production.
 *
 * <p>Each supply counts only while it is in its community (CEM-002, ENM-010): its records in out hours
 * are ignored, and it has data for the period when its records carrying self-consumption reach the
 * {@link PublicationThreshold publication threshold} of its active hours there: the criterion a month
 * is published by, applied to the period requested.
 *
 * <p>The surplus is also priced hour by hour at the mean OMIE day-ahead price of each hour, over the
 * same supplies and the same active hours as its total, and the CO₂ the production avoided is computed
 * from the same plants' production summed per local calendar year.
 *
 * <h2>Query cost</h2>
 *
 * <p>The cost of resolving the scope (see {@link CommunityEnergyScopeResolverImpl}) and one relational
 * query for the plants, then two Influx queries per supply and active part of the period (its totals
 * and its published hours) and a single one for the production of every plant. When a supply stored a
 * record, the hours with surplus summed per hour, one query per active part shared by a group of
 * supplies -- a single one when every supply was in the community during the whole period -- and the
 * mean price of every hour. When a plant stored a
 * production record, one more: the production of every plant summed per local year. Every sum and mean is
 * pushed down to the store, so the number of queries grows with the number of supplies, not with the
 * length of the period.
 */
@Service
@Transactional(readOnly = true)
public class GetCommunityEnergyMetricsServiceImpl implements GetCommunityEnergyMetricsService {

    private final CommunityEnergyScopeResolver communityEnergyScopeResolver;
    private final GetPlantRepository getPlantRepository;
    private final GetDatadisConsumptionAggregateRepository getDatadisConsumptionAggregateRepository;
    private final GetDatadisProductionAggregateRepository getDatadisProductionAggregateRepository;
    private final GetPriceRepository getPriceRepository;
    private final EmissionFactors emissionFactors;

    public GetCommunityEnergyMetricsServiceImpl(
            CommunityEnergyScopeResolver communityEnergyScopeResolver,
            GetPlantRepository getPlantRepository,
            GetDatadisConsumptionAggregateRepository getDatadisConsumptionAggregateRepository,
            GetDatadisProductionAggregateRepository getDatadisProductionAggregateRepository,
            GetPriceRepository getPriceRepository,
            EmissionFactors emissionFactors) {
        this.communityEnergyScopeResolver = communityEnergyScopeResolver;
        this.getPlantRepository = getPlantRepository;
        this.getDatadisConsumptionAggregateRepository = getDatadisConsumptionAggregateRepository;
        this.getDatadisProductionAggregateRepository = getDatadisProductionAggregateRepository;
        this.getPriceRepository = getPriceRepository;
        this.emissionFactors = emissionFactors;
    }

    @Override
    public CommunityEnergyMetrics getEnergyMetrics(UUID communityId, OffsetDateTime startDate,
                                                   OffsetDateTime endDate,
                                                   EnergyMetricsReferencePeriod referencePeriod) {

        CommunityEnergyScope scope = communityEnergyScopeResolver.resolve(communityId, startDate, endDate,
                referencePeriod, EnergyMetricsPeriodValidator.MAX_LENGTH);
        List<Supply> supplies = scope.getSupplies();
        List<Plant> plants = getPlantRepository.findAllByCommunityId(communityId);

        Optional<EnergyMetricsPeriod> resolved = scope.getPeriod();
        if (resolved.isEmpty()) {
            return CommunityEnergyMetrics.withoutPeriod(supplies.size(), plants);
        }
        EnergyMetricsPeriod period = resolved.get();
        Instant from = period.getStartDate().toInstant();
        Instant toExclusive = period.getEndDate().toInstant();

        double selfConsumptionKWh = 0d;
        double surplusKWh = 0d;
        long hoursWithData = 0L;
        int suppliesWithData = 0;
        for (Supply supply : supplies) {
            // Each supply counts only in its active hours (CEM-002, ENM-010): each active part is read on its own,
            // and an out hour is neither summed nor expected. A supply never out has the period as its only part.
            SupplyActivity activity = scope.getActivity(supply);
            long publishedHours = 0L;
            for (EnergyMetricsPeriod part : period.activeParts(activity, scope.getZone())) {
                DatadisConsumptionAggregate aggregate = getDatadisConsumptionAggregateRepository
                        .aggregateByRangeOfDates(supply, part.getStartDate(), part.getEndDate());
                selfConsumptionKWh += aggregate.getSelfConsumptionEnergyKWh();
                surplusKWh += aggregate.getSurplusEnergyKWh();
                hoursWithData += aggregate.getHoursWithData();
                publishedHours += getDatadisConsumptionAggregateRepository.countPublishedHours(supply,
                        part.getStartDate().toInstant(), part.getEndDate().toInstant());
            }
            long possibleHours = activity.within(from, toExclusive).activeHours();
            // A period too short to hold a whole hour holds no record, and no supply has data in it.
            if (publishedHours > 0 && PublicationThreshold.isReached(publishedHours, possibleHours)) {
                suppliesWithData++;
            }
        }

        List<String> plantSupplyCodes = plants.stream().map(plant -> plant.getSupply().getCode()).toList();
        Map<String, Double> productionBySupplyCode = getDatadisProductionAggregateRepository.sumProductionByCups(
                plantSupplyCodes, from, toExclusive);
        // No plant stored a production record: no production, so nothing avoided, and no query.
        AvoidedEmissions avoidedEmissions = productionBySupplyCode.isEmpty()
                ? null
                : AvoidedEmissions.estimate(getDatadisProductionAggregateRepository.sumProductionByYear(
                        plantSupplyCodes, from, toExclusive, scope.getZone()), emissionFactors);

        // No supply stored a record: a gap, not a measured zero.
        boolean anyRecord = hoursWithData > 0;
        return CommunityEnergyMetrics.of(period,
                anyRecord ? selfConsumptionKWh : null,
                anyRecord ? surplusKWh : null,
                anyRecord ? estimateSurplusIncome(scope, period) : null,
                avoidedEmissions, supplies.size(), suppliesWithData, plants, productionBySupplyCode);
    }

    /**
     * The surplus is read over the same supplies and the same active hours as its total (CEM-010), and the prices over
     * whole hours, so an hour the interval's bounds cut through is still priced at the mean of all its prices.
     *
     * <p>The supplies in their community during the same parts of the period are read together, one query per part:
     * a community whose supplies were all in it during the whole period reads its surplus in a single query.
     */
    private SurplusIncome estimateSurplusIncome(CommunityEnergyScope scope, EnergyMetricsPeriod period) {
        ZoneId zone = scope.getZone();
        Instant from = period.getStartDate().toInstant();
        Instant toExclusive = period.getEndDate().toInstant();
        Map<List<ActiveInterval>, List<Supply>> suppliesByActiveIntervals = new LinkedHashMap<>();
        for (Supply supply : scope.getSupplies()) {
            suppliesByActiveIntervals
                    .computeIfAbsent(scope.getActivity(supply).within(from, toExclusive).intervals(),
                            intervals -> new ArrayList<>())
                    .add(supply);
        }
        Map<Instant, Double> surplusByHour = new HashMap<>();
        for (List<Supply> group : suppliesByActiveIntervals.values()) {
            for (EnergyMetricsPeriod part : period.activeParts(scope.getActivity(group.get(0)), zone)) {
                getDatadisConsumptionAggregateRepository.sumSurplusByHour(group, part.getStartDate().toInstant(),
                                part.getEndDate().toInstant(), zone)
                        .forEach((hour, surplusKWh) -> surplusByHour.merge(hour, surplusKWh, Double::sum));
            }
        }
        Map<Instant, Double> meanPriceByHour = getPriceRepository.meanPriceByHour(startOfHour(from, zone),
                endOfLastHour(toExclusive, zone), zone);
        return SurplusIncome.estimate(surplusByHour, meanPriceByHour);
    }

    private static Instant startOfHour(Instant instant, ZoneId zone) {
        return instant.atZone(zone).truncatedTo(ChronoUnit.HOURS).toInstant();
    }

    /**
     * The end of the hour that holds the last instant before {@code toExclusive}.
     */
    private static Instant endOfLastHour(Instant toExclusive, ZoneId zone) {
        return startOfHour(toExclusive.minusNanos(1), zone).plus(1, ChronoUnit.HOURS);
    }
}
