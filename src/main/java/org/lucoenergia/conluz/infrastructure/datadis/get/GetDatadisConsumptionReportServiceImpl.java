package org.lucoenergia.conluz.infrastructure.datadis.get;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.consumption.datadis.DatadisConsumption;
import org.lucoenergia.conluz.domain.consumption.datadis.get.CommunityDatadisConsumptionCsv;
import org.lucoenergia.conluz.domain.consumption.datadis.get.ConsumptionCsvMonthInFutureException;
import org.lucoenergia.conluz.domain.consumption.datadis.get.GetDatadisConsumptionReportService;
import org.lucoenergia.conluz.domain.consumption.datadis.get.GetDatadisConsumptionRepository;
import org.lucoenergia.conluz.domain.datadis.DatadisHourlyRecord;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.lucoenergia.conluz.infrastructure.datadis.csv.DatadisHourlyConsumptionCsv;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class GetDatadisConsumptionReportServiceImpl implements GetDatadisConsumptionReportService {

    private final GetDatadisConsumptionRepository getDatadisConsumptionRepository;
    private final GetSupplyRepository getSupplyRepository;
    private final ZoneResolver zoneResolver;
    private final Clock clock;

    public GetDatadisConsumptionReportServiceImpl(
            @Qualifier("getDatadisConsumptionRepositoryInflux") GetDatadisConsumptionRepository getDatadisConsumptionRepository,
            GetSupplyRepository getSupplyRepository,
            ZoneResolver zoneResolver,
            Clock clock) {
        this.getDatadisConsumptionRepository = getDatadisConsumptionRepository;
        this.getSupplyRepository = getSupplyRepository;
        this.zoneResolver = zoneResolver;
        this.clock = clock;
    }

    /**
     * One zone bounds the month and labels every record's date and time, as for a single supply's export, so a
     * supply's lines here are the lines of its own export.
     */
    @Override
    public CommunityDatadisConsumptionCsv getHourlyCsv(UUID communityId, YearMonth month) {
        ZoneId zone = zoneResolver.resolveZoneIdForCommunity(communityId);
        YearMonth currentMonth = YearMonth.now(clock.withZone(zone));
        if (month.isAfter(currentMonth)) {
            throw new ConsumptionCsvMonthInFutureException(month, currentMonth);
        }

        OffsetDateTime from = month.atDay(1).atStartOfDay(zone).toOffsetDateTime();
        OffsetDateTime toExclusive = month.plusMonths(1).atDay(1).atStartOfDay(zone).toOffsetDateTime();
        List<Supply> supplies = getSupplyRepository.findAllByCommunityId(communityId).stream()
                .sorted(Comparator.comparing(Supply::getCode))
                .toList();
        List<DatadisHourlyRecord<DatadisConsumption>> records = new ArrayList<>();
        for (Supply supply : supplies) {
            records.addAll(getDatadisConsumptionRepository.getHourlyRecordsByPeriod(supply, from, toExclusive));
        }

        return new CommunityDatadisConsumptionCsv("community-consumptions-" + month + ".csv",
                DatadisHourlyConsumptionCsv.write(records, zone));
    }
}
