package org.lucoenergia.conluz.infrastructure.production.sharingagreement.create;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.domain.production.plant.PlantMother;
import org.lucoenergia.conluz.domain.production.plant.PlantNotFoundException;
import org.lucoenergia.conluz.domain.production.plant.get.GetPlantRepository;
import org.lucoenergia.conluz.domain.production.plant.lock.LockPlantRepository;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreementStatus;
import org.lucoenergia.conluz.domain.production.sharingagreement.create.CreateSharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.create.CreateSharingAgreementRepository;
import org.lucoenergia.conluz.domain.shared.PlantId;
import org.lucoenergia.conluz.infrastructure.admin.user.lock.ActingAccountLock;
import org.lucoenergia.conluz.infrastructure.production.sharingagreement.create.CreateSharingAgreementServiceImpl;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CreateSharingAgreementServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-10-19T10:00:00Z");

    @Mock
    private GetPlantRepository getPlantRepository;
    @Mock
    private LockPlantRepository lockPlantRepository;
    @Mock
    private CreateSharingAgreementRepository repository;

    private CreateSharingAgreementServiceImpl service() {
        lenient().when(lockPlantRepository.lockAsReferenced(any())).thenReturn(true);
        return new CreateSharingAgreementServiceImpl(getPlantRepository, lockPlantRepository, repository,
                Clock.fixed(NOW, ZoneOffset.UTC), mock(ActingAccountLock.class));
    }

    @Test
    void create_throwsPlantNotFound_whenPlantDoesNotExist() {
        UUID plantId = UUID.randomUUID();
        when(getPlantRepository.findById(PlantId.of(plantId))).thenReturn(Optional.empty());
        CreateSharingAgreement request = new CreateSharingAgreement.Builder()
                .withName("name")
                .withNotes("notes")
                .withNominalPowerKW(BigDecimal.TEN)
                .withCreatedBy(UUID.randomUUID())
                .build();

        assertThrows(PlantNotFoundException.class,
                () -> service().create(plantId, request));
    }

    @Test
    void plt001_create_locksThePlantBeforeReadingItAndWritingTheAgreement() {
        UUID plantId = UUID.randomUUID();
        Plant plant = PlantMother.random().withId(plantId).build();
        when(getPlantRepository.findById(PlantId.of(plantId))).thenReturn(Optional.of(plant));
        when(repository.create(any())).thenAnswer(invocation -> invocation.getArgument(0));
        CreateSharingAgreementServiceImpl service = service();

        service.create(plantId, request());

        InOrder order = inOrder(lockPlantRepository, getPlantRepository, repository);
        order.verify(lockPlantRepository).lockAsReferenced(PlantId.of(plantId));
        order.verify(getPlantRepository).findById(PlantId.of(plantId));
        order.verify(repository).create(any());
    }

    @Test
    void plt001_create_throwsPlantNotFound_whenThePlantIsDeletedBeforeTheLock() {
        UUID plantId = UUID.randomUUID();
        CreateSharingAgreementServiceImpl service = service();
        when(lockPlantRepository.lockAsReferenced(PlantId.of(plantId))).thenReturn(false);

        assertThrows(PlantNotFoundException.class, () -> service.create(plantId, request()));

        verifyNoInteractions(getPlantRepository, repository);
    }

    private static CreateSharingAgreement request() {
        return new CreateSharingAgreement.Builder()
                .withName("name")
                .withNotes("notes")
                .withNominalPowerKW(BigDecimal.TEN)
                .withCreatedBy(UUID.randomUUID())
                .build();
    }

    @Test
    void create_buildsDraftAgreementUsingSuppliedPower() {
        UUID plantId = UUID.randomUUID();
        UUID createdBy = UUID.randomUUID();
        Plant plant = PlantMother.random().withId(plantId).withPeakPowerKWp(7.25).build();
        when(getPlantRepository.findById(PlantId.of(plantId))).thenReturn(Optional.of(plant));
        when(repository.create(any())).thenAnswer(invocation -> invocation.getArgument(0));
        CreateSharingAgreement request = new CreateSharingAgreement.Builder()
                .withName("2024 winter distribution")
                .withNotes("notes")
                .withNominalPowerKW(BigDecimal.valueOf(3.5))
                .withCreatedBy(createdBy)
                .build();

        SharingAgreement result = service().create(plantId, request);

        assertEquals(plantId, result.getPlantId());
        assertEquals("2024 winter distribution", result.getName());
        assertEquals("notes", result.getNotes());
        assertEquals(SharingAgreementStatus.DRAFT, result.getStatus());
        assertEquals(0, BigDecimal.valueOf(3.5).compareTo(result.getNominalPowerKW()));
        assertEquals(createdBy, result.getCreatedBy());
        assertNotNull(result.getId());
        assertEquals(NOW, result.getCreatedAt());
    }
}
