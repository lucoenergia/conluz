package org.lucoenergia.conluz.domain.production.plant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.lock.LockSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.GetSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusHistory;
import org.lucoenergia.conluz.domain.production.plant.get.GetPlantRepository;
import org.lucoenergia.conluz.domain.production.plant.update.UpdatePlantRepository;
import org.lucoenergia.conluz.domain.production.plant.update.UpdatePlantService;
import org.lucoenergia.conluz.domain.shared.PlantId;
import org.lucoenergia.conluz.domain.shared.SupplyCode;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.infrastructure.production.plant.update.UpdatePlantServiceImpl;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UpdatePlantServiceTest {

    @Mock
    private UpdatePlantRepository updatePlantRepository;
    @Mock
    private GetPlantRepository getPlantRepository;
    @Mock
    private GetSupplyRepository getSupplyRepository;
    @Mock
    private LockSupplyRepository lockSupplyRepository;
    @Mock
    private GetSupplyStatusChangeRepository getStatusChangeRepository;

    /**
     * Every supply is enabled unless a test says otherwise.
     */
    @BeforeEach
    void everySupplyIsEnabled() {
        lenient().when(getStatusChangeRepository.findHistories(any())).thenAnswer(invocation -> {
            Map<SupplyId, SupplyStatusHistory> histories = new HashMap<>();
            invocation.<Collection<SupplyId>>getArgument(0)
                    .forEach(id -> histories.put(id, new SupplyStatusHistory(id, true, List.of())));
            return histories;
        });
    }

    private UpdatePlantService service() {
        return new UpdatePlantServiceImpl(updatePlantRepository, getPlantRepository, getSupplyRepository,
                lockSupplyRepository, getStatusChangeRepository);
    }

    @Test
    void sup001_update_movingThePlant_locksTheNewSupplyBeforeWriting() {
        Supply target = SupplyMother.random().build();
        Plant update = movedTo(target);
        when(getSupplyRepository.findByCode(SupplyCode.of(target.getCode()))).thenReturn(Optional.of(target));
        when(lockSupplyRepository.lockAsReferenced(SupplyId.of(target.getId()))).thenReturn(true);

        service().update(update);

        InOrder order = inOrder(lockSupplyRepository, updatePlantRepository);
        order.verify(lockSupplyRepository).lockAsReferenced(SupplyId.of(target.getId()));
        order.verify(updatePlantRepository).update(update);
    }

    @Test
    void sup001_update_movingThePlant_throwsSupplyNotFound_whenTheNewSupplyIsDeletedBeforeTheLock() {
        Supply target = SupplyMother.random().build();
        Plant update = movedTo(target);
        when(getSupplyRepository.findByCode(SupplyCode.of(target.getCode()))).thenReturn(Optional.of(target));
        when(lockSupplyRepository.lockAsReferenced(SupplyId.of(target.getId()))).thenReturn(false);

        assertThrows(SupplyNotFoundException.class, () -> service().update(update));

        verifyNoInteractions(updatePlantRepository);
    }

    @Test
    void update_keepingTheSupply_locksNothing() {
        Plant current = PlantMother.random(SupplyMother.random().build()).build();
        when(getPlantRepository.findById(PlantId.of(current.getId()))).thenReturn(Optional.of(current));

        service().update(current);

        verifyNoInteractions(lockSupplyRepository, getSupplyRepository);
        verify(updatePlantRepository).update(current);
    }

    @Test
    void update_unknownPlant_throwsPlantNotFound_beforeLookingAtTheSupply() {
        Plant update = PlantMother.random(SupplyMother.random().build()).build();
        when(getPlantRepository.findById(PlantId.of(update.getId()))).thenReturn(Optional.empty());

        assertThrows(PlantNotFoundException.class, () -> service().update(update));

        verifyNoInteractions(getSupplyRepository, lockSupplyRepository);
        verify(updatePlantRepository, never()).update(any());
    }

    private Plant movedTo(Supply target) {
        Plant current = PlantMother.random(SupplyMother.random().build()).build();
        when(getPlantRepository.findById(PlantId.of(current.getId()))).thenReturn(Optional.of(current));
        return PlantMother.random(target).withId(current.getId()).build();
    }
    @Test
    @DisplayName("PLT-006 SUP-021 moving a plant reads the new supply's status after its lock, and refuses a supply "
            + "disabled today")
    void plt006_update_movingThePlant_refusesASupplyDisabledToday() {
        Supply target = SupplyMother.random().build();
        SupplyId id = SupplyId.of(target.getId());
        Plant update = movedTo(target);
        when(getSupplyRepository.findByCode(SupplyCode.of(target.getCode()))).thenReturn(Optional.of(target));
        when(lockSupplyRepository.lockAsReferenced(id)).thenReturn(true);
        when(getStatusChangeRepository.findHistories(Set.of(id)))
                .thenReturn(Map.of(id, new SupplyStatusHistory(id, false, List.of())));

        assertThrows(SupplyDisabledException.class, () -> service().update(update));

        InOrder order = inOrder(lockSupplyRepository, getStatusChangeRepository);
        order.verify(lockSupplyRepository).lockAsReferenced(id);
        order.verify(getStatusChangeRepository).findHistories(Set.of(id));
        verify(updatePlantRepository, never()).update(any());
    }
}
