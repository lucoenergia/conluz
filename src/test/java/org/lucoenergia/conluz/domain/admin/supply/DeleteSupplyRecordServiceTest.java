package org.lucoenergia.conluz.domain.admin.supply;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lucoenergia.conluz.domain.admin.supply.delete.DeleteSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.delete.DeleteSupplyRecordService;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplyHasPartitionCoefficientsException;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplyHasPlantsException;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplySeriesKeys;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.shelly.SupplyShelly;
import org.lucoenergia.conluz.domain.admin.supply.lock.LockSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.GetSupplyPartitionCoefficientRepository;
import org.lucoenergia.conluz.domain.production.plant.get.GetPlantRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.infrastructure.admin.supply.delete.DeleteSupplyRecordServiceImpl;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DeleteSupplyRecordServiceTest {

    @Mock
    private DeleteSupplyRepository deleteSupplyRepository;
    @Mock
    private LockSupplyRepository lockSupplyRepository;
    @Mock
    private GetPlantRepository getPlantRepository;
    @Mock
    private GetSupplyPartitionCoefficientRepository getSupplyPartitionCoefficientRepository;
    @Mock
    private GetSupplyRepository getSupplyRepository;

    private DeleteSupplyRecordService service() {
        return new DeleteSupplyRecordServiceImpl(deleteSupplyRepository, lockSupplyRepository, getPlantRepository,
                getSupplyPartitionCoefficientRepository, getSupplyRepository);
    }

    @Test
    void sup001_delete_locksTheSupplyBeforeCheckingItsPlantsAndCoefficients() {
        SupplyId id = SupplyId.of(UUID.randomUUID());
        when(lockSupplyRepository.lock(id)).thenReturn(true);
        when(getSupplyRepository.findById(id)).thenReturn(Optional.of(supply(id, "ES0021000000000001AB0F", "prefix")));

        service().delete(id);

        InOrder order = inOrder(lockSupplyRepository, getPlantRepository, getSupplyPartitionCoefficientRepository,
                getSupplyRepository, deleteSupplyRepository);
        order.verify(lockSupplyRepository).lock(id);
        order.verify(getPlantRepository).existsBySupply(id);
        order.verify(getSupplyPartitionCoefficientRepository).existsBySupply(id);
        order.verify(getSupplyRepository).findById(id);
        order.verify(deleteSupplyRepository).delete(id);
    }

    @Test
    @DisplayName("SUP-022 the deletion returns the code and the Shelly prefix the supply's series are stored under")
    void sup022_delete_returnsTheSeriesKeysReadBeforeTheDeletion() {
        SupplyId id = SupplyId.of(UUID.randomUUID());
        when(lockSupplyRepository.lock(id)).thenReturn(true);
        when(getSupplyRepository.findById(id)).thenReturn(Optional.of(supply(id, "ES0021000000000001AB0F", "prefix")));

        assertEquals(new SupplySeriesKeys(id, "ES0021000000000001AB0F", "prefix"), service().delete(id));
    }

    @Test
    @DisplayName("SUP-022 a supply without Shelly details has no prefix")
    void sup022_delete_withoutShellyDetails_returnsNoPrefix() {
        SupplyId id = SupplyId.of(UUID.randomUUID());
        when(lockSupplyRepository.lock(id)).thenReturn(true);
        when(getSupplyRepository.findById(id)).thenReturn(Optional.of(supply(id, "ES0021000000000001AB0F", null)));

        assertNull(service().delete(id).prefix());
    }

    private static Supply supply(SupplyId id, String code, String prefix) {
        return new Supply.Builder()
                .withId(id.getId())
                .withCode(code)
                .withShelly(prefix == null ? null : new SupplyShelly.Builder().withMqttPrefix(prefix).build())
                .build();
    }

    @Test
    void sup001_delete_withPlants_throwsAndDeletesNothing() {
        SupplyId id = SupplyId.of(UUID.randomUUID());
        when(lockSupplyRepository.lock(id)).thenReturn(true);
        when(getPlantRepository.existsBySupply(id)).thenReturn(true);

        assertThrows(SupplyHasPlantsException.class, () -> service().delete(id));

        verifyNoInteractions(deleteSupplyRepository);
    }

    @Test
    void sup001_delete_withPartitionCoefficients_throwsAndDeletesNothing() {
        SupplyId id = SupplyId.of(UUID.randomUUID());
        when(lockSupplyRepository.lock(id)).thenReturn(true);
        when(getSupplyPartitionCoefficientRepository.existsBySupply(id)).thenReturn(true);

        assertThrows(SupplyHasPartitionCoefficientsException.class, () -> service().delete(id));

        verifyNoInteractions(deleteSupplyRepository);
    }

    @Test
    void delete_withUnknownSupply_throwsNotFoundAndDeletesNothing() {
        SupplyId id = SupplyId.of(UUID.randomUUID());
        when(lockSupplyRepository.lock(id)).thenReturn(false);

        assertThrows(SupplyNotFoundException.class, () -> service().delete(id));

        verifyNoInteractions(getPlantRepository, getSupplyPartitionCoefficientRepository, deleteSupplyRepository);
    }
}
