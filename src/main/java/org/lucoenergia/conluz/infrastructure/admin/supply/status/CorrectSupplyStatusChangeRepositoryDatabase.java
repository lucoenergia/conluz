package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.lucoenergia.conluz.domain.admin.supply.status.CorrectSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusChange;
import org.lucoenergia.conluz.domain.admin.user.audit.AuditIdentity;
import org.lucoenergia.conluz.domain.admin.user.audit.GetAuditIdentityRepository;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Repository
@Transactional
public class CorrectSupplyStatusChangeRepositoryDatabase implements CorrectSupplyStatusChangeRepository {

    private final SupplyStatusChangeJpaRepository changeRepository;
    private final SupplyStatusChangeCorrectionJpaRepository correctionRepository;
    private final GetAuditIdentityRepository getAuditIdentityRepository;

    public CorrectSupplyStatusChangeRepositoryDatabase(SupplyStatusChangeJpaRepository changeRepository,
                                                       SupplyStatusChangeCorrectionJpaRepository correctionRepository,
                                                       GetAuditIdentityRepository getAuditIdentityRepository) {
        this.changeRepository = changeRepository;
        this.correctionRepository = correctionRepository;
        this.getAuditIdentityRepository = getAuditIdentityRepository;
    }

    @Override
    public void correct(SupplyStatusChange change, LocalDate newEffectiveDate, UserId correctedBy,
                        Instant correctedAt) {
        changeRepository.updateEffectiveDate(change.getId(), newEffectiveDate);

        SupplyStatusChangeCorrectionEntity correction = new SupplyStatusChangeCorrectionEntity();
        correction.setId(UUID.randomUUID());
        correction.setStatusChangeId(change.getId());
        correction.setPreviousEffectiveDate(change.getEffectiveDate());
        correction.setNewEffectiveDate(newEffectiveDate);
        correction.setCorrectedBy(correctedBy.getId());
        AuditIdentity corrector = getAuditIdentityRepository.find(correctedBy);
        correction.setCorrectedByFullName(corrector.fullName());
        correction.setCorrectedByPersonalId(corrector.personalId());
        correction.setCorrectedAt(correctedAt);
        correctionRepository.saveAndFlush(correction);
    }
}
