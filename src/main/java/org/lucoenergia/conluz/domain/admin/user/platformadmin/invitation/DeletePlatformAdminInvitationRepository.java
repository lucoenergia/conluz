package org.lucoenergia.conluz.domain.admin.user.platformadmin.invitation;

import org.lucoenergia.conluz.domain.shared.UserId;

public interface DeletePlatformAdminInvitationRepository {

    /**
     * Deletes the account's pending invitation, with its tokens. An accepted invitation is kept. Lock the account's
     * user row, then the invitation ({@link LockPlatformAdminInvitationRepository#lockPending}), first.
     *
     * @return whether a pending invitation was deleted
     */
    boolean deletePending(UserId userId);
}
