package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.lucoenergia.conluz.domain.admin.supply.status.GetSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusChange;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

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

    @Override
    public Map<UUID, LocalDate> findCurrentEffectiveDates(Collection<SupplyId> supplyIds) {
        if (supplyIds.isEmpty()) {
            return Map.of();
        }
        Set<UUID> ids = supplyIds.stream().map(SupplyId::getId).collect(Collectors.toSet());
        return repository.findCurrentEffectiveDatesBySupplyIdIn(ids).stream()
                .collect(Collectors.toMap(row -> (UUID) row[0], row -> toLocalDate(row[1])));
    }

    private static LocalDate toLocalDate(Object date) {
        return date instanceof java.sql.Date sqlDate ? sqlDate.toLocalDate() : (LocalDate) date;
    }
}
