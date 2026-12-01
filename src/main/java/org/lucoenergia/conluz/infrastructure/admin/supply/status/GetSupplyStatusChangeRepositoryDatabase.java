package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.lucoenergia.conluz.domain.admin.supply.status.GetSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusChange;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusHistory;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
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

    @Override
    public Map<SupplyId, SupplyStatusHistory> findHistories(Collection<SupplyId> supplyIds) {
        if (supplyIds.isEmpty()) {
            return Map.of();
        }
        Set<UUID> ids = supplyIds.stream().map(SupplyId::getId).collect(Collectors.toSet());
        Map<UUID, Boolean> enabledById = new LinkedHashMap<>();
        Map<UUID, List<SupplyStatusChange>> changesById = new LinkedHashMap<>();
        for (Object[] row : repository.findHistoriesBySupplyIdIn(ids)) {
            UUID supplyId = (UUID) row[0];
            // A null status counts as disabled, as the status actions read it (SUP-013)
            enabledById.put(supplyId, Boolean.TRUE.equals(row[1]));
            List<SupplyStatusChange> changes = changesById.computeIfAbsent(supplyId, id -> new ArrayList<>());
            if (row[2] != null) {
                changes.add(new SupplyStatusChange.Builder()
                        .withId((UUID) row[2])
                        .withSupplyId(SupplyId.of(supplyId))
                        .withEnabled((Boolean) row[3])
                        .withEffectiveDate(toLocalDate(row[4]))
                        .withChangedBy(row[5] != null ? UserId.of((UUID) row[5]) : null)
                        .withChangedAt(toInstant(row[6]))
                        .build());
            }
        }
        Map<SupplyId, SupplyStatusHistory> histories = new LinkedHashMap<>();
        enabledById.forEach((id, enabled) -> histories.put(SupplyId.of(id),
                new SupplyStatusHistory(SupplyId.of(id), enabled, changesById.get(id))));
        return histories;
    }

    private static Instant toInstant(Object timestamp) {
        if (timestamp instanceof OffsetDateTime offsetDateTime) {
            return offsetDateTime.toInstant();
        }
        return timestamp instanceof Timestamp sqlTimestamp ? sqlTimestamp.toInstant() : (Instant) timestamp;
    }

    private static LocalDate toLocalDate(Object date) {
        return date instanceof java.sql.Date sqlDate ? sqlDate.toLocalDate() : (LocalDate) date;
    }
}
