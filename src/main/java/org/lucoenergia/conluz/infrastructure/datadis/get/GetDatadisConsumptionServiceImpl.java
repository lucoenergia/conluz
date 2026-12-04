package org.lucoenergia.conluz.infrastructure.datadis.get;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivity;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivityResolver;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriod;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriodValidator;
import org.lucoenergia.conluz.domain.consumption.PublicationThreshold;
import org.lucoenergia.conluz.domain.consumption.SupplyConsumptionBucket;
import org.lucoenergia.conluz.domain.consumption.SupplyHourlyConsumptionBucket;
import org.lucoenergia.conluz.domain.consumption.SupplySavings;
import org.lucoenergia.conluz.domain.consumption.datadis.DatadisConsumption;
import org.lucoenergia.conluz.domain.consumption.datadis.DatadisDailyConsumption;
import org.lucoenergia.conluz.domain.consumption.datadis.DatadisEnergyValues;
import org.lucoenergia.conluz.domain.consumption.datadis.DatadisHourlyConsumption;
import org.lucoenergia.conluz.domain.consumption.datadis.get.GetDatadisConsumptionRepository;
import org.lucoenergia.conluz.domain.consumption.datadis.get.GetDatadisConsumptionService;
import org.lucoenergia.conluz.domain.consumption.datadis.get.PublishedMonthlyConsumptionReader;
import org.lucoenergia.conluz.domain.consumption.savings.SupplySavingsCalculator;
import org.lucoenergia.conluz.domain.datadis.DatadisHourlyRecord;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.lucoenergia.conluz.infrastructure.shared.time.DateConverter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

@Service
@Transactional(readOnly = true)
public class GetDatadisConsumptionServiceImpl implements GetDatadisConsumptionService {

    private final GetDatadisConsumptionRepository getDatadisConsumptionRepository;
    private final GetSupplyRepository getSupplyRepository;
    private final SupplySavingsCalculator supplySavingsCalculator;
    private final PublishedMonthlyConsumptionReader publishedMonthlyConsumptionReader;
    private final SupplyActivityResolver supplyActivityResolver;
    private final ZoneResolver zoneResolver;
    private final Clock clock;

    public GetDatadisConsumptionServiceImpl(
            @Qualifier("getDatadisConsumptionRepositoryInflux") GetDatadisConsumptionRepository getDatadisConsumptionRepository,
            GetSupplyRepository getSupplyRepository,
            SupplySavingsCalculator supplySavingsCalculator,
            PublishedMonthlyConsumptionReader publishedMonthlyConsumptionReader,
            SupplyActivityResolver supplyActivityResolver,
            ZoneResolver zoneResolver,
            Clock clock) {
        this.getDatadisConsumptionRepository = getDatadisConsumptionRepository;
        this.getSupplyRepository = getSupplyRepository;
        this.supplySavingsCalculator = supplySavingsCalculator;
        this.publishedMonthlyConsumptionReader = publishedMonthlyConsumptionReader;
        this.supplyActivityResolver = supplyActivityResolver;
        this.zoneResolver = zoneResolver;
        this.clock = clock;
    }

    @Override
    public List<SupplyHourlyConsumptionBucket> getHourlySeriesBySupply(SupplyId supplyId, OffsetDateTime startDate,
                                                                       OffsetDateTime endDate) {
        return getHourlySeriesBySupply(supplyId, startDate, endDate,
                activity(supplyId, startDate, endDate, EnergyMetricsPeriodValidator.MAX_HOURLY_LENGTH));
    }

