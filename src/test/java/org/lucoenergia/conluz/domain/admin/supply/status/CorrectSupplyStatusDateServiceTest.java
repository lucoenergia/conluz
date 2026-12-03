package org.lucoenergia.conluz.domain.admin.supply.status;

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
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusHistory;
import org.lucoenergia.conluz.domain.production.plant.get.GetPlantRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.lucoenergia.conluz.infrastructure.admin.supply.status.CorrectSupplyStatusDateServiceImpl;
import org.lucoenergia.conluz.infrastructure.admin.supply.status.SupplyStatusChanges;
import org.lucoenergia.conluz.infrastructure.admin.user.lock.ActingAccountLock;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CorrectSupplyStatusDateServiceTest {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    /** 11:00 in Madrid on 2026-12-01. */
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);
    private static final LocalDate JULY_1 = LocalDate.of(2026, 7, 1);
    private static final LocalDate SEPTEMBER_1 = LocalDate.of(2026, 9, 1);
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
    private CorrectSupplyStatusChangeRepository correctStatusChangeRepository;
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

    private SupplyId supplyId;
    private SupplyStatusChange disabled;
    private SupplyStatusChange enabled;

    @BeforeEach
    void givenASupplyDisabledThenEnabled() {
        UUID communityId = UUID.randomUUID();
        Supply supply = SupplyMother.random()
                .withCommunity(CommunityMother.random().withId(communityId).build())
                .withEnabled(true)
                .build();
        supplyId = SupplyId.of(supply.getId());
        disabled = change(false, JULY_1);
        enabled = change(true, SEPTEMBER_1);
        when(zoneResolver.resolveZoneIdForCommunity(communityId)).thenReturn(MADRID);
        when(lockSupplyRepository.lock(supplyId)).thenReturn(true);
        when(zoneResolver.resolveApplicationZoneId()).thenReturn(MADRID);
        when(getStatusChangeRepository.findHistories(Set.of(supplyId)))
                .thenAnswer(invocation -> Map.of(supplyId, new SupplyStatusHistory(supplyId, true, List.of(disabled, enabled))));
        when(getSupplyRepository.findById(supplyId)).thenReturn(Optional.of(supply));
        when(getStatusChangeRepository.findLatest(supplyId, 2)).thenReturn(List.of(enabled, disabled));
    }

    @Test
    @DisplayName("SUP-018 the supply is locked before it or its changes are read, and before the correction")
    void locksTheSupplyBeforeReadingIt() {
        service().correct(supplyId, LocalDate.of(2026, 8, 15), ADMIN);

        InOrder order = inOrder(lockSupplyRepository, getSupplyRepository, getStatusChangeRepository,
                correctStatusChangeRepository);
        order.verify(lockSupplyRepository).lock(supplyId);
        order.verify(getSupplyRepository).findById(supplyId);
        order.verify(getStatusChangeRepository).findLatest(supplyId, 2);
        order.verify(correctStatusChangeRepository).correct(enabled, LocalDate.of(2026, 8, 15), ADMIN, NOW);
    }

    @Test
    @DisplayName("SUP-018 a supply that is gone when it is locked is answered as not found, and nothing is read or "
            + "written")
    void aSupplyGoneWhenLockedIsNotFound() {
        when(lockSupplyRepository.lock(supplyId)).thenReturn(false);

        assertThrows(SupplyNotFoundException.class, () -> service().correct(supplyId, JULY_1, ADMIN));

        verifyNoInteractions(getSupplyRepository, getStatusChangeRepository, correctStatusChangeRepository);
    }

    @Test
    @DisplayName("SUP-015 a supply without changes is refused, whatever the date, and nothing is written")
    void aSupplyWithoutChangesIsRefused() {
        when(getStatusChangeRepository.findLatest(supplyId, 2)).thenReturn(List.of());

        assertThrows(SupplyStatusChangeNotFoundException.class,
                () -> service().correct(supplyId, TODAY.plusDays(1), ADMIN));

        verify(correctStatusChangeRepository, never()).correct(any(), any(), any(), any());
    }

    @Test
    @DisplayName("SUP-015 a date after today in the community's time zone is refused, and nothing is written")
    void aDateAfterTodayIsRefused() {
        assertThrows(SupplyStatusDateInFutureException.class,
                () -> service().correct(supplyId, TODAY.plusDays(1), ADMIN));

        verify(correctStatusChangeRepository, never()).correct(any(), any(), any(), any());
    }

    @Test
    @DisplayName("SUP-015 a date before the change before the last one is refused, and nothing is written")
    void aDateBeforeTheChangeBeforeTheLastIsRefused() {
        assertThrows(SupplyStatusDateBeforePreviousException.class,
                () -> service().correct(supplyId, JULY_1.minusDays(1), ADMIN));

        verify(correctStatusChangeRepository, never()).correct(any(), any(), any(), any());
    }

    @Test
    @DisplayName("SUP-015 a date equal to the change before the last one is applied")
    void aDateEqualToTheChangeBeforeTheLastIsApplied() {
        service().correct(supplyId, JULY_1, ADMIN);

        verify(correctStatusChangeRepository).correct(enabled, JULY_1, ADMIN, NOW);
    }

    @Test
    @DisplayName("SUP-015 a date equal to the last change's current date is not written")
    void aDateEqualToTheLastChangesDateIsNotWritten() {
        service().correct(supplyId, SEPTEMBER_1, ADMIN);

        verify(correctStatusChangeRepository, never()).correct(any(), any(), any(), any());
    }

    @Test
    @DisplayName("SUP-015 the only change of a supply has no lower bound: any date not after today is applied")
    void theOnlyChangeHasNoLowerBound() {
        when(getStatusChangeRepository.findLatest(supplyId, 2)).thenReturn(List.of(disabled));

        service().correct(supplyId, LocalDate.of(2020, 1, 1), ADMIN);

        verify(correctStatusChangeRepository).correct(disabled, LocalDate.of(2020, 1, 1), ADMIN, NOW);
    }

    private SupplyStatusChange change(boolean enabled, LocalDate effectiveDate) {
        return new SupplyStatusChange.Builder()
                .withId(UUID.randomUUID())
                .withSupplyId(supplyId)
                .withEnabled(enabled)
                .withEffectiveDate(effectiveDate)
                .withChangedBy(ADMIN)
                .withChangedAt(NOW)
                .build();
    }

    private CorrectSupplyStatusDateService service() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        return new CorrectSupplyStatusDateServiceImpl(new SupplyStatusChanges(lockSupplyRepository,
                getSupplyRepository, getStatusChangeRepository, createStatusChangeRepository,
                disableSupplyRepository, enableSupplyRepository, getPlantRepository, getCoefficientRepository,
                zoneResolver, clock, mock(ActingAccountLock.class)),
                getStatusChangeRepository, correctStatusChangeRepository, clock, mock(ActingAccountLock.class));
    }
}
