package org.lucoenergia.conluz.infrastructure.consumption;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.status.ActiveInterval;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivity;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriod;
import org.lucoenergia.conluz.domain.consumption.MonthlyPublication;
import org.lucoenergia.conluz.domain.consumption.RecordedConsumptionPeriod;
import org.lucoenergia.conluz.domain.consumption.ReferenceMonthResolver;
import org.lucoenergia.conluz.domain.consumption.datadis.metrics.DailyPublishedAggregate;
import org.lucoenergia.conluz.domain.consumption.datadis.metrics.GetDatadisConsumptionAggregateRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Asks the store, for all the supplies at once, for the first and the last published record of each
 * inside the search window, then walks the months down from the latest one holding any published
 * record, counting the published hours in a month only of the supplies whose published records reach
 * that month, and stops at the first month published for any supply.
 *
 * <p>Each supply counts only while it is in its community (ENM-010). A supply in its community during
 * the whole window, or the whole month, is read exactly as before. One with an out period there has
 * its records read only inside its active intervals, so a record in an out hour neither counts nor
 * becomes its first or last published record, and its possible hours are its active hours.
 *
 * <h2>Query cost</h2>
 *
 * <p>Two queries for the published periods of every supply active during the whole window, plus one
 * count, of every supply reaching the month, per month visited. When the latest month holding
 * published records is published, that is one count in total, whatever the number of supplies. When
 * no supply has a published record in the window, the two queries are all it costs. A supply with an
 * out period in the window adds two queries per active interval of its own, and a month it is out of
 * for part adds one daily read, shared by every such supply.
 */
@Component
public class ReferenceMonthResolverImpl implements ReferenceMonthResolver {

    private final GetDatadisConsumptionAggregateRepository getDatadisConsumptionAggregateRepository;
    private final Clock clock;

    public ReferenceMonthResolverImpl(GetDatadisConsumptionAggregateRepository getDatadisConsumptionAggregateRepository,
                                      Clock clock) {
        this.getDatadisConsumptionAggregateRepository = getDatadisConsumptionAggregateRepository;
        this.clock = clock;
    }

    @Override
    public Optional<YearMonth> resolveLatestPublishedMonth(List<Supply> supplies, ZoneId zone) {
        EnergyMetricsPeriod window = MonthlyPublication.searchWindow(currentMonth(zone), zone);
        Map<SupplyId, SupplyActivity> activities = new HashMap<>();
        for (Supply supply : supplies) {
            // The plant surplus claim, which counts every supply by design: this overload is its contract
            // (SupplyActivityDefaultsArchTest).
            activities.put(SupplyId.of(supply.getId()), SupplyActivity.always(window.getStartDate().toInstant(),
                    window.getEndDate().toInstant()));
        }
        return resolveLatestPublishedMonth(supplies, activities, zone);
    }

    @Override
    public Optional<YearMonth> resolveLatestPublishedMonth(List<Supply> supplies,
                                                           Map<SupplyId, SupplyActivity> activities, ZoneId zone) {
        YearMonth currentMonth = currentMonth(zone);
        YearMonth firstCandidate = MonthlyPublication.firstCandidate(currentMonth);
        Instant windowStart = startOf(firstCandidate, zone);
        // Exclusive: the current month is never a candidate.
        Instant windowEnd = startOf(currentMonth, zone);

        Map<Supply, SupplyActivity> inWindow = new LinkedHashMap<>();
        for (Supply supply : supplies) {
            SupplyActivity activity = activities.get(SupplyId.of(supply.getId())).within(windowStart, windowEnd);
            if (activity.isActiveInPeriod()) {
                inWindow.put(supply, activity);
            }
        }
        if (inWindow.isEmpty()) {
            return Optional.empty();
        }

        Map<String, RecordedConsumptionPeriod> periods = findPublishedPeriods(inWindow, windowStart, windowEnd);
        List<SupplyPublication> publications = inWindow.entrySet().stream()
                .filter(entry -> periods.containsKey(entry.getKey().getCode()))
                .map(entry -> new SupplyPublication(entry.getKey(), periods.get(entry.getKey().getCode()),
                        entry.getValue(), zone))
                .toList();

        Optional<YearMonth> latest = publications.stream()
                .map(SupplyPublication::lastMonth)
                .max(Comparator.naturalOrder());
        if (latest.isEmpty()) {
            return Optional.empty();
        }

        for (YearMonth month = latest.get(); !month.isBefore(firstCandidate); month = month.minusMonths(1)) {
            if (isPublishedForAnySupply(publications, month, zone)) {
                return Optional.of(month);
            }
        }
        return Optional.empty();
    }