    @Override
    public List<SupplyHourlyConsumptionBucket> getHourlySeriesBySupply(SupplyId supplyId, OffsetDateTime startDate,
                                                                       OffsetDateTime endDate,
                                                                       SupplyActivity activity) {
        ZoneId zone = zoneResolver.resolveZoneIdForSupply(supplyId.getId());
        OffsetDateTime effectiveEndDate = effectiveEndDate(startDate, endDate, zone,
                EnergyMetricsPeriodValidator.MAX_HOURLY_LENGTH);
        Supply supply = getSupplyOrThrow(supplyId);

        Map<Instant, DatadisHourlyConsumption> storedHours = new HashMap<>();
        for (DatadisHourlyConsumption hour : getDatadisConsumptionRepository.getHourlyConsumptionsByPeriod(
                supply, startDate, effectiveEndDate)) {
            storedHours.put(hour.getStartsAt(), hour);
        }

        Instant rangeToExclusive = effectiveEndDate.toInstant();
        return new EnergyMetricsPeriod(startDate, effectiveEndDate).hoursStartingIn(zone).stream()
                .map(hour -> {
                    DatadisHourlyConsumption stored = storedHours.get(hour);
                    // An hour whose record carries no self-consumption is a gap, as an hour without
                    // any record is, even when its consumption is known; so is an hour the supply is
                    // out of its community, whatever its record (ENM-010).
                    boolean publishedData = stored != null && stored.getPublishedHours() > 0
                            && activity.isActiveAt(hour);
                    DatadisConsumption consumption = publishedData
                            ? stored.getConsumption()
                            : nothingStored(supply, hour, zone);
                    return priceHour(supply, consumption, publishedData, hour, zone, rangeToExclusive);
                })
                .toList();
    }

    /**
     * The stored yearly points of the range, each cut to the hours the supply was in its community (SEM-005). A year
     * the supply spent wholly in its community keeps its stored point. A year it spent partly out of it is summed
     * again from its hourly records in the hours it was in, as the stored point sums every record of the year; one
     * with no such record, or spent wholly out of it, gets no point, as a year with no record gets none.
     */
    @Override
    public List<DatadisConsumption> getYearlyConsumptionBySupply(SupplyId supplyId, OffsetDateTime startDate,
                                                                  OffsetDateTime endDate) {
        Supply supply = getSupplyOrThrow(supplyId);
        List<DatadisConsumption> stored = getDatadisConsumptionRepository.getYearlyConsumptionsByRangeOfDates(
                supply, startDate, endDate);
        if (stored.isEmpty()) {
            return stored;
        }
        ZoneId zone = zoneResolver.resolveZoneIdForSupply(supplyId.getId());
        List<Integer> years = stored.stream().map(GetDatadisConsumptionServiceImpl::yearOf).toList();
        Instant from = LocalDate.of(years.stream().min(Integer::compare).orElseThrow(), 1, 1)
                .atStartOfDay(zone).toInstant();
        Instant toExclusive = LocalDate.of(years.stream().max(Integer::compare).orElseThrow() + 1, 1, 1)
                .atStartOfDay(zone).toInstant();
        SupplyActivity activity = supplyActivityResolver.activity(List.of(supplyId), from, toExclusive, zone)
                .get(supplyId);

        List<DatadisConsumption> clipped = new ArrayList<>();
        for (int i = 0; i < stored.size(); i++) {
            Instant yearFrom = LocalDate.of(years.get(i), 1, 1).atStartOfDay(zone).toInstant();
            Instant yearTo = LocalDate.of(years.get(i) + 1, 1, 1).atStartOfDay(zone).toInstant();
            SupplyActivity yearActivity = activity.within(yearFrom, yearTo);
            if (yearActivity.isActiveThroughout()) {
                clipped.add(stored.get(i));
            } else if (yearActivity.isActiveInPeriod()) {
                sumOfActiveHours(supply, stored.get(i), yearFrom, yearTo, yearActivity, zone)
                        .ifPresent(clipped::add);
            }
        }
        return clipped;
    }

    private static int yearOf(DatadisConsumption point) {
        return DateConverter.convertStringToLocalDate(point.getDate()).getYear();
    }

