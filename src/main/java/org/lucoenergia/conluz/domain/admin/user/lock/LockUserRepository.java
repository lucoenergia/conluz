package org.lucoenergia.conluz.domain.admin.user.lock;

import org.lucoenergia.conluz.domain.shared.UserId;

/**
 * Locks a user row for the rest of the caller's transaction, so that flows writing the same user run one after
 * another. It must be called inside a transaction: outside one, the lock would be released at once.
 *
 * <p>Lock the user row before that user's membership rows and one-time token rows: user row, then membership row,
 * then token rows. See {@link org.lucoenergia.conluz.domain.admin.user.token.ConsumeOneTimeTokenService} for the
 * order.</p>
 */
public interface LockUserRepository {

    /**
     * @return {@code true} if the user exists and is now locked, {@code false} if there is no such user
     */
    boolean lock(UserId userId);

    /**
     * Locks the user row as a row another row is about to reference, until the end of the caller's transaction:
     * {@code FOR KEY SHARE}, the lock the foreign-key check itself takes. It waits for a deletion of the account in
     * progress and blocks one until the caller's transaction ends, and conflicts with no other lock on the row. Taken
     * at the user's place in the lock order, before the rows the caller writes.
     *
     * @return {@code true} if the user exists and is now locked, {@code false} if there is no such user
     */
    boolean lockAsReferenced(UserId userId);
}
