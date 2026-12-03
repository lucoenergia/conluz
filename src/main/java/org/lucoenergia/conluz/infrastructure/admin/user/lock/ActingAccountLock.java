package org.lucoenergia.conluz.infrastructure.admin.user.lock;

import org.lucoenergia.conluz.domain.admin.user.auth.TokenRejectionReason;
import org.lucoenergia.conluz.domain.admin.user.lock.LockUserRepository;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.shared.security.auth.InvalidTokenException;
import org.springframework.stereotype.Component;

/**
 * Locks the account of the person making the request before an audit attribution names them (ACC-023). The account
 * can be deleted while the request runs, with its last membership (MEM-040): the lock waits for such a deletion and
 * blocks one until the request's transaction ends, so the attribution's reference and its copy name an account that
 * exists when they are written, and a later deletion empties the reference and keeps the copy.
 *
 * <p>Taken at the user's place in the lock order (ADR-0003 §11): after the community row, before any membership,
 * token, plant, supply, agreement or child row the request writes.</p>
 */
@Component
public class ActingAccountLock {

    private final LockUserRepository lockUserRepository;

    public ActingAccountLock(LockUserRepository lockUserRepository) {
        this.lockUserRepository = lockUserRepository;
    }

    /**
     * @throws InvalidTokenException if the account no longer exists: the request is answered as any later request
     *         with the same token is, and nothing is written
     */
    public void lock(UserId actor) {
        if (!lockUserRepository.lockAsReferenced(actor)) {
            throw new InvalidTokenException(TokenRejectionReason.USER_NOT_FOUND, actor.getId());
        }
    }
}
