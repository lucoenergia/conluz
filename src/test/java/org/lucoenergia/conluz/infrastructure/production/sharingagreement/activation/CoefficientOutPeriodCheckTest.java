package org.lucoenergia.conluz.infrastructure.production.sharingagreement.activation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.lock.LockSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.SupplyPartitionCoefficient;
import org.lucoenergia.conluz.domain.admin.supply.status.GetSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusChange;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusHistory;
import org.lucoenergia.conluz.domain.production.sharingagreement.activation.CoefficientActivationError;
import org.lucoenergia.conluz.domain.production.sharingagreement.activation.CoefficientActivationErrorCode;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CoefficientOutPeriodCheckTest {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final BigDecimal QUARTER = new BigDecimal("0.25");
    private static final LocalDate JANUARY_1 = LocalDate.of(2026, 1, 1);
    private static final LocalDate JUNE_1 = LocalDate.of(2026, 6, 1);
    private static final LocalDate JULY_1 = LocalDate.of(2026, 7, 1);
    private static final LocalDate AUGUST_1 = LocalDate.of(2026, 8, 1);

    @Mock
    private LockSupplyRepository lockSupplyRepository;
    @Mock
    private GetSupplyStatusChangeRepository getStatusChangeRepository;
    @Mock
    private GetSupplyRepository getSupplyRepository;
    @Mock
    private ZoneResolver zoneResolver;

    private CoefficientOutPeriodCheck check;
    private final Map<SupplyId, SupplyStatusHistory> histories = new HashMap<>();

    @BeforeEach
    void setUp() {
        when(zoneResolver.resolveApplicationZoneId()).thenReturn(MADRID);
        when(lockSupplyRepository.lockAllAsReferenced(any())).thenAnswer(invocation -> Set.copyOf(
                invocation.<Collection<SupplyId>>getArgument(0)));
        when(getStatusChangeRepository.findHistories(any())).thenReturn(histories);
        check = new CoefficientOutPeriodCheck(lockSupplyRepository, getStatusChangeRepository,
                new CoefficientActivationErrors(getSupplyRepository), zoneResolver);
    }

    @Test
    @DisplayName("SHA-021 a row placed, started earlier, ended later or reopened is checked; one only shortened is not")
    void onlyPlacedOrExtendedRowsAreChecked() {
        UUID supply = outSince(JULY_1);
        SupplyPartitionCoefficient pending = row(supply, QUARTER, null, null);
        SupplyPartitionCoefficient closedAtExit = row(supply, QUARTER, JANUARY_1, JULY_1);
        SupplyPartitionCoefficient openAtExit = row(supply, QUARTER, JANUARY_1, AUGUST_1);
        Map<UUID, SupplyPartitionCoefficient> before = byId(pending, closedAtExit, openAtExit);

        List<SupplyPartitionCoefficient> checked = CoefficientOutPeriodCheck.placedOrExtended(before, List.of(
                with(pending, AUGUST_1, null),
                with(closedAtExit, JANUARY_1, null),
                with(openAtExit, JANUARY_1, LocalDate.of(2026, 7, 15))));

        assertThat(checked).extracting(SupplyPartitionCoefficient::getId)
                .containsExactly(closedAtExit.getId(), pending.getId());
        assertThat(CoefficientOutPeriodCheck.placedOrExtended(before, List.of(
                with(closedAtExit, LocalDate.of(2025, 12, 1), JULY_1)))).hasSize(1);
        assertThat(CoefficientOutPeriodCheck.placedOrExtended(before, List.of(
                with(closedAtExit, JANUARY_1, AUGUST_1)))).hasSize(1);
        assertThat(CoefficientOutPeriodCheck.placedOrExtended(before, List.of(
                with(closedAtExit, LocalDate.of(2026, 2, 1), JUNE_1)))).isEmpty();
    }

    @Test
    @DisplayName("SHA-021 a pending row, or one of 0, is never checked")
    void pendingAndZeroRowsAreNeverChecked() {
        UUID supply = outSince(JULY_1);
        SupplyPartitionCoefficient zero = row(supply, BigDecimal.ZERO, null, null);
        SupplyPartitionCoefficient deactivated = row(supply, QUARTER, AUGUST_1, null);

        List<CoefficientActivationError> errors = check.lockAndCheck(byId(zero, deactivated),
                List.of(with(zero, AUGUST_1, null), with(deactivated, null, null)));

        assertThat(errors).isEmpty();
        verifyNoInteractions(lockSupplyRepository, getStatusChangeRepository);
    }

    @Test
    @DisplayName("SHA-007 SUP-021 the write locks the supplies of the rows it checks, all in one call, before it reads their "
            + "status changes")
    void theSuppliesAreLockedBeforeTheirChangesAreRead() {
        UUID first = outSince(JULY_1);
        UUID second = outSince(JULY_1);
        SupplyPartitionCoefficient a = row(first, QUARTER, null, null);
        SupplyPartitionCoefficient b = row(second, QUARTER, null, null);

        List<CoefficientActivationError> errors = check.lockAndCheck(Map.of(),
                List.of(with(a, AUGUST_1, null), with(b, JUNE_1, null)));

        InOrder order = inOrder(lockSupplyRepository, getStatusChangeRepository);
        order.verify(lockSupplyRepository).lockAllAsReferenced(Set.of(SupplyId.of(first), SupplyId.of(second)));
        order.verify(getStatusChangeRepository).findHistories(Set.of(SupplyId.of(first), SupplyId.of(second)));
        assertThat(errors).extracting(CoefficientActivationError::getCode)
                .containsOnly(CoefficientActivationErrorCode.SUPPLY_OUT_OF_COMMUNITY);
        // Ordered by start: b starts first
        assertThat(errors).extracting(error -> error.getParams().get("coefficientId"))
                .containsExactly(b.getId().toString(), a.getId().toString());
        assertThat(errors.get(0).getParams()).containsEntry("outFrom", "2026-07-01").containsEntry("outTo", null);
    }

    @Test
    @DisplayName("SUP-021 a supply gone when it is locked is answered as its coefficient gone, and nothing is read")
    void aSupplyGoneWhenLockedIsAnsweredAsItsCoefficientGone() {
        UUID supply = outSince(JULY_1);
        SupplyPartitionCoefficient row = row(supply, QUARTER, null, null);
        doReturn(Set.of()).when(lockSupplyRepository).lockAllAsReferenced(any());

        List<CoefficientActivationError> errors = check.lockAndCheck(Map.of(), List.of(with(row, AUGUST_1, null)));

        assertThat(errors).extracting(CoefficientActivationError::getCode)
                .containsExactly(CoefficientActivationErrorCode.COEFFICIENT_NOT_IN_AGREEMENT);
        verify(getStatusChangeRepository, never()).findHistories(any());
    }

    @Test
    @DisplayName("SHA-014 the preview runs the same check without any lock")
    void thePreviewTakesNoLock() {
        UUID supply = outSince(JULY_1);
        SupplyPartitionCoefficient row = row(supply, QUARTER, null, null);

        List<CoefficientActivationError> errors = check.check(Map.of(), List.of(with(row, AUGUST_1, null)));

        assertThat(errors).hasSize(1);
        verifyNoInteractions(lockSupplyRepository);
    }

    private UUID outSince(LocalDate date) {
        SupplyId id = SupplyId.of(UUID.randomUUID());
        histories.put(id, new SupplyStatusHistory(id, false, List.of(new SupplyStatusChange.Builder()
                .withId(UUID.randomUUID()).withSupplyId(id).withEnabled(false).withEffectiveDate(date).build())));
        return id.getId();
    }

    private static SupplyPartitionCoefficient row(UUID supplyId, BigDecimal value, LocalDate validFrom,
                                                  LocalDate validTo) {
        return new SupplyPartitionCoefficient.Builder()
                .withId(UUID.randomUUID())
                .withSupplyId(supplyId)
                .withPlantId(UUID.randomUUID())
                .withSharingAgreementId(UUID.randomUUID())
                .withCoefficient(value)
                .withValidFrom(validFrom == null ? null : validFrom.atStartOfDay(MADRID).toInstant())
                .withValidTo(validTo == null ? null : validTo.atStartOfDay(MADRID).toInstant())
                .build();
    }

    private static SupplyPartitionCoefficient with(SupplyPartitionCoefficient row, LocalDate validFrom,
                                                   LocalDate validTo) {
        return new SupplyPartitionCoefficient.Builder()
                .withId(row.getId())
                .withSupplyId(row.getSupplyId())
                .withPlantId(row.getPlantId())
                .withSharingAgreementId(row.getSharingAgreementId())
                .withCoefficient(row.getCoefficient())
                .withValidFrom(validFrom == null ? null : validFrom.atStartOfDay(MADRID).toInstant())
                .withValidTo(validTo == null ? null : validTo.atStartOfDay(MADRID).toInstant())
                .build();
    }

    private static Map<UUID, SupplyPartitionCoefficient> byId(SupplyPartitionCoefficient... rows) {
        Map<UUID, SupplyPartitionCoefficient> byId = new HashMap<>();
        for (SupplyPartitionCoefficient row : rows) {
            byId.put(row.getId(), row);
        }
        return byId;
    }
}