    /**
     * The year's hourly records in the hours the supply was in its community, summed as the stored yearly point sums
     * them: every energy field, a missing one counting as zero, and the obtain method of the last record.
     */
    private Optional<DatadisConsumption> sumOfActiveHours(Supply supply, DatadisConsumption storedPoint,
                                                          Instant yearFrom, Instant yearTo,
                                                          SupplyActivity yearActivity, ZoneId zone) {
        List<DatadisHourlyRecord<DatadisConsumption>> records = getDatadisConsumptionRepository
                .getHourlyRecordsByPeriod(supply, yearFrom.atZone(zone).toOffsetDateTime(),
                        yearTo.atZone(zone).toOffsetDateTime())
                .stream()
                .filter(record -> yearActivity.isActiveAt(record.instant()))
                .toList();
        if (records.isEmpty()) {
            return Optional.empty();
        }
        DatadisConsumption sum = new DatadisConsumption();
        sum.setCups(storedPoint.getCups());
        sum.setDate(storedPoint.getDate());
        sum.setTime(storedPoint.getTime());
        sum.setConsumptionKWh(sumOf(records, DatadisConsumption::getConsumptionKWh));
        sum.setSelfConsumptionEnergyKWh(sumOf(records, DatadisConsumption::getSelfConsumptionEnergyKWh));
        sum.setSurplusEnergyKWh(sumOf(records, DatadisConsumption::getSurplusEnergyKWh));
        sum.setGenerationEnergyKWh(sumOf(records, DatadisConsumption::getGenerationEnergyKWh));
        sum.setObtainMethod(records.get(records.size() - 1).record().getObtainMethod());
        return Optional.of(sum);
    }

    private static Float sumOf(List<DatadisHourlyRecord<DatadisConsumption>> records,
                               Function<DatadisConsumption, Float> field) {
        double total = 0;
        for (DatadisHourlyRecord<DatadisConsumption> record : records) {
            Float value = field.apply(record.record());
            total += value == null ? 0 : value;
        }
        return (float) total;
    }

    @Override
    public List<SupplyConsumptionBucket> getDailySeriesBySupply(SupplyId supplyId, OffsetDateTime startDate,
                                                                 OffsetDateTime endDate) {
        return getDailySeriesBySupply(supplyId, startDate, endDate,
                activity(supplyId, startDate, endDate, EnergyMetricsPeriodValidator.MAX_LENGTH));
    }

    @Override
    public List<SupplyConsumptionBucket> getDailySeriesBySupply(SupplyId supplyId, OffsetDateTime startDate,
                                                                 OffsetDateTime endDate, SupplyActivity activity) {
        ZoneId zone = zoneResolver.resolveZoneIdForSupply(supplyId.getId());
        OffsetDateTime effectiveEndDate = effectiveEndDate(startDate, endDate, zone, EnergyMetricsPeriodValidator.MAX_LENGTH);
        Supply supply = getSupplyOrThrow(supplyId);
        // The period is half-open, so every bucket below clips against the same pair the query
        // itself was bounded by.
        Instant rangeFrom = startDate.toInstant();
        Instant rangeToExclusive = effectiveEndDate.toInstant();

        return getDatadisConsumptionRepository.getDailyConsumptionsByRangeOfDates(supply, startDate, effectiveEndDate)
                .stream()
                .map(day -> priceDay(supply, day, zone, rangeFrom, rangeToExclusive, activity))
                .toList();
    }

    @Override
    public List<SupplyConsumptionBucket> getMonthlySeriesBySupply(SupplyId supplyId, OffsetDateTime startDate,
                                                                   OffsetDateTime endDate) {
        return getMonthlySeriesBySupply(supplyId, startDate, endDate,
                activity(supplyId, startDate, endDate, EnergyMetricsPeriodValidator.MAX_LENGTH));
    }

