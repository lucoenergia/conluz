package org.lucoenergia.conluz.infrastructure.admin.supply.transfer;

import org.lucoenergia.conluz.domain.admin.supply.transfer.CreateSupplyOwnershipTransferRepository;
import org.lucoenergia.conluz.domain.admin.supply.transfer.SupplyOwnershipTransfer;
import org.lucoenergia.conluz.domain.admin.user.audit.AuditIdentity;
import org.lucoenergia.conluz.domain.admin.user.audit.GetAuditIdentityRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class CreateSupplyOwnershipTransferRepositoryDatabase implements CreateSupplyOwnershipTransferRepository {

    private final SupplyOwnershipTransferJpaRepository repository;
    private final SupplyOwnershipTransferEntityMapper mapper;
    private final GetAuditIdentityRepository getAuditIdentityRepository;

    public CreateSupplyOwnershipTransferRepositoryDatabase(SupplyOwnershipTransferJpaRepository repository,
                                                           SupplyOwnershipTransferEntityMapper mapper,
                                                           GetAuditIdentityRepository getAuditIdentityRepository) {
        this.repository = repository;
        this.mapper = mapper;
        this.getAuditIdentityRepository = getAuditIdentityRepository;
    }

    @Override
    public SupplyOwnershipTransfer create(SupplyOwnershipTransfer transfer) {
        SupplyOwnershipTransferEntity entity = mapper.map(transfer);
        // Each person in the record keeps a copy of who they were (ACC-023); a supply without an owner has none
        AuditIdentity previousOwner = getAuditIdentityRepository.find(transfer.getPreviousOwnerId().orElse(null));
        entity.setPreviousUserFullName(previousOwner.fullName());
        entity.setPreviousUserPersonalId(previousOwner.personalId());
        AuditIdentity newOwner = getAuditIdentityRepository.find(transfer.getNewOwnerId());
        entity.setNewUserFullName(newOwner.fullName());
        entity.setNewUserPersonalId(newOwner.personalId());
        AuditIdentity transferredBy = getAuditIdentityRepository.find(transfer.getTransferredBy());
        entity.setTransferredByFullName(transferredBy.fullName());
        entity.setTransferredByPersonalId(transferredBy.personalId());
        return mapper.map(repository.save(entity));
    }
}
