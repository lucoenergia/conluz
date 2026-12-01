package org.lucoenergia.conluz.infrastructure.admin.supply.enable;

import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException;
import org.lucoenergia.conluz.domain.admin.supply.enable.EnableSupplyRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyEntity;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyEntityMapper;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyRepository;
import org.mockito.Mockito;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EnableSupplyRepositoryTest {

    private final SupplyRepository repository = Mockito.mock(SupplyRepository.class);
    private final SupplyEntityMapper mapper = Mockito.mock(SupplyEntityMapper.class);

    private final EnableSupplyRepository enableSupplyRepositoryDatabase = new EnableSupplyRepositoryDatabase(repository, mapper);

    @Test
    void shouldEnableSupplyWhenDisabled() {
        UUID supplyUuid = UUID.randomUUID();
        SupplyId supplyId = SupplyId.of(supplyUuid);
        SupplyEntity supplyEntity = new SupplyEntity();
        supplyEntity.setId(supplyUuid);
        supplyEntity.setEnabled(false);
        SupplyEntity enabledEntity = new SupplyEntity();
        enabledEntity.setId(supplyUuid);
        enabledEntity.setEnabled(true);
        when(repository.findById(supplyUuid)).thenReturn(Optional.of(supplyEntity), Optional.of(enabledEntity));
        Supply mappedSupply = mock(Supply.class);
        when(mapper.map(enabledEntity)).thenReturn(mappedSupply);

        Supply result = enableSupplyRepositoryDatabase.enable(supplyId);

        assertEquals(mappedSupply, result);
        verify(repository).updateEnabled(supplyUuid, true);
        verify(repository, never()).save(any(SupplyEntity.class));
        verify(mapper).map(enabledEntity);
    }

    @Test
    void shouldReturnMappedSupplyWhenAlreadyEnabled() {
        UUID supplyUuid = UUID.randomUUID();
        SupplyId supplyId = SupplyId.of(supplyUuid);
        SupplyEntity supplyEntity = new SupplyEntity();
        supplyEntity.setId(supplyUuid);
        supplyEntity.setEnabled(true);
        when(repository.findById(supplyUuid)).thenReturn(Optional.of(supplyEntity));
        Supply mappedSupply = mock(Supply.class);
        when(mapper.map(supplyEntity)).thenReturn(mappedSupply);

        Supply result = enableSupplyRepositoryDatabase.enable(supplyId);

        assertNotNull(result);
        assertEquals(mappedSupply, result);
        assertTrue(supplyEntity.getEnabled());
        verify(repository).findById(supplyUuid);
        verify(mapper).map(supplyEntity);
        verify(repository, never()).save(supplyEntity);
    }

    @Test
    void shouldThrowSupplyNotFoundExceptionWhenSupplyDoesNotExist() {
        UUID supplyUuid = UUID.randomUUID();
        SupplyId supplyId = SupplyId.of(supplyUuid);
        when(repository.findById(supplyUuid)).thenReturn(Optional.empty());

        assertThrows(SupplyNotFoundException.class, () -> enableSupplyRepositoryDatabase.enable(supplyId));

        verify(repository).findById(supplyUuid);
        verifyNoInteractions(mapper);
    }
}