package org.lucoenergia.conluz.infrastructure.production.sharingagreement.create;

import org.lucoenergia.conluz.domain.admin.user.audit.AuditIdentity;
import org.lucoenergia.conluz.domain.admin.user.audit.GetAuditIdentityRepository;
import org.lucoenergia.conluz.domain.production.plant.PlantNotFoundException;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.create.CreateSharingAgreementRepository;
import org.lucoenergia.conluz.domain.shared.PlantId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.production.plant.PlantEntity;
import org.lucoenergia.conluz.infrastructure.production.plant.PlantRepository;
import org.lucoenergia.conluz.infrastructure.production.sharingagreement.SharingAgreementEntity;
import org.lucoenergia.conluz.infrastructure.production.sharingagreement.SharingAgreementEntityMapper;
import org.lucoenergia.conluz.infrastructure.production.sharingagreement.SharingAgreementRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Transactional
@Repository
public class CreateSharingAgreementRepositoryDatabase implements CreateSharingAgreementRepository {

    private final SharingAgreementRepository sharingAgreementRepository;
    private final PlantRepository plantRepository;
    private final SharingAgreementEntityMapper mapper;
    private final GetAuditIdentityRepository getAuditIdentityRepository;

    public CreateSharingAgreementRepositoryDatabase(SharingAgreementRepository sharingAgreementRepository,
                                                     PlantRepository plantRepository,
                                                     SharingAgreementEntityMapper mapper,
                                                     GetAuditIdentityRepository getAuditIdentityRepository) {
        this.sharingAgreementRepository = sharingAgreementRepository;
        this.plantRepository = plantRepository;
        this.mapper = mapper;
        this.getAuditIdentityRepository = getAuditIdentityRepository;
    }

    @Override
    public SharingAgreement create(SharingAgreement agreement) {
        PlantEntity plantEntity = plantRepository.findById(agreement.getPlantId())
                .orElseThrow(() -> new PlantNotFoundException(PlantId.of(agreement.getPlantId())));

        SharingAgreementEntity entity = new SharingAgreementEntity();
        entity.setId(agreement.getId());
        entity.setPlant(plantEntity);
        entity.setName(agreement.getName());
        entity.setNotes(agreement.getNotes());
        entity.setStatus(agreement.getStatus());
        entity.setNominalPowerKW(agreement.getNominalPowerKW());
        entity.setCreatedAt(agreement.getCreatedAt());
        entity.setCreatedBy(agreement.getCreatedBy());
        AuditIdentity createdBy = getAuditIdentityRepository.find(
                agreement.getCreatedBy() != null ? UserId.of(agreement.getCreatedBy()) : null);
        entity.setCreatedByFullName(createdBy.fullName());
        entity.setCreatedByPersonalId(createdBy.personalId());
        entity.setDistributorFileSentOn(agreement.getDistributorFileSentOn());

        // No file lookup here: a freshly created agreement cannot yet have an uploaded file --
        // upload is a separate, later call that requires the agreement to already exist -- so
        // `file` is correctly left null (the default from SharingAgreementEntityMapper.map()).
        return mapper.map(sharingAgreementRepository.save(entity));
    }
}
