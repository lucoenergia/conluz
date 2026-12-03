package org.lucoenergia.conluz.infrastructure.admin.user.audit;

import org.lucoenergia.conluz.domain.admin.user.audit.AuditIdentity;
import org.lucoenergia.conluz.domain.admin.user.audit.GetAuditIdentityRepository;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.user.UserRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(readOnly = true)
public class GetAuditIdentityRepositoryDatabase implements GetAuditIdentityRepository {

    private final UserRepository userRepository;

    public GetAuditIdentityRepositoryDatabase(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public AuditIdentity find(UserId userId) {
        if (userId == null) {
            return AuditIdentity.NONE;
        }
        return userRepository.findAuditIdentityById(userId.getId())
                .map(view -> new AuditIdentity(view.getFullName(), view.getPersonalId()))
                .orElse(AuditIdentity.NONE);
    }
}
