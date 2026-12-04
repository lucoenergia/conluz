package org.lucoenergia.conluz.domain.admin.user.token;

import org.lucoenergia.conluz.domain.shared.UserId;

import java.time.Instant;

public interface DeleteOneTimeTokenRepository {

    /**
     * Deletes every token that expired, was used or was revoked before {@code cutoff}.
     *
     * @return the number of tokens deleted
     */
    int deleteFinishedBefore(Instant cutoff);

    /**
     * Deletes every token issued to the account, whatever its purpose and state. Lock the account's user row first,
     * and the membership or invitation rows the flow takes, so the token rows come last.
     *
     * @return the number of tokens deleted
     */
    int deleteAllOfUser(UserId userId);
}
