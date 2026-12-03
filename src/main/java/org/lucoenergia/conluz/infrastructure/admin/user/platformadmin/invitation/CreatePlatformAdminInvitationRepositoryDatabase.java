package org.lucoenergia.conluz.infrastructure.admin.user.platformadmin.invitation;

import org.lucoenergia.conluz.domain.admin.user.audit.AuditIdentity;
import org.lucoenergia.conluz.domain.admin.user.audit.GetAuditIdentityRepository;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.invitation.CreatePlatformAdminInvitationRepository;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Repository
@Transactional
public class CreatePlatformAdminInvitationRepositoryDatabase implements CreatePlatformAdminInvitationRepository {

    private final PlatformAdminInvitationJpaRepository jpaRepository;
    private final GetAuditIdentityRepository getAuditIdentityRepository;

    public CreatePlatformAdminInvitationRepositoryDatabase(PlatformAdminInvitationJpaRepository jpaRepository,
                                                           GetAuditIdentityRepository getAuditIdentityRepository) {
        this.jpaRepository = jpaRepository;
        this.getAuditIdentityRepository = getAuditIdentityRepository;
    }

    @Override
    public void create(UUID invitationId, UserId userId, String email, String fullName, UserId invitedBy,
                       Instant invitedAt, String confirmationCodeHash) {
        PlatformAdminInvitationEntity entity = new PlatformAdminInvitationEntity(invitationId, userId.getId(), email,
                fullName, invitedBy.getId(), invitedAt, confirmationCodeHash);
        AuditIdentity inviter = getAuditIdentityRepository.find(invitedBy);
        entity.setInvitedByFullName(inviter.fullName());
        entity.setInvitedByPersonalId(inviter.personalId());
        jpaRepository.saveAndFlush(entity);
    }
}
