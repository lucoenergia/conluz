package org.lucoenergia.conluz.infrastructure.production.sharingagreement.update;

import org.lucoenergia.conluz.domain.admin.user.audit.AuditIdentity;
import org.lucoenergia.conluz.domain.admin.user.audit.GetAuditIdentityRepository;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreementNotFoundException;
import org.lucoenergia.conluz.domain.production.sharingagreement.sharingagreementfile.GetSharingAgreementFileSummaryRepository;
import org.lucoenergia.conluz.domain.production.sharingagreement.update.UpdateSharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.update.UpdateSharingAgreementRepository;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.production.sharingagreement.SharingAgreementEntity;
import org.lucoenergia.conluz.infrastructure.production.sharingagreement.SharingAgreementEntityMapper;
import org.lucoenergia.conluz.infrastructure.production.sharingagreement.SharingAgreementRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

@Transactional
@Repository
public class UpdateSharingAgreementRepositoryDatabase implements UpdateSharingAgreementRepository {

    private final SharingAgreementRepository sharingAgreementRepository;
    private final GetSharingAgreementFileSummaryRepository fileSummaryRepository;
    private final SharingAgreementEntityMapper mapper;
    private final GetAuditIdentityRepository getAuditIdentityRepository;
    private final Clock clock;

    public UpdateSharingAgreementRepositoryDatabase(SharingAgreementRepository sharingAgreementRepository,
                                                     GetSharingAgreementFileSummaryRepository fileSummaryRepository,
                                                     SharingAgreementEntityMapper mapper,
                                                     GetAuditIdentityRepository getAuditIdentityRepository,
                                                     Clock clock) {
        this.sharingAgreementRepository = sharingAgreementRepository;
        this.fileSummaryRepository = fileSummaryRepository;
        this.mapper = mapper;
        this.getAuditIdentityRepository = getAuditIdentityRepository;
        this.clock = clock;
    }

    @Override
    public SharingAgreement update(UUID plantId, UUID sharingAgreementId, UpdateSharingAgreement update) {
        SharingAgreementEntity entity = sharingAgreementRepository.findById(sharingAgreementId)
                .orElseThrow(() -> new SharingAgreementNotFoundException(sharingAgreementId));
        if (!plantId.equals(entity.getPlant().getId())) {
            throw new SharingAgreementNotFoundException(sharingAgreementId);
        }

        entity.setName(update.getName());
        entity.setNotes(update.getNotes());
        entity.setNominalPowerKW(update.getNominalPowerKW());
        entity.setDistributorFileSentOn(update.getDistributorFileSentOn());
        entity.setUpdatedAt(clock.instant());
        entity.setUpdatedBy(update.getUpdatedBy());
        AuditIdentity updatedBy = getAuditIdentityRepository.find(
                update.getUpdatedBy() != null ? UserId.of(update.getUpdatedBy()) : null);
        entity.setUpdatedByFullName(updatedBy.fullName());
        entity.setUpdatedByPersonalId(updatedBy.personalId());

        SharingAgreement agreement = mapper.map(sharingAgreementRepository.save(entity));
        return agreement.withFile(fileSummaryRepository.findLatestBySharingAgreementId(agreement.getId()).orElse(null));
    }
}
