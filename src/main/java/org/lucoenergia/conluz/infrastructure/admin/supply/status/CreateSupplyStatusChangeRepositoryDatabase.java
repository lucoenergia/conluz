package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.lucoenergia.conluz.domain.admin.supply.status.CreateSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusChange;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class CreateSupplyStatusChangeRepositoryDatabase implements CreateSupplyStatusChangeRepository {

    private final SupplyStatusChangeJpaRepository repository;
    private final SupplyStatusChangeEntityMapper mapper;

    public CreateSupplyStatusChangeRepositoryDatabase(SupplyStatusChangeJpaRepository repository,
                                                      SupplyStatusChangeEntityMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    /**
     * Flushed here, so the change reaches the database inside the status action's lock, and the database assigns its
     * recorded sequence in the order the changes of the supply are recorded.
     */
    @Override
    public SupplyStatusChange create(SupplyStatusChange change) {
        return mapper.map(repository.saveAndFlush(mapper.map(change)));
    }
}
