package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.lucoenergia.conluz.domain.admin.supply.status.CreateSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusChange;
import org.lucoenergia.conluz.domain.admin.user.audit.AuditIdentity;
import org.lucoenergia.conluz.domain.admin.user.audit.GetAuditIdentityRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class CreateSupplyStatusChangeRepositoryDatabase implements CreateSupplyStatusChangeRepository {

    private final SupplyStatusChangeJpaRepository repository;
    private final SupplyStatusChangeEntityMapper mapper;
    private final GetAuditIdentityRepository getAuditIdentityRepository;

    public CreateSupplyStatusChangeRepositoryDatabase(SupplyStatusChangeJpaRepository repository,
                                                      SupplyStatusChangeEntityMapper mapper,
                                                      GetAuditIdentityRepository getAuditIdentityRepository) {
        this.repository = repository;
        this.mapper = mapper;
        this.getAuditIdentityRepository = getAuditIdentityRepository;
    }

    /**
     * Flushed here, so the change reaches the database inside the status action's lock, and the database assigns its
     * recorded sequence in the order the changes of the supply are recorded.
     */
    @Override
    public SupplyStatusChange create(SupplyStatusChange change) {
        SupplyStatusChangeEntity entity = mapper.map(change);
        AuditIdentity changedBy = getAuditIdentityRepository.find(change.getChangedBy().orElse(null));
        entity.setChangedByFullName(changedBy.fullName());
        entity.setChangedByPersonalId(changedBy.personalId());
        return mapper.map(repository.saveAndFlush(entity));
    }
}
