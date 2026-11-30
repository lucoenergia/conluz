package org.lucoenergia.conluz.infrastructure.datadis.get;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.consumption.datadis.DatadisConsumption;
import org.lucoenergia.conluz.domain.consumption.datadis.get.CommunityDatadisConsumptionCsv;
import org.lucoenergia.conluz.domain.consumption.datadis.get.ConsumptionCsvMonthInFutureException;
import org.lucoenergia.conluz.domain.consumption.datadis.get.GetDatadisConsumptionRepository;
import org.lucoenergia.conluz.domain.datadis.DatadisHourlyRecord;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GetDatadisConsumptionReportServiceTest {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final UUID COMMUNITY_ID = UUID.randomUUID();
    private static final YearMonth SEPTEMBER = YearMonth.of(2026, 9);

    private final GetDatadisConsumptionRepository getDatadisConsumptionRepository =
            mock(GetDatadisConsumptionRepository.class);
    private final GetSupplyRepository getSupplyRepository = mock(GetSupplyRepository.class);
    private final ZoneResolver zoneResolver = mock(ZoneResolver.class);
    private GetDatadisConsumptionReportServiceImpl service;

    @BeforeEach
    void setUp() {
        when(zoneResolver.resolveZoneIdForCommunity(COMMUNITY_ID)).thenReturn(MADRID);
        service = new GetDatadisConsumptionReportServiceImpl(getDatadisConsumptionRepository, getSupplyRepository,
                zoneResolver, Clock.fixed(Instant.parse("2026-11-10T09:30:00Z"), ZoneId.of("UTC")));
    }

    @Test
    @DisplayName("DCX-003 a month after the current one is refused before any supply or record is read")
    void aFutureMonthIsRefusedBeforeAnyRead() {
        assertThrows(ConsumptionCsvMonthInFutureException.class,
                () -> service.getHourlyCsv(COMMUNITY_ID, YearMonth.of(2026, 12)));

        verifyNoInteractions(getSupplyRepository, getDatadisConsumptionRepository);
    }

    @Test
    @DisplayName("DCX-003 every supply is read over the month's local midnights, the end excluded")
    void everySupplyIsReadOverTheLocalMonth() {
        Supply first = supply("ES0000000000000000AA0F");
        Supply second = supply("ES0000000000000000BB0F");
        when(getSupplyRepository.findAllByCommunityId(COMMUNITY_ID)).thenReturn(List.of(second, first));
        when(getDatadisConsumptionRepository.getHourlyRecordsByPeriod(any(), any(), any())).thenReturn(List.of());

        service.getHourlyCsv(COMMUNITY_ID, SEPTEMBER);

        OffsetDateTime from = OffsetDateTime.parse("2026-09-01T00:00:00+02:00");
        OffsetDateTime toExclusive = OffsetDateTime.parse("2026-10-01T00:00:00+02:00");
        verify(getDatadisConsumptionRepository).getHourlyRecordsByPeriod(first, from, toExclusive);
        verify(getDatadisConsumptionRepository).getHourlyRecordsByPeriod(second, from, toExclusive);
    }

    @Test
    @DisplayName("DCX-009 the supplies' records are grouped in ascending CUPS order, whatever order the supplies are found in, in a file named after the month")
    void recordsAreGroupedInAscendingCupsOrder() {
        Supply a = supply("ES0000000000000000AA0F");
        Supply b = supply("ES0000000000000000BB0F");
        Supply c = supply("ES0000000000000000CC0F");
        when(getSupplyRepository.findAllByCommunityId(COMMUNITY_ID)).thenReturn(List.of(c, a, b));
        stubRecords(a, "2026-09-01T10:00:00Z", "2026-09-02T10:00:00Z");
        stubRecords(b, "2026-09-01T08:00:00Z");
        stubRecords(c, "2026-09-01T09:00:00Z");

        CommunityDatadisConsumptionCsv file = service.getHourlyCsv(COMMUNITY_ID, SEPTEMBER);

        assertEquals("community-consumptions-2026-09.csv", file.filename());
        List<String> cups = new String(file.content(), StandardCharsets.UTF_8).lines().skip(1)
                .map(line -> line.substring(0, line.indexOf(';')))
                .toList();
        assertEquals(List.of(a.getCode(), a.getCode(), b.getCode(), c.getCode()), cups);
    }

    private void stubRecords(Supply supply, String... instants) {
        List<DatadisHourlyRecord<DatadisConsumption>> records = Arrays.stream(instants)
                .map(instant -> {
                    DatadisConsumption consumption = new DatadisConsumption();
                    consumption.setCups(supply.getCode());
                    consumption.setConsumptionKWh(1f);
                    return new DatadisHourlyRecord<>(Instant.parse(instant), consumption);
                })
                .toList();
        when(getDatadisConsumptionRepository.getHourlyRecordsByPeriod(eq(supply),
                any(), any())).thenReturn(records);
    }

    private static Supply supply(String cups) {
        return SupplyMother.random(UserMother.randomUser()).withCode(cups).build();
    }
}
