package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.lucoenergia.conluz.domain.admin.supply.status.GetSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusChange;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Repository
@Transactional(readOnly = true)
public class GetSupplyStatusChangeRepositoryDatabase implements GetSupplyStatusChangeRepository {

    private final SupplyStatusChangeJpaRepository repository;
    private final SupplyStatusChangeEntityMapper mapper;

    public GetSupplyStatusChangeRepositoryDatabase(SupplyStatusChangeJpaRepository repository,
                                                   SupplyStatusChangeEntityMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    @Override
    public List<SupplyStatusChange> findLatest(SupplyId supplyId, int count) {
        return repository.findLatestBySupplyId(supplyId.getId(), PageRequest.of(0, count)).stream()
                .map(mapper::map)
                .toList();
    }
}
