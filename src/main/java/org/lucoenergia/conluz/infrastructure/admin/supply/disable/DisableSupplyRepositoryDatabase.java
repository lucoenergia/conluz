package org.lucoenergia.conluz.infrastructure.admin.supply.disable;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException;
import org.lucoenergia.conluz.domain.admin.supply.disable.DisableSupplyRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyEntityMapper;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Transactional
@Repository
public class DisableSupplyRepositoryDatabase implements DisableSupplyRepository {

    private final SupplyRepository repository;
    private final SupplyEntityMapper mapper;

    public DisableSupplyRepositoryDatabase(SupplyRepository repository, SupplyEntityMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    @Override
    public Supply disable(SupplyId id) {
        if (repository.updateEnabled(id.getId(), false) == 0) {
            throw new SupplyNotFoundException(id);
        }
        return repository.findById(id.getId()).map(mapper::map).orElseThrow(() -> new SupplyNotFoundException(id));
    }
}
