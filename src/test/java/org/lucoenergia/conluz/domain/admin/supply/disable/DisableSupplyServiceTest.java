package org.lucoenergia.conluz.domain.admin.supply.disable;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException;
import org.lucoenergia.conluz.domain.admin.supply.disable.DisableSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.enable.EnableSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.lock.LockSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.GetSupplyPartitionCoefficientRepository;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.SupplyPartitionCoefficient;
import org.lucoenergia.conluz.domain.admin.supply.status.CreateSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.GetSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyAlreadyDisabledException;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyOutPeriodOverlapsPartitionCoefficientException;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusChange;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusDateBeforePreviousException;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusDateInFutureException;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusHistory;
import org.lucoenergia.conluz.domain.production.plant.get.GetPlantRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.lucoenergia.conluz.infrastructure.admin.supply.disable.DisableSupplyServiceImpl;
import org.lucoenergia.conluz.infrastructure.admin.supply.status.SupplyStatusChanges;
import org.lucoenergia.conluz.infrastructure.admin.user.lock.ActingAccountLock;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DisableSupplyServiceTest {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    /** 11:00 in Madrid on 2026-12-01. */
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);
    private static final UserId ADMIN = UserId.of(UUID.randomUUID());

    @Mock
    private LockSupplyRepository lockSupplyRepository;
    @Mock
    private GetSupplyRepository getSupplyRepository;
    @Mock
    private GetSupplyStatusChangeRepository getStatusChangeRepository;
    @Mock
    private CreateSupplyStatusChangeRepository createStatusChangeRepository;
    @Mock
    private DisableSupplyRepository disableSupplyRepository;
    @Mock
    private EnableSupplyRepository enableSupplyRepository;
    @Mock
    private GetPlantRepository getPlantRepository;
    @Mock
    private GetSupplyPartitionCoefficientRepository getCoefficientRepository;
    @Mock
    private ZoneResolver zoneResolver;

    private UUID communityId;
    private Supply supply;
    private SupplyId supplyId;

    @BeforeEach
    void givenAEnabledSupplyWithoutChanges() {
        communityId = UUID.randomUUID();
        supply = SupplyMother.random()
                .withCommunity(CommunityMother.random().withId(communityId).build())
                .withEnabled(true)
                .build();
        supplyId = SupplyId.of(supply.getId());
        when(zoneResolver.resolveZoneIdForCommunity(communityId)).thenReturn(MADRID);
        when(lockSupplyRepository.lock(supplyId)).thenReturn(true);
        when(zoneResolver.resolveApplicationZoneId()).thenReturn(MADRID);
        when(getStatusChangeRepository.findHistories(Set.of(supplyId)))
                .thenAnswer(invocation -> Map.of(supplyId, new SupplyStatusHistory(supplyId, true, List.of())));
        when(getSupplyRepository.findById(supplyId)).thenReturn(Optional.of(supply));
        when(getStatusChangeRepository.findLatest(any(), anyInt())).thenReturn(List.of());
    }

    @Test
    @DisplayName("SUP-018 the supply is locked before it or its changes are read, and before anything is written")
    void locksTheSupplyBeforeReadingIt() {
        service(NOW).disable(supplyId, TODAY, ADMIN);

        InOrder order = inOrder(lockSupplyRepository, getSupplyRepository, getStatusChangeRepository,
                disableSupplyRepository, createStatusChangeRepository);
        order.verify(lockSupplyRepository).lock(supplyId);
        order.verify(getSupplyRepository).findById(supplyId);
        order.verify(getStatusChangeRepository).findLatest(supplyId, 1);
        order.verify(disableSupplyRepository).disable(supplyId);
        order.verify(createStatusChangeRepository).create(any());
    }

    @Test
    @DisplayName("SUP-018 a supply that is gone when it is locked is answered as not found, and nothing is read or "
            + "written")
    void aSupplyGoneWhenLockedIsNotFound() {
        when(lockSupplyRepository.lock(supplyId)).thenReturn(false);

        assertThrows(SupplyNotFoundException.class, () -> service(NOW).disable(supplyId, TODAY, ADMIN));

        verifyNoInteractions(getSupplyRepository, getStatusChangeRepository, disableSupplyRepository,
                createStatusChangeRepository);
    }

    @Test
    @DisplayName("SUP-013 the change is recorded with the supply, the new status, the effective date, its author and "
            + "the instant it was made")
    void recordsTheChange() {
        service(NOW).disable(supplyId, TODAY.minusDays(3), ADMIN);

        ArgumentCaptor<SupplyStatusChange> change = ArgumentCaptor.forClass(SupplyStatusChange.class);
        verify(createStatusChangeRepository).create(change.capture());
        assertThat(change.getValue().getId()).isNotNull();
        assertThat(change.getValue().getSupplyId()).isEqualTo(supplyId);
        assertThat(change.getValue().isEnabled()).isEqualTo(false);
        assertThat(change.getValue().getEffectiveDate()).isEqualTo(TODAY.minusDays(3));
        assertThat(change.getValue().getChangedBy()).contains(ADMIN);
        assertThat(change.getValue().getChangedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("SUP-013 a supply that is already disabled is refused before its date is looked at, and nothing is "
            + "written")
    void aSupplyAlreadyDisabledIsRefused() {
        when(getSupplyRepository.findById(supplyId)).thenReturn(Optional.of(supply.copy().withEnabled(false).build()));

        assertThrows(SupplyAlreadyDisabledException.class, () -> service(NOW).disable(supplyId, TODAY.plusDays(5), ADMIN));

        assertNothingWritten();
    }

    @Test
    @DisplayName("SUP-014 a date after today in the community's time zone is refused, and nothing is written")
    void aDateAfterTodayIsRefused() {
        assertThrows(SupplyStatusDateInFutureException.class,
                () -> service(NOW).disable(supplyId, TODAY.plusDays(1), ADMIN));

        assertNothingWritten();
    }

    @Test
    @DisplayName("SUP-014 today is the community's today: at 23:30 UTC on 2026-11-30 it is 2026-12-01 in Madrid, "
            + "which is accepted, while 2026-12-02 is refused")
    void todayIsTheCommunitysToday() {
        Instant beforeMidnightInUtc = Instant.parse("2026-11-30T23:30:00Z");

        assertThrows(SupplyStatusDateInFutureException.class,
                () -> service(beforeMidnightInUtc).disable(supplyId, LocalDate.of(2026, 12, 2), ADMIN));
        service(beforeMidnightInUtc).disable(supplyId, LocalDate.of(2026, 12, 1), ADMIN);

        verify(createStatusChangeRepository).create(any());
    }

    @Test
    @DisplayName("SUP-014 a date before the supply's last change is refused, and nothing is written")
    void aDateBeforeTheLastChangeIsRefused() {
        givenALastChangeOn(TODAY.minusDays(10));

        assertThrows(SupplyStatusDateBeforePreviousException.class,
                () -> service(NOW).disable(supplyId, TODAY.minusDays(11), ADMIN));

        assertNothingWritten();
    }

    @Test
    @DisplayName("SUP-014 a date equal to the supply's last change is accepted")
    void aDateEqualToTheLastChangeIsAccepted() {
        givenALastChangeOn(TODAY.minusDays(10));

        service(NOW).disable(supplyId, TODAY.minusDays(10), ADMIN);

        verify(disableSupplyRepository).disable(supplyId);
        verify(createStatusChangeRepository).create(any());
    }

    private void givenALastChangeOn(LocalDate effectiveDate) {
        when(getStatusChangeRepository.findLatest(supplyId, 1)).thenReturn(List.of(new SupplyStatusChange.Builder()
                .withId(UUID.randomUUID())
                .withSupplyId(supplyId)
                .withEnabled(true)
                .withEffectiveDate(effectiveDate)
                .withChangedBy(ADMIN)
                .withChangedAt(NOW)
                .build()));
    }

    @Test
    @DisplayName("SUP-020 a supply a plant is attached to is not disabled, and nothing is written")
    void aSupplyAPlantIsAttachedToIsNotDisabled() {
        when(getPlantRepository.existsBySupply(supplyId)).thenReturn(true);

        assertThrows(SupplyWithPlantCannotBeDisabledException.class,
                () -> service(NOW).disable(supplyId, TODAY, ADMIN));

        assertNothingWritten();
    }

    @Test
    @DisplayName("SUP-019 SUP-021 the supply's coefficients are read after its lock, and one above 0 that the exit "
            + "overlaps refuses the disable, with nothing written")
    void anOverlappedCoefficientRefusesTheDisable() {
        UUID agreementId = UUID.randomUUID();
        when(getCoefficientRepository.findAllBySupplyIdOrderByValidFromAsc(supplyId.getId())).thenReturn(List.of(
                coefficient(agreementId, new BigDecimal("0.25"), LocalDate.of(2026, 1, 1), null)));

        SupplyOutPeriodOverlapsPartitionCoefficientException refusal = assertThrows(
                SupplyOutPeriodOverlapsPartitionCoefficientException.class,
                () -> service(NOW).disable(supplyId, TODAY, ADMIN));

        assertThat(refusal.getSharingAgreementId()).isEqualTo(agreementId);
        assertThat(refusal.getValidFrom()).isEqualTo(LocalDate.of(2026, 1, 1));
        assertThat(refusal.getValidTo()).isNull();
        InOrder order = inOrder(lockSupplyRepository, getPlantRepository, getStatusChangeRepository,
                getCoefficientRepository);
        order.verify(lockSupplyRepository).lock(supplyId);
        order.verify(getPlantRepository).existsBySupply(supplyId);
        order.verify(getStatusChangeRepository).findHistories(Set.of(supplyId));
        order.verify(getCoefficientRepository).findAllBySupplyIdOrderByValidFromAsc(supplyId.getId());
        assertNothingWritten();
    }

    @Test
    @DisplayName("SUP-019 pending coefficients and coefficients of 0 never refuse a disable")
    void pendingAndZeroCoefficientsNeverRefuse() {
        when(getCoefficientRepository.findAllBySupplyIdOrderByValidFromAsc(supplyId.getId())).thenReturn(List.of(
                coefficient(UUID.randomUUID(), BigDecimal.ZERO, LocalDate.of(2026, 1, 1), null),
                coefficient(UUID.randomUUID(), new BigDecimal("0.25"), null, null)));

        service(NOW).disable(supplyId, TODAY, ADMIN);

        verify(disableSupplyRepository).disable(supplyId);
    }

    private SupplyPartitionCoefficient coefficient(UUID agreementId, BigDecimal value, LocalDate validFrom,
                                                   LocalDate validTo) {
        return new SupplyPartitionCoefficient.Builder()
                .withId(UUID.randomUUID())
                .withSupplyId(supplyId.getId())
                .withPlantId(UUID.randomUUID())
                .withSharingAgreementId(agreementId)
                .withCoefficient(value)
                .withValidFrom(validFrom == null ? null : validFrom.atStartOfDay(MADRID).toInstant())
                .withValidTo(validTo == null ? null : validTo.atStartOfDay(MADRID).toInstant())
                .build();
    }

    private void assertNothingWritten() {
        verify(disableSupplyRepository, never()).disable(any());
        verify(enableSupplyRepository, never()).enable(any());
        verify(createStatusChangeRepository, never()).create(any());
    }

    private DisableSupplyService service(Instant now) {
        return new DisableSupplyServiceImpl(new SupplyStatusChanges(lockSupplyRepository, getSupplyRepository,
                getStatusChangeRepository, createStatusChangeRepository, disableSupplyRepository,
                enableSupplyRepository, getPlantRepository, getCoefficientRepository, zoneResolver,
                Clock.fixed(now, ZoneOffset.UTC), mock(ActingAccountLock.class)));
    }
}
