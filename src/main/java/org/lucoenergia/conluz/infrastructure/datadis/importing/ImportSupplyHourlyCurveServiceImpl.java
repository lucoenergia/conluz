package org.lucoenergia.conluz.infrastructure.datadis.importing;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.consumption.datadis.DatadisConsumption;
import org.lucoenergia.conluz.domain.consumption.datadis.aggregate.DatadisMonthlyAggregationRepository;
import org.lucoenergia.conluz.domain.consumption.datadis.aggregate.DatadisYearlyAggregationRepository;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileFormat;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveWriteException;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.ImportSupplyHourlyCurveService;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.SupplyHourlyCurveImport;
import org.lucoenergia.conluz.domain.consumption.datadis.persist.PersistDatadisConsumptionRepository;
import org.lucoenergia.conluz.domain.datadis.DatadisHourlyRecord;
import org.lucoenergia.conluz.domain.production.datadis.PersistDatadisProductionRepository;
import org.lucoenergia.conluz.domain.production.datadis.aggregate.DatadisProductionMonthlyAggregationRepository;
import org.lucoenergia.conluz.domain.production.datadis.aggregate.DatadisProductionYearlyAggregationRepository;
import org.lucoenergia.conluz.domain.production.plant.get.GetPlantRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.lucoenergia.conluz.infrastructure.datadis.importing.EDistribucionHourlyCurveParser.ParsedHourlyCurve;
import org.lucoenergia.conluz.infrastructure.datadis.persist.PlantSupplyHourlyRecords;
import org.lucoenergia.conluz.infrastructure.production.datadis.DatadisProductionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Imports a distributor's hourly curve file into a supply's hourly consumption.
 *
 * <p>Not transactional: it writes only to InfluxDB, which has no transactions, and its reads of the supply and of the
 * community's plants run in their repositories' own read-only transactions, so no database transaction is held open
 * while the file is stored and re-aggregated.</p>
 *
 * <p>Nothing it logs carries the CUPS. InfluxDB's errors can quote the query, which filters on it, so a failure is
 * logged by the class of its exception, never with the exception itself.</p>
 */
