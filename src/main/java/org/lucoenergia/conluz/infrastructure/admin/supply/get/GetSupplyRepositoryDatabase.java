package org.lucoenergia.conluz.infrastructure.admin.supply.get;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplySeriesKeys;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplySeriesKeysInUse;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.shared.SupplyCode;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.pagination.PagedRequest;
import org.lucoenergia.conluz.domain.shared.pagination.PagedResult;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyEntity;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyEntityMapper;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyRepository;
import org.lucoenergia.conluz.infrastructure.shared.pagination.PaginationRequestMapper;
import org.lucoenergia.conluz.infrastructure.shared.pagination.PaginationResultMapper;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Transactional(readOnly = true)
@Repository
public class GetSupplyRepositoryDatabase implements GetSupplyRepository {

    private final SupplyRepository supplyRepository;
    private final SupplyEntityMapper supplyEntityMapper;
    private final PaginationRequestMapper paginationRequestMapper;
    private final PaginationResultMapper<SupplyEntity, Supply> paginationResultMapper;

    public GetSupplyRepositoryDatabase(SupplyRepository supplyRepository, SupplyEntityMapper supplyEntityMapper,
                                       PaginationRequestMapper paginationRequestMapper,
                                       PaginationResultMapper<SupplyEntity, Supply> paginationResultMapper) {
        this.supplyRepository = supplyRepository;
        this.supplyEntityMapper = supplyEntityMapper;
        this.paginationRequestMapper = paginationRequestMapper;
        this.paginationResultMapper = paginationResultMapper;
    }

    @Override
    public long count() {
        return supplyRepository.count();
    }

    @Override
    public Optional<Supply> findById(SupplyId id) {
        Optional<SupplyEntity> supplyEntity = supplyRepository.findById(id.getId());
        if (supplyEntity.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(supplyEntityMapper.map(supplyEntity.get()));
    }

    @Override
    public Set<UUID> findCommunityIdsByUpperCaseCodes(List<String> codes) {
        return supplyRepository.findCommunityIdsByUpperCaseCodeIn(codes);
    }

    @Override
    public Set<UUID> findCommunityIdsByUpperCaseCodes(List<String> codes, SupplyId excluded) {
        return supplyRepository.findCommunityIdsByUpperCaseCodeInExcluding(codes, excluded.getId());
    }

    @Override
    public SupplySeriesKeysInUse findSeriesKeysInUse(SupplySeriesKeys keys) {
        String root = keys.cupsRoot();
        String pattern = likeLiteral(root) + (keys.hasCupsForms() ? "__" : "");
        boolean cups = false;
        boolean prefix = false;
        for (Object[] match : supplyRepository.findCodeAndPrefixMatches(root, pattern, keys.prefix())) {
            cups |= Boolean.TRUE.equals(match[0]);
            prefix |= Boolean.TRUE.equals(match[1]);
        }
        return new SupplySeriesKeysInUse(cups, prefix);
    }

    private static String likeLiteral(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    @Override
    public Optional<Supply> findByCode(SupplyCode code) {
        Optional<SupplyEntity> supplyEntity = supplyRepository.findByCode(code.getCode());
        if (supplyEntity.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(supplyEntityMapper.map(supplyEntity.get()));
    }

    @Override
    public PagedResult<Supply> findAll(PagedRequest pagedRequest) {
        Page<SupplyEntity> result = supplyRepository.findAllWithAssociations(paginationRequestMapper.mapRequest(pagedRequest));
        return paginationResultMapper.mapResult(result, supplyEntityMapper.mapList(result.toList()));
    }

    @Override
    public List<Supply> findAll() {
        long total = count();
        PagedResult<Supply> allSupplies = findAll(PagedRequest.of(0, Long.valueOf(total > 0 ? total : 1).intValue()));

        return allSupplies.getItems();
    }

    @Override
    public PagedResult<Supply> findByCommunity(PagedRequest pagedRequest, UUID communityId) {
        Page<SupplyEntity> result = supplyRepository.findByCommunityIdWithAssociations(communityId,
                paginationRequestMapper.mapRequest(pagedRequest));
        return paginationResultMapper.mapResult(result, supplyEntityMapper.mapList(result.toList()));
    }

    @Override
    public PagedResult<Supply> findByOwnerAndCommunity(PagedRequest pagedRequest, UserId ownerId, UUID communityId) {
        Page<SupplyEntity> result = supplyRepository.findByUserIdAndCommunityIdWithAssociations(ownerId.getId(),
                communityId, paginationRequestMapper.mapRequest(pagedRequest));
        return paginationResultMapper.mapResult(result, supplyEntityMapper.mapList(result.toList()));
    }

    @Override
    public List<Supply> findAllByOwnerAndCommunityId(UserId ownerId, UUID communityId) {
        return supplyEntityMapper.mapList(
                supplyRepository.findByUserIdAndCommunityIdWithAssociations(ownerId.getId(), communityId));
    }

    @Override
    public List<Supply> findByUserId(UserId userId) {
        List<SupplyEntity> supplyEntities = supplyRepository.findByUserIdWithAssociations(userId.getId());
        return supplyEntityMapper.mapList(supplyEntities);
    }

    @Override
    public List<Supply> findByUserIdAndCommunityIds(UserId userId, Set<UUID> communityIds) {
        if (communityIds.isEmpty()) {
            return List.of();
        }
        return supplyEntityMapper.mapList(
                supplyRepository.findByUserIdAndCommunityIdInWithAssociations(userId.getId(), communityIds));
    }

    @Override
    public List<Supply> findAllByCommunityId(UUID communityId) {
        return supplyEntityMapper.mapList(supplyRepository.findByCommunityIdWithAssociations(communityId));
    }

    @Override
    public List<Supply> findAllByIds(Set<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return supplyEntityMapper.mapList(supplyRepository.findByIdInWithAssociations(ids));
    }

    @Override
    public boolean existsByOwner(UserId ownerId) {
        return supplyRepository.existsByUserId(ownerId.getId());
    }

    @Override
    public boolean existsByOwnerAndCommunity(UserId ownerId, UUID communityId) {
        return supplyRepository.existsOwnedInCommunity(ownerId.getId(), communityId);
    }

    @Override
    public Set<UserId> findOwnersInCommunity(UUID communityId) {
        return supplyRepository.findOwnerIdsInCommunity(communityId).stream()
                .map(UserId::of)
                .collect(Collectors.toSet());
    }
}
