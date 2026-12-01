package org.lucoenergia.conluz.infrastructure.admin.supply.enable;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException;
import org.lucoenergia.conluz.domain.admin.supply.enable.EnableSupplyRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyEntityMapper;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Transactional
@Repository
public class EnableSupplyRepositoryDatabase implements EnableSupplyRepository {

    private final SupplyRepository repository;
    private final SupplyEntityMapper mapper;

    public EnableSupplyRepositoryDatabase(SupplyRepository repository, SupplyEntityMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    @Override
    public Supply enable(SupplyId id) {
        if (repository.updateEnabled(id.getId(), true) == 0) {
            throw new SupplyNotFoundException(id);
        }
        return repository.findById(id.getId()).map(mapper::map).orElseThrow(() -> new SupplyNotFoundException(id));
    }
}