@Service
public class ImportSupplyHourlyCurveServiceImpl implements ImportSupplyHourlyCurveService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ImportSupplyHourlyCurveServiceImpl.class);

    private final GetSupplyRepository getSupplyRepository;
    private final GetPlantRepository getPlantRepository;
    private final ZoneResolver zoneResolver;
    private final Clock clock;
    private final PersistDatadisConsumptionRepository persistConsumptionRepository;
    private final PersistDatadisProductionRepository persistProductionRepository;
    private final DatadisProductionMapper productionMapper;
    private final DatadisMonthlyAggregationRepository monthlyConsumptionAggregation;
    private final DatadisYearlyAggregationRepository yearlyConsumptionAggregation;
    private final DatadisProductionMonthlyAggregationRepository monthlyProductionAggregation;
    private final DatadisProductionYearlyAggregationRepository yearlyProductionAggregation;

    public ImportSupplyHourlyCurveServiceImpl(GetSupplyRepository getSupplyRepository,
                                              GetPlantRepository getPlantRepository,
                                              ZoneResolver zoneResolver,
                                              Clock clock,
                                              PersistDatadisConsumptionRepository persistConsumptionRepository,
                                              PersistDatadisProductionRepository persistProductionRepository,
                                              DatadisProductionMapper productionMapper,
                                              DatadisMonthlyAggregationRepository monthlyConsumptionAggregation,
                                              DatadisYearlyAggregationRepository yearlyConsumptionAggregation,
                                              DatadisProductionMonthlyAggregationRepository monthlyProductionAggregation,
                                              DatadisProductionYearlyAggregationRepository yearlyProductionAggregation) {
        this.getSupplyRepository = getSupplyRepository;
        this.getPlantRepository = getPlantRepository;
        this.zoneResolver = zoneResolver;
        this.clock = clock;
        this.persistConsumptionRepository = persistConsumptionRepository;
        this.persistProductionRepository = persistProductionRepository;
        this.productionMapper = productionMapper;
        this.monthlyConsumptionAggregation = monthlyConsumptionAggregation;
        this.yearlyConsumptionAggregation = yearlyConsumptionAggregation;
        this.monthlyProductionAggregation = monthlyProductionAggregation;
        this.yearlyProductionAggregation = yearlyProductionAggregation;
    }

    @Override
    public SupplyHourlyCurveImport importFile(SupplyId supplyId, HourlyCurveFileFormat format, byte[] content) {
        Supply supply = getSupplyRepository.findById(supplyId).orElseThrow(() -> new SupplyNotFoundException(supplyId));
        ZoneId zone = zoneResolver.resolveZoneIdForSupply(supply.getId());
        LocalDate today = LocalDate.now(clock.withZone(zone));

        ParsedHourlyCurve curve = switch (format) {
            case EDISTRIBUCION -> EDistribucionHourlyCurveParser.parse(content, supply, zone, today);
        };

        boolean isPlantSupply = getPlantRepository.findSupplyCodesByCommunity(supply.getCommunity().getId())
                .contains(supply.getCode());
        SortedSet<YearMonth> months = new TreeSet<>();
        curve.days().forEach(day -> months.add(YearMonth.from(day)));
        SortedSet<Integer> years = new TreeSet<>();
        months.forEach(month -> years.add(month.getYear()));

        store(supply, curve, zone, isPlantSupply);
        reaggregate(supply, months, years, isPlantSupply);

        return new SupplyHourlyCurveImport(
                curve.days().first().atStartOfDay(zone).toOffsetDateTime(),
                curve.days().last().plusDays(1).atStartOfDay(zone).toOffsetDateTime(),
                curve.records().size());
    }

    /**
     * Writes the hours month by month, which bounds the size of each write. For a plant's own supply, the production
     * derived from each hour and the hour with its surplus zeroed, as the Datadis sync stores them (DHI-003).
     */
    private void store(Supply supply, ParsedHourlyCurve curve, ZoneId zone, boolean isPlantSupply) {
        Map<YearMonth, List<DatadisHourlyRecord<DatadisConsumption>>> recordsByMonth = new TreeMap<>();
        curve.records().forEach(record -> recordsByMonth
                .computeIfAbsent(YearMonth.from(record.instant().atZone(zone)), month -> new ArrayList<>())
                .add(record));
        List<YearMonth> storedMonths = new ArrayList<>();
        for (Map.Entry<YearMonth, List<DatadisHourlyRecord<DatadisConsumption>>> month : recordsByMonth.entrySet()) {
            try {
                if (isPlantSupply) {
                    PlantSupplyHourlyRecords plantRecords = PlantSupplyHourlyRecords.of(month.getValue(),
                            productionMapper);
                    persistProductionRepository.persistHourlyProductions(plantRecords.productions());
                    persistConsumptionRepository.persistHourlyConsumptions(plantRecords.zeroedConsumptions());
                } else {
                    persistConsumptionRepository.persistHourlyConsumptions(month.getValue());
                }
            } catch (RuntimeException e) {
                LOGGER.error("Storing an hourly curve file failed for supply {}: "
                                + "months stored {}, month failed {} ({})",
                        supply.getId(), storedMonths, month.getKey(), e.getClass().getName());
                throw new HourlyCurveWriteException();
            }
            storedMonths.add(month.getKey());
        }
    }

    /**
     * Recomputes the monthly pre-aggregates of every month the file touches, then the yearly ones of every year, since
     * those are summed from the monthly ones (HCU-003). A failure is logged and the rest still recomputed: the hours
     * are stored, and the pre-aggregates are repaired by operations (HCU-005).
     */
    private void reaggregate(Supply supply, SortedSet<YearMonth> months, SortedSet<Integer> years,
                             boolean isPlantSupply) {
        for (YearMonth month : months) {
            reaggregate(supply, "monthly consumption", month, months, years,
                    () -> monthlyConsumptionAggregation.aggregateMonthlyConsumption(
                            supply, month.getMonth(), month.getYear()));
            if (isPlantSupply) {
                reaggregate(supply, "monthly production", month, months, years,
                        () -> monthlyProductionAggregation.aggregateMonthlyProduction(
                                supply, month.getMonth(), month.getYear()));
            }
        }
        for (int year : years) {
            reaggregate(supply, "yearly consumption", year, months, years,
                    () -> yearlyConsumptionAggregation.aggregateYearlyConsumption(supply, year));
            if (isPlantSupply) {
                reaggregate(supply, "yearly production", year, months, years,
                        () -> yearlyProductionAggregation.aggregateYearlyProduction(supply, year));
            }
        }
    }

    private static void reaggregate(Supply supply, String preAggregate, Object period, SortedSet<YearMonth> months,
                                    SortedSet<Integer> years, Runnable aggregation) {
        try {
            aggregation.run();
        } catch (RuntimeException e) {
            LOGGER.error("Re-aggregation after an hourly curve import failed for supply {}: {} {} ({}); "
                            + "touched months {}, touched years {}",
                    supply.getId(), preAggregate, period, e.getClass().getName(), months, years);
        }
    }
}
