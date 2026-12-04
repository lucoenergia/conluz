package org.lucoenergia.conluz.infrastructure.admin.user.deregister;

import org.lucoenergia.conluz.domain.admin.user.UserNotFoundException;
import org.lucoenergia.conluz.domain.admin.user.deregister.ClearCredentialsRepository;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.user.UserEntity;
import org.lucoenergia.conluz.infrastructure.admin.user.UserRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Repository
@Transactional
public class ClearCredentialsRepositoryDatabase implements ClearCredentialsRepository {

    private final UserRepository repository;

    public ClearCredentialsRepositoryDatabase(UserRepository repository) {
        this.repository = repository;
    }

    @Override
    public void clear(UserId userId, Instant clearedAt) {
        UserEntity user = repository.findById(userId.getId())
                .orElseThrow(() -> new UserNotFoundException(userId));

        // "No password" and "no email" are both NULL (ACC-003)
        user.setPassword(null);
        user.setEmail(null);
        user.setMustChangePassword(false);
        user.setPasswordChangedAt(clearedAt);

        repository.save(user);
    }
}
