package org.lucoenergia.conluz.infrastructure.admin.community.energy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.energy.CommunityEnergyScope;
import org.lucoenergia.conluz.domain.admin.community.energy.CommunityEnergyScopeResolver;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivity;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivityResolver;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyOutPeriod;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriod;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriodValidator;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsReferencePeriod;
import org.lucoenergia.conluz.domain.consumption.InvalidEnergyMetricsPeriodException;
import org.lucoenergia.conluz.domain.consumption.RecordedConsumptionPeriod;
import org.lucoenergia.conluz.domain.consumption.ReferenceMonthResolver;
import org.lucoenergia.conluz.domain.consumption.datadis.metrics.GetDatadisConsumptionAggregateRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.lucoenergia.conluz.infrastructure.consumption.ActiveSupplyScopeResolverImpl;
import org.lucoenergia.conluz.infrastructure.shared.time.DateConverter;
import org.lucoenergia.conluz.infrastructure.shared.time.TimeConfiguration;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The community's supplies in scope are those in it during at least one hour of the period, whatever their status
 * today and the membership status of their owner (CEM-002, #654).
 *
 * <p>The community has four supplies: one never out, one that left on 15 May 2026 and one that left on 1 April 2026
 * (both disabled today), and one disabled before status changes were dated, which has no history and is out for ever
 * (SUP-016).
 */
class CommunityEnergyScopeResolverTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Madrid");
    /** 2026-10-15T12:00 in Madrid. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-15T10:00:00Z"), ZoneOffset.UTC);
    private static final UUID COMMUNITY_ID = UUID.randomUUID();
    private static final OffsetDateTime MAY = OffsetDateTime.parse("2026-05-01T00:00:00+02:00");
    private static final OffsetDateTime JUNE = OffsetDateTime.parse("2026-06-01T00:00:00+02:00");

    private final GetSupplyRepository getSupplyRepository = mock(GetSupplyRepository.class);
    private final GetDatadisConsumptionAggregateRepository aggregateRepository =
            mock(GetDatadisConsumptionAggregateRepository.class);
    private final ReferenceMonthResolver referenceMonthResolver = mock(ReferenceMonthResolver.class);
    private final ZoneResolver zoneResolver = mock(ZoneResolver.class);
    private final TimeConfiguration timeConfiguration = mock(TimeConfiguration.class);

    private final Supply neverOut = SupplyMother.random().withEnabled(true).build();
    private final Supply leftMidMay = SupplyMother.random().withEnabled(false).build();
    private final Supply leftInApril = SupplyMother.random().withEnabled(false).build();
    private final Supply legacyDisabled = SupplyMother.random().withEnabled(false).build();

    private final CommunityEnergyScopeResolver resolver = new CommunityEnergyScopeResolverImpl(getSupplyRepository,
            new ActiveSupplyScopeResolverImpl(aggregateRepository, referenceMonthResolver,
                    new OutPeriodsActivityResolver(Map.of(
                            SupplyId.of(neverOut.getId()), List.of(),
                            SupplyId.of(leftMidMay.getId()),
                            List.of(new SupplyOutPeriod(LocalDate.of(2026, 5, 15), null)),
                            SupplyId.of(leftInApril.getId()),
                            List.of(new SupplyOutPeriod(LocalDate.of(2026, 4, 1), null)))),
                    new DateConverter(timeConfiguration)),
            zoneResolver, CLOCK);

    @BeforeEach
    void givenTheCommunitySupplies() {
        when(zoneResolver.resolveZoneIdForCommunity(COMMUNITY_ID)).thenReturn(ZONE);
        when(timeConfiguration.getZoneId()).thenReturn(ZONE);
        when(getSupplyRepository.findAllByCommunityId(COMMUNITY_ID))
                .thenReturn(List.of(neverOut, leftMidMay, leftInApril, legacyDisabled));
    }

    @Test
    @DisplayName("CEM-002 the supplies in scope are the community's supplies with an active hour in the period, "
            + "whatever their status today, each with its activity over it")
    void theSuppliesInScopeAreThoseWithAnActiveHourInThePeriod() {
        CommunityEnergyScope scope = resolve(MAY, JUNE, null);

        assertEquals(List.of(neverOut, leftMidMay), scope.getSupplies());
        assertEquals(ZONE, scope.getZone());
        // May 2026 has no daylight saving change: 31 days, and 14 of them before the exit.
        assertEquals(744, scope.getActivity(neverOut).activeHours());
        assertEquals(336, scope.getActivity(leftMidMay).activeHours());
    }

    @Test
    @DisplayName("CEM-002 CEM-006 a bucket counts only the supplies in the community during it")
    void aBucketCountsOnlyTheSuppliesInTheCommunityDuringIt() {
        CommunityEnergyScope scope = resolve(MAY, JUNE, null);

        assertEquals(2, scope.countActiveIn(day(2026, 5, 14), day(2026, 5, 15)));
        assertEquals(1, scope.countActiveIn(day(2026, 5, 15), day(2026, 5, 16)));
    }

    @Test
    @DisplayName("CEM-001 the latest published month is resolved over the supplies active in the search window, "
            + "each counted only in its active hours")
    void theLatestPublishedMonthIsResolvedOverTheActiveSupplies() {
        when(referenceMonthResolver.resolveLatestPublishedMonth(eq(List.of(neverOut, leftMidMay, leftInApril)),
                anyMap(), eq(ZONE))).thenReturn(Optional.of(YearMonth.of(2026, 5)));

        CommunityEnergyScope scope = resolve(null, null, EnergyMetricsReferencePeriod.LATEST_PUBLISHED_MONTH);

        EnergyMetricsPeriod period = scope.getPeriod().orElseThrow();
        assertEquals(MAY, period.getStartDate());
        assertEquals(JUNE, period.getEndDate());
        assertEquals(List.of(neverOut, leftMidMay), scope.getSupplies());
        verify(referenceMonthResolver, never()).resolveLatestPublishedMonth(any(), any(ZoneId.class));
    }

    @Test
    @DisplayName("CEM-001 AC2 no published month resolves no period, and counts the supplies active in the range "
            + "searched")
    void noPublishedMonthResolvesNoPeriod() {
        when(referenceMonthResolver.resolveLatestPublishedMonth(any(), anyMap(), any())).thenReturn(Optional.empty());

        CommunityEnergyScope scope = resolve(null, null, EnergyMetricsReferencePeriod.LATEST_PUBLISHED_MONTH);

        assertTrue(scope.getPeriod().isEmpty());
        assertEquals(List.of(neverOut, leftMidMay, leftInApril), scope.getSupplies());
    }

    @Test
    @DisplayName("EPR-002 an end after the start of the current hour is clipped to it")
    void anEndAfterTheCurrentHourIsClippedToIt() {
        CommunityEnergyScope scope = resolve(OffsetDateTime.parse("2026-10-01T00:00:00+02:00"),
                OffsetDateTime.parse("2026-11-01T00:00:00+01:00"), null);

        assertEquals(OffsetDateTime.parse("2026-10-15T12:00:00+02:00"),
                scope.getPeriod().orElseThrow().getEndDate());
    }

    @Test
    @DisplayName("EPR-003 the period is validated before any supply is read")
    void thePeriodIsValidatedBeforeAnySupplyIsRead() {
        assertThrows(InvalidEnergyMetricsPeriodException.class, () -> resolve(
                OffsetDateTime.parse("2026-10-15T12:00:00+02:00"), OffsetDateTime.parse("2026-10-16T00:00:00+02:00"),
                null));

        verifyNoInteractions(getSupplyRepository);
    }

    @Test
    @DisplayName("CEM-002 with neither dates nor a reference period, the period spans the records stored while each "
            + "supply was in the community")
    void withNeitherDatesNorAReferencePeriodThePeriodSpansTheRecordsStoredWhileActive() {
        when(aggregateRepository.findRecordedPeriod(neverOut)).thenReturn(Optional.of(
                new RecordedConsumptionPeriod(Instant.parse("2026-05-01T22:00:00Z"),
                        Instant.parse("2026-05-03T10:00:00Z"))));
        when(aggregateRepository.findRecordedPeriod(leftMidMay)).thenReturn(Optional.of(
                new RecordedConsumptionPeriod(Instant.parse("2026-04-30T22:00:00Z"),
                        Instant.parse("2026-05-20T10:00:00Z"))));
        // Out for ever: its records bound nothing, however early.
        when(aggregateRepository.findRecordedPeriod(legacyDisabled)).thenReturn(Optional.of(
                new RecordedConsumptionPeriod(Instant.parse("2026-01-01T00:00:00Z"),
                        Instant.parse("2026-09-01T00:00:00Z"))));

        EnergyMetricsPeriod period = resolve(null, null, null).getPeriod().orElseThrow();

        assertEquals(Instant.parse("2026-04-30T22:00:00Z"), period.getStartDate().toInstant());
        // leftMidMay's records end at its exit, local midnight of 15 May.
        assertEquals(Instant.parse("2026-05-14T22:00:00Z"), period.getEndDate().toInstant());
    }

    private CommunityEnergyScope resolve(OffsetDateTime startDate, OffsetDateTime endDate,
                                         EnergyMetricsReferencePeriod referencePeriod) {
        return resolver.resolve(COMMUNITY_ID, startDate, endDate, referencePeriod,
                EnergyMetricsPeriodValidator.MAX_LENGTH);
    }

    private static Instant day(int year, int month, int day) {
        return LocalDate.of(year, month, day).atStartOfDay(ZONE).toInstant();
    }

    /**
     * Cuts each supply's period at the given out periods, as the real resolver does from the stored histories; a
     * supply with no entry has no history and is out for ever, as a legacy disabled supply is.
     */
    private record OutPeriodsActivityResolver(Map<SupplyId, List<SupplyOutPeriod>> outPeriods)
            implements SupplyActivityResolver {

        @Override
        public Map<SupplyId, SupplyActivity> activity(Collection<SupplyId> supplyIds, Instant from,
                                                      Instant toExclusive, ZoneId zone) {
            Map<SupplyId, SupplyActivity> activity = new LinkedHashMap<>();
            supplyIds.forEach(supplyId -> activity.put(supplyId, SupplyActivity.of(outPeriods.getOrDefault(supplyId,
                    List.of(new SupplyOutPeriod(null, null))), from, toExclusive, zone)));
            return activity;
        }
    }
}
