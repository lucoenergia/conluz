package org.lucoenergia.conluz.infrastructure.admin.community.membership;

import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMembership;
import org.lucoenergia.conluz.domain.admin.community.CommunityNotFoundException;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.membership.GetMembershipsRepository;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.community.CommunityEntity;
import org.lucoenergia.conluz.infrastructure.admin.community.CommunityEntityMapper;
import org.lucoenergia.conluz.infrastructure.admin.community.CommunityJpaRepository;
import org.lucoenergia.conluz.infrastructure.admin.community.CommunityMembershipEntity;
import org.lucoenergia.conluz.infrastructure.admin.community.CommunityMembershipJpaRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Transactional(readOnly = true)
@Repository
public class GetMembershipsRepositoryDatabase implements GetMembershipsRepository {

    private final CommunityMembershipJpaRepository membershipJpaRepository;
    private final CommunityJpaRepository communityJpaRepository;
    private final CommunityEntityMapper communityEntityMapper;

    public GetMembershipsRepositoryDatabase(CommunityMembershipJpaRepository membershipJpaRepository,
                                            CommunityJpaRepository communityJpaRepository,
                                            CommunityEntityMapper communityEntityMapper) {
        this.membershipJpaRepository = membershipJpaRepository;
        this.communityJpaRepository = communityJpaRepository;
        this.communityEntityMapper = communityEntityMapper;
    }

    @Override
    public List<CommunityMembership> findByCommunityId(UUID communityId) {
        CommunityEntity communityEntity = communityJpaRepository.findById(communityId)
                .orElseThrow(() -> new CommunityNotFoundException(communityId));
        Community community = communityEntityMapper.map(communityEntity);

        return membershipJpaRepository.findByCommunityIdWithUser(communityId).stream()
                .map(e -> toDomain(e, community))
                .toList();
    }

    @Override
    public List<CommunityMembership> findByCommunityIdAndRole(UUID communityId, CommunityRole role) {
        CommunityEntity communityEntity = communityJpaRepository.findById(communityId)
                .orElseThrow(() -> new CommunityNotFoundException(communityId));
        Community community = communityEntityMapper.map(communityEntity);

        return membershipJpaRepository.findByCommunityIdAndRoleWithUser(communityId, role).stream()
                .map(e -> toDomain(e, community))
                .toList();
    }

    @Override
    public List<CommunityMembership> findByUserId(UUID userId) {
        return membershipJpaRepository.findByUserIdWithCommunityAndUser(userId).stream()
                .map(e -> toDomain(e, e.getCommunity() != null ? communityEntityMapper.map(e.getCommunity()) : null))
                .toList();
    }

    @Override
    public boolean existsByUserId(UserId userId) {
        return membershipJpaRepository.existsByUserId(userId.getId());
    }

    @Override
    public Map<UUID, List<CommunityMembership>> findByUserIds(Collection<UUID> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Map.of();
        }
        return membershipJpaRepository.findByUserIdInWithCommunityAndUser(userIds).stream()
                .filter(e -> e.getUser() != null)
                .collect(Collectors.groupingBy(
                        e -> e.getUser().getId(),
                        Collectors.mapping(
                                e -> toDomain(e, e.getCommunity() != null ? communityEntityMapper.map(e.getCommunity()) : null),
                                Collectors.toList())));
    }

    @Override
    public List<CommunityMembership> findByUserIdsAndCommunityIds(Collection<UUID> userIds,
                                                                  Collection<UUID> communityIds) {
        if (userIds == null || userIds.isEmpty() || communityIds == null || communityIds.isEmpty()) {
            return List.of();
        }
        return membershipJpaRepository.findByUserIdInAndCommunityIdInWithCommunityAndUser(userIds, communityIds)
                .stream()
                .map(e -> toDomain(e, e.getCommunity() != null ? communityEntityMapper.map(e.getCommunity()) : null))
                .toList();
    }

    @Override
    public Optional<CommunityMembership> findByUserIdAndCommunityId(UUID userId, UUID communityId) {
        return membershipJpaRepository.findByUserIdAndCommunityId(userId, communityId)
                .map(entity -> toDomain(entity,
                        entity.getCommunity() != null ? communityEntityMapper.map(entity.getCommunity()) : null));
    }

    @Override
    public List<UserId> findFirstInvitationCandidates(UUID communityId, int limit) {
        return membershipJpaRepository.findFirstInvitationCandidateUserIds(communityId, PageRequest.of(0, limit))
                .stream()
                .map(UserId::of)
                .toList();
    }

    @Override
    public long countFirstInvitationCandidates(UUID communityId) {
        return membershipJpaRepository.countFirstInvitationCandidates(communityId);
    }

    @Override
    public List<UUID> findCommunityIdsByUserId(UUID userId) {
        return membershipJpaRepository.findCommunityIdsByUserId(userId);
    }

    @Override
    public long countActiveAdmins(UUID communityId) {
        return membershipJpaRepository.countActiveAdmins(communityId);
    }

    private CommunityMembership toDomain(CommunityMembershipEntity entity, Community community) {
        return new CommunityMembership.Builder()
                .withId(entity.getId())
                .withUser(entity.getUser() != null ? entity.getUser().getUser() : null)
                .withCommunity(community)
                .withRole(entity.getRole())
                .withEnabled(entity.isEnabled())
                .withInvestmentEur(entity.getInvestmentEur())
                .withFullName(entity.getFullName())
                .withMemberNumber(entity.getMemberNumber())
                .withContactEmail(entity.getContactEmail())
                .withAddress(entity.getAddress())
                .withPhoneNumber(entity.getPhoneNumber())
                .withAcceptedAt(entity.getAcceptedAt())
                .withInvitedBy(entity.getInvitedBy())
                .withInvitedAt(entity.getInvitedAt())
                .build();
    }
}
