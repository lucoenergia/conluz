package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

import org.lucoenergia.conluz.domain.consumption.MonthlyPublication;

import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Collection;
import java.util.Optional;

/**
 * Where the analysed range of observed sharing ends (OBS-001): the latest of the 24 complete months before the
 * current one in which the plant covers every expected hour, and at least one analysed consumer supply's
 * published records do too.
 *
 * <p>A month the plant published and no consumer did is production no one can be shown to receive. One consumer
 * is enough: the supplies late on that month count in the share without data, which explains them (#657).</p>
 */
public final class CompleteMonths {

    private CompleteMonths() {
    }

    /**
     * The latest complete month, or empty when none of the candidates is: the plant is then not computable
     * (OBS-006).
     *
     * @param plant     the plant supply's coverage, each day from its source of G
     * @param consumers the analysed consumer supplies' published coverage, the plant's own supply and the
     *                  not-computable supplies left out; a supply without a published record is absent
     */
    public static Optional<YearMonth> latest(HourlyCoverage plant, Collection<HourlyCoverage> consumers,
                                             YearMonth currentMonth, ZoneId zone) {
        YearMonth earliest = MonthlyPublication.firstCandidate(currentMonth);
        YearMonth plantFirstMonth = YearMonth.from(plant.firstRecord().atZone(zone));
        if (plantFirstMonth.isAfter(earliest)) {
            earliest = plantFirstMonth;
        }
        for (YearMonth month = currentMonth.minusMonths(1); !month.isBefore(earliest); month = month.minusMonths(1)) {
            YearMonth candidate = month;
            if (plant.coversMonth(candidate, zone)
                    && consumers.stream().anyMatch(consumer -> consumer.coversMonth(candidate, zone))) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }
}