    @Override
    public List<SupplyConsumptionBucket> getMonthlySeriesBySupply(SupplyId supplyId, OffsetDateTime startDate,
                                                                   OffsetDateTime endDate, SupplyActivity activity) {
        ZoneId zone = zoneResolver.resolveZoneIdForSupply(supplyId.getId());
        OffsetDateTime effectiveEndDate = effectiveEndDate(startDate, endDate, zone, EnergyMetricsPeriodValidator.MAX_LENGTH);
        Supply supply = getSupplyOrThrow(supplyId);

        return publishedMonthlyConsumptionReader
                .getPublishedMonths(List.of(supply), new EnergyMetricsPeriod(startDate, effectiveEndDate), zone,
                        Map.of(supplyId, activity))
                .getOrDefault(supply.getId(), List.of());
    }

    /**
     * The supply's own activity over the requested period, clipped as the series clips it, read once (SEM-005). The
     * period is checked first, so an invalid one is refused before anything is read.
     */
    private SupplyActivity activity(SupplyId supplyId, OffsetDateTime startDate, OffsetDateTime endDate,
                                    Period maxLength) {
        ZoneId zone = zoneResolver.resolveZoneIdForSupply(supplyId.getId());
        OffsetDateTime effectiveEndDate = effectiveEndDate(startDate, endDate, zone, maxLength);
        return supplyActivityResolver.activity(List.of(supplyId), startDate.toInstant(), effectiveEndDate.toInstant(),
                zone).get(supplyId);
    }

    /**
     * Checks the requested period against the same rules every energy metrics period obeys, before
     * anything is read, and returns the end actually read up to: the requested one, clipped to the
     * start of the current hour so that no bucket starts at or after an hour that has not happened.
     * {@code maxLength} is the longest period the series accepts.
     */
    private OffsetDateTime effectiveEndDate(OffsetDateTime startDate, OffsetDateTime endDate, ZoneId zone,
                                            Period maxLength) {
        OffsetDateTime startOfCurrentHour = EnergyMetricsPeriod.startOfCurrentHour(clock, zone);
        EnergyMetricsPeriodValidator.validate(startDate, endDate, startOfCurrentHour, zone, maxLength);
        return new EnergyMetricsPeriod(startDate, endDate).endingNoLaterThan(startOfCurrentHour).getEndDate();
    }

    /**
     * Prices a daily bucket over its own local day, clipped to the requested range.
     *
     * <p>The label is the bucket's local calendar day: the daily query carries a {@code tz()}
     * clause, so InfluxDB starts each group at local midnight and stamps the row with that
     * boundary. Rebuilding the day with {@code atStartOfDay}/{@code plusDays} rather than by adding
     * 24 hours is what makes a daylight saving day come out 23 or 25 hours long.
     *
     * <p>Clipping is correct here because the bucket's own energy is clipped the same way: the
     * query reads the hourly measurement between the requested bounds, so a partial edge bucket
     * reports the energy of exactly the hours this interval covers.
     *
     * <p>The supply has data that day when its records carrying self-consumption reach the
     * {@link PublicationThreshold publication threshold} of the day's hours inside the range. A day
     * without data is a gap, reported as a day without any record: zero energy, no obtain method and
     * nothing saved, even when its consumption is known, so that no self-consumption is shown as zero
     * before it is published.
     */
    private SupplyConsumptionBucket priceDay(Supply supply, DatadisDailyConsumption stored, ZoneId zone,
                                             Instant rangeFrom, Instant rangeToExclusive, SupplyActivity activity) {
        DatadisConsumption consumption = stored.getConsumption();
        LocalDate day = DateConverter.convertStringToLocalDate(consumption.getDate());
        Instant from = latest(day.atStartOfDay(zone).toInstant(), rangeFrom);
        Instant toExclusive = earliest(day.plusDays(1).atStartOfDay(zone).toInstant(), rangeToExclusive);
        // A supply's possible hours are its active hours (ENM-010): a day it is out of is a gap, whatever its records.
        boolean active = activity.within(from, toExclusive).isActiveInPeriod();
        long possibleHours = activity.activeHours(from, toExclusive);
        boolean publishedData = active && stored.getPublishedHours() > 0
                && PublicationThreshold.isReached(stored.getPublishedHours(), possibleHours);

        return price(supply, publishedData ? consumption : withoutData(consumption), publishedData, from,
                toExclusive);
    }

