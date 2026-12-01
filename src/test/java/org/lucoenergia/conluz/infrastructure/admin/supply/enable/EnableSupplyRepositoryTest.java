package org.lucoenergia.conluz.infrastructure.admin.supply.enable;

import org.junit.jupiter.api.DisplayName;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class EnableSupplyRepositoryTest {

    private final SupplyRepository repository = Mockito.mock(SupplyRepository.class);
    private final SupplyEntityMapper mapper = Mockito.mock(SupplyEntityMapper.class);

    private final EnableSupplyRepository enableSupplyRepositoryDatabase = new EnableSupplyRepositoryDatabase(repository, mapper);

    @Test
    @DisplayName("SUP-017 the status is written with an update of the column alone, never with a save of the entity")
    void shouldWriteTheStatusAlone() {
        UUID uuid = UUID.randomUUID();
        SupplyEntity stored = new SupplyEntity();
        stored.setId(uuid);
        stored.setEnabled(true);
        when(repository.updateEnabled(uuid, true)).thenReturn(1);
        when(repository.findById(uuid)).thenReturn(Optional.of(stored));
        Supply mapped = mock(Supply.class);
        when(mapper.map(stored)).thenReturn(mapped);

        Supply result = enableSupplyRepositoryDatabase.enable(SupplyId.of(uuid));

        assertEquals(mapped, result);
        verify(repository).updateEnabled(uuid, true);
        verify(repository, never()).save(any(SupplyEntity.class));
    }

    @Test
    @DisplayName("SUP-013 the repository writes the status whatever the stored one: refusing a change to the status "
            + "the supply already has is the service's rule")
    void shouldWriteTheStatusWithoutCheckingTheStoredOne() {
        UUID uuid = UUID.randomUUID();
        SupplyEntity stored = new SupplyEntity();
        stored.setId(uuid);
        stored.setEnabled(true);
        when(repository.updateEnabled(uuid, true)).thenReturn(1);
        when(repository.findById(uuid)).thenReturn(Optional.of(stored));
        when(mapper.map(stored)).thenReturn(mock(Supply.class));

        enableSupplyRepositoryDatabase.enable(SupplyId.of(uuid));

        verify(repository).updateEnabled(uuid, true);
    }

    @Test
    void shouldThrowExceptionWhenSupplyNotFound() {
        UUID uuid = UUID.randomUUID();
        when(repository.updateEnabled(uuid, true)).thenReturn(0);

        assertThrows(SupplyNotFoundException.class, () -> enableSupplyRepositoryDatabase.enable(SupplyId.of(uuid)));

        verify(repository, never()).findById(uuid);
        verifyNoInteractions(mapper);
    }
}
