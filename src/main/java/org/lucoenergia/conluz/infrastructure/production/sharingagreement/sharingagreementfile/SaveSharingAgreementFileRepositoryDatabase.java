package org.lucoenergia.conluz.infrastructure.production.sharingagreement.sharingagreementfile;

import org.lucoenergia.conluz.domain.admin.user.audit.AuditIdentity;
import org.lucoenergia.conluz.domain.admin.user.audit.GetAuditIdentityRepository;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreementNotFoundException;
import org.lucoenergia.conluz.domain.production.sharingagreement.sharingagreementfile.SaveSharingAgreementFileRepository;
import org.lucoenergia.conluz.domain.production.sharingagreement.sharingagreementfile.SharingAgreementFile;
import org.lucoenergia.conluz.domain.production.sharingagreement.sharingagreementfile.SharingAgreementPlantMismatchException;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.production.sharingagreement.SharingAgreementEntity;
import org.lucoenergia.conluz.infrastructure.production.sharingagreement.SharingAgreementRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Transactional
@Repository
public class SaveSharingAgreementFileRepositoryDatabase implements SaveSharingAgreementFileRepository {

    private final SharingAgreementFileRepository sharingAgreementFileRepository;
    private final SharingAgreementRepository sharingAgreementRepository;
    private final SharingAgreementFileEntityMapper mapper;
    private final GetAuditIdentityRepository getAuditIdentityRepository;

    public SaveSharingAgreementFileRepositoryDatabase(SharingAgreementFileRepository sharingAgreementFileRepository,
                                                       SharingAgreementRepository sharingAgreementRepository,
                                                       SharingAgreementFileEntityMapper mapper,
                                                       GetAuditIdentityRepository getAuditIdentityRepository) {
        this.sharingAgreementFileRepository = sharingAgreementFileRepository;
        this.sharingAgreementRepository = sharingAgreementRepository;
        this.mapper = mapper;
        this.getAuditIdentityRepository = getAuditIdentityRepository;
    }

    @Override
    public SharingAgreementFile save(SharingAgreementFile file, UUID plantId) {
        SharingAgreementEntity sharingAgreementEntity = sharingAgreementRepository.findById(file.getSharingAgreementId())
                .orElseThrow(() -> new SharingAgreementNotFoundException(file.getSharingAgreementId()));
        if (!sharingAgreementEntity.getPlant().getId().equals(plantId)) {
            throw new SharingAgreementPlantMismatchException(file.getSharingAgreementId(), plantId);
        }

        SharingAgreementFileEntity entity = new SharingAgreementFileEntity();
        entity.setId(file.getId());
        entity.setSharingAgreement(sharingAgreementEntity);
        entity.setFilename(file.getFilename());
        entity.setContent(file.getContent());
        entity.setContentHash(file.getContentHash());
        entity.setUploadedAt(file.getUploadedAt());
        entity.setUploadedBy(file.getUploadedBy());
        AuditIdentity uploadedBy = getAuditIdentityRepository.find(UserId.of(file.getUploadedBy()));
        entity.setUploadedByFullName(uploadedBy.fullName());
        entity.setUploadedByPersonalId(uploadedBy.personalId());

        return mapper.map(sharingAgreementFileRepository.save(entity));
    }
}