    /**
     * Prices an hourly bucket over its own hour, clipped to the end of the period.
     *
     * <p>The hour starts inside the period by construction, so only its end can need clipping: an end
     * that falls mid-hour leaves a partial last hour, priced over exactly the part its energy covers,
     * as the daily series prices a partial edge day.
     */
    private SupplyHourlyConsumptionBucket priceHour(Supply supply, DatadisConsumption consumption,
                                                    boolean publishedData, Instant hour, ZoneId zone,
                                                    Instant rangeToExclusive) {
        Instant toExclusive = earliest(hour.plus(1, ChronoUnit.HOURS), rangeToExclusive);
        return SupplyHourlyConsumptionBucket.of(hour.atZone(zone).toOffsetDateTime(),
                price(supply, consumption, publishedData, hour, toExclusive));
    }

    /**
     * Hands the bucket's already-summed self-consumption to the calculator, so a schedule of a
     * single segment -- which is every bucket that does not straddle a tariff change -- prices the
     * very figure reported beside it and issues no query at all. A bucket that does straddle one
     * still has its parts queried and priced segment by segment.
     */
    private SupplyConsumptionBucket price(Supply supply, DatadisConsumption consumption, boolean publishedData,
                                          Instant from, Instant toExclusive) {
        SupplySavings savings = supplySavingsCalculator.estimate(supply, from, toExclusive,
                selfConsumptionOf(consumption));
        return SupplyConsumptionBucket.of(consumption, savings, publishedData);
    }

    /**
     * The bucket's self-consumption as a double, read exactly as Datadis reported it.
     */
    private double selfConsumptionOf(DatadisConsumption consumption) {
        return DatadisEnergyValues.exactlyAsReported(consumption.getSelfConsumptionEnergyKWh()).doubleValue();
    }

    /**
     * An hour without data -- no record, or a record without self-consumption -- reported as the
     * store reports an hour with no record between two that have one: zero energy and no obtain
     * method, labelled with the local date and time the hour starts at.
     */
    private static DatadisConsumption nothingStored(Supply supply, Instant hour, ZoneId zone) {
        DatadisConsumption consumption = new DatadisConsumption();
        consumption.setCups(supply.getCode());
        consumption.setDate(DateConverter.formatDate(hour, zone));
        consumption.setTime(DateConverter.formatTime(hour, zone));
        consumption.setConsumptionKWh(0f);
        consumption.setSelfConsumptionEnergyKWh(0f);
        consumption.setSurplusEnergyKWh(0f);
        consumption.setGenerationEnergyKWh(0f);
        return consumption;
    }

    /**
     * The bucket as a gap: the same label, zero energy and no obtain method, as the store reports a
     * bucket without any record.
     */
    private static DatadisConsumption withoutData(DatadisConsumption stored) {
        DatadisConsumption consumption = new DatadisConsumption();
        consumption.setCups(stored.getCups());
        consumption.setDate(stored.getDate());
        consumption.setTime(stored.getTime());
        consumption.setConsumptionKWh(0f);
        consumption.setSelfConsumptionEnergyKWh(0f);
        consumption.setSurplusEnergyKWh(0f);
        consumption.setGenerationEnergyKWh(0f);
        return consumption;
    }

    private static Instant latest(Instant left, Instant right) {
        return left.isAfter(right) ? left : right;
    }

    private static Instant earliest(Instant left, Instant right) {
        return left.isBefore(right) ? left : right;
    }

    private Supply getSupplyOrThrow(SupplyId supplyId) {
        Optional<Supply> supplyOptional = getSupplyRepository.findById(supplyId);
        if (supplyOptional.isEmpty()) {
            throw new SupplyNotFoundException(supplyId);
        }
        return supplyOptional.get();
    }
}
