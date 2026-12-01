package org.lucoenergia.conluz.infrastructure.admin.supply.disable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException;
import org.lucoenergia.conluz.domain.admin.supply.disable.DisableSupplyRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyEntity;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyEntityMapper;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyRepository;
import org.mockito.Mockito;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DisableSupplyRepositoryDatabaseTest {

    private final SupplyRepository supplyRepository = Mockito.mock(SupplyRepository.class);
    private final SupplyEntityMapper supplyEntityMapper = Mockito.mock(SupplyEntityMapper.class);

    private final DisableSupplyRepository repositoryDatabase = new DisableSupplyRepositoryDatabase(supplyRepository, supplyEntityMapper);

    @Test
    @DisplayName("SUP-017 the status is written with an update of the column alone, never with a save of the entity")
    void shouldWriteTheStatusAlone() {
        UUID uuid = UUID.randomUUID();
        SupplyEntity stored = new SupplyEntity();
        stored.setId(uuid);
        stored.setEnabled(false);
        when(supplyRepository.updateEnabled(uuid, false)).thenReturn(1);
        when(supplyRepository.findById(uuid)).thenReturn(Optional.of(stored));
        Supply mapped = mock(Supply.class);
        when(supplyEntityMapper.map(stored)).thenReturn(mapped);

        Supply result = repositoryDatabase.disable(SupplyId.of(uuid));

        assertEquals(mapped, result);
        verify(supplyRepository).updateEnabled(uuid, false);
        verify(supplyRepository, never()).save(any(SupplyEntity.class));
    }

    @Test
    @DisplayName("SUP-013 the repository writes the status whatever the stored one: refusing a change to the status "
            + "the supply already has is the service's rule")
    void shouldWriteTheStatusWithoutCheckingTheStoredOne() {
        UUID uuid = UUID.randomUUID();
        SupplyEntity stored = new SupplyEntity();
        stored.setId(uuid);
        stored.setEnabled(false);
        when(supplyRepository.updateEnabled(uuid, false)).thenReturn(1);
        when(supplyRepository.findById(uuid)).thenReturn(Optional.of(stored));
        when(supplyEntityMapper.map(stored)).thenReturn(mock(Supply.class));

        repositoryDatabase.disable(SupplyId.of(uuid));

        verify(supplyRepository).updateEnabled(uuid, false);
    }

    @Test
    void shouldThrowExceptionWhenSupplyNotFound() {
        UUID uuid = UUID.randomUUID();
        when(supplyRepository.updateEnabled(uuid, false)).thenReturn(0);

        assertThrows(SupplyNotFoundException.class, () -> repositoryDatabase.disable(SupplyId.of(uuid)));

        verify(supplyRepository, never()).findById(uuid);
        verifyNoInteractions(supplyEntityMapper);
    }
}
