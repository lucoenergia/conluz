package org.lucoenergia.conluz.domain.admin.user.deregister;

import org.lucoenergia.conluz.domain.shared.UserId;

import java.time.Instant;

/**
 * Removes what lets an account log in and be reached by the platform (ACC-025).
 */
public interface ClearCredentialsRepository {

    /**
     * Clears the password and the account email, clears the "must change password" flag, and records
     * {@code clearedAt} as the instant the password changed, so every token issued before it stops working. No other
     * column is written.
     *
     * @throws org.lucoenergia.conluz.domain.admin.user.UserNotFoundException if there is no such account
     */
    void clear(UserId userId, Instant clearedAt);
}