    /**
     * The first and the last published record of every supply inside its active part of the window: in a single read
     * for the supplies active during all of it, and one read per active interval for each of the others, since a
     * query reads a single range.
     */
    private Map<String, RecordedConsumptionPeriod> findPublishedPeriods(Map<Supply, SupplyActivity> inWindow,
                                                                        Instant windowStart, Instant windowEnd) {
        List<Supply> activeThroughout = inWindow.entrySet().stream()
                .filter(entry -> entry.getValue().isActiveThroughout())
                .map(Map.Entry::getKey)
                .toList();
        Map<String, RecordedConsumptionPeriod> periods = new HashMap<>(activeThroughout.isEmpty() ? Map.of()
                : getDatadisConsumptionAggregateRepository.findPublishedPeriods(activeThroughout, windowStart,
                windowEnd));
        inWindow.forEach((supply, activity) -> {
            if (activity.isActiveThroughout()) {
                return;
            }
            for (ActiveInterval interval : activity.intervals()) {
                RecordedConsumptionPeriod found = getDatadisConsumptionAggregateRepository
                        .findPublishedPeriods(List.of(supply), interval.from(), interval.toExclusive())
                        .get(supply.getCode());
                if (found != null) {
                    periods.merge(supply.getCode(), found, ReferenceMonthResolverImpl::span);
                }
            }
        });
        return periods;
    }

    /**
     * Whether, for any of the supplies whose published records reach the month and that are in their
     * community during at least one hour of it, the published hours there reach the minimum share of the
     * hours it could have published (ENM-001, ENM-010). The hours of every supply active the whole month
     * are counted in a single read, and those of the supplies active only for part of it in a single
     * daily read, keeping only their active days; a month no supply reaches issues none.
     */
    private boolean isPublishedForAnySupply(List<SupplyPublication> publications, YearMonth month, ZoneId zone) {
        Instant monthStart = startOf(month, zone);
        Instant monthEnd = startOf(month.plusMonths(1), zone);
        List<SupplyPublication> reaching = publications.stream()
                .filter(publication -> publication.reaches(month))
                .filter(publication -> publication.activity().activeHours(monthStart, monthEnd) > 0)
                .toList();
        if (reaching.isEmpty()) {
            return false;
        }
        List<Supply> activeAllMonth = new ArrayList<>();
        List<Supply> activePartOfMonth = new ArrayList<>();
        for (SupplyPublication publication : reaching) {
            boolean throughout = publication.activity().within(monthStart, monthEnd).isActiveThroughout();
            (throughout ? activeAllMonth : activePartOfMonth).add(publication.supply());
        }
        Map<String, Long> publishedHours = new HashMap<>(activeAllMonth.isEmpty() ? Map.of()
                : getDatadisConsumptionAggregateRepository.countPublishedHours(activeAllMonth, monthStart, monthEnd));
        if (!activePartOfMonth.isEmpty()) {
            publishedHours.putAll(countActivePublishedHours(reaching, activePartOfMonth, monthStart, monthEnd, zone));
        }
        return reaching.stream().anyMatch(publication -> MonthlyPublication.isPublished(month,
                publication.firstRecord(), publishedHours.getOrDefault(publication.supply().getCode(), 0L),
                publication.activity(), zone));
    }

    /**
     * The published hours of each supply in its active days of the month. Out periods start and end at local
     * midnight, so a day is either wholly active or wholly out, and the daily totals cut exactly.
     */
    private Map<String, Long> countActivePublishedHours(List<SupplyPublication> reaching, List<Supply> supplies,
                                                        Instant monthStart, Instant monthEnd, ZoneId zone) {
        Map<String, List<DailyPublishedAggregate>> days = getDatadisConsumptionAggregateRepository
                .aggregateByLocalDay(supplies, monthStart, monthEnd, zone);
        Map<String, Long> hours = new HashMap<>();
        for (SupplyPublication publication : reaching) {
            String code = publication.supply().getCode();
            if (!supplies.contains(publication.supply())) {
                continue;
            }
            long active = days.getOrDefault(code, List.of()).stream()
                    .filter(day -> publication.activity().isActiveAt(day.day().atStartOfDay(zone).toInstant()))
                    .mapToLong(DailyPublishedAggregate::publishedHours)
                    .sum();
            hours.put(code, active);
        }
        return hours;
    }

    private static RecordedConsumptionPeriod span(RecordedConsumptionPeriod left, RecordedConsumptionPeriod right) {
        Instant first = left.getFirstRecord().isBefore(right.getFirstRecord()) ? left.getFirstRecord()
                : right.getFirstRecord();
        Instant last = left.getLastRecord().isAfter(right.getLastRecord()) ? left.getLastRecord()
                : right.getLastRecord();
        return new RecordedConsumptionPeriod(first, last);
    }

    private YearMonth currentMonth(ZoneId zone) {
        return YearMonth.from(clock.instant().atZone(zone));
    }

    private static Instant startOf(YearMonth month, ZoneId zone) {
        return month.atDay(1).atStartOfDay(zone).toInstant();
    }

    /**
     * A supply with the first and the last of its published records in its active part of the window, the
     * months they fall in, and its activity over the window.
     */
    private record SupplyPublication(Supply supply, Instant firstRecord, YearMonth firstMonth, YearMonth lastMonth,
                                     SupplyActivity activity) {

        SupplyPublication(Supply supply, RecordedConsumptionPeriod period, SupplyActivity activity, ZoneId zone) {
            this(supply, period.getFirstRecord(),
                    YearMonth.from(period.getFirstRecord().atZone(zone)),
                    YearMonth.from(period.getLastRecord().atZone(zone)),
                    activity);
        }

        boolean reaches(YearMonth month) {
            return !month.isBefore(firstMonth) && !month.isAfter(lastMonth);
        }
    }
}
