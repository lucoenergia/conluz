package org.lucoenergia.conluz.infrastructure.admin.user.platformadmin.invitation;

import org.lucoenergia.conluz.domain.admin.user.platformadmin.invitation.DeletePlatformAdminInvitationRepository;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class DeletePlatformAdminInvitationRepositoryDatabase implements DeletePlatformAdminInvitationRepository {

    private final PlatformAdminInvitationJpaRepository jpaRepository;

    public DeletePlatformAdminInvitationRepositoryDatabase(PlatformAdminInvitationJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public boolean deletePending(UserId userId) {
        return jpaRepository.deletePendingOfUser(userId.getId()) > 0;
    }
}
