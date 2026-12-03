package org.lucoenergia.conluz.domain.admin.user.audit;

import org.lucoenergia.conluz.domain.shared.UserId;

/**
 * Reads the identity an audit attribution copies from an account (ACC-023). It is called in the transaction that
 * writes the attribution, after the account has been locked, so the copy is the account the reference points to.
 */
public interface GetAuditIdentityRepository {

    /**
     * @return the account's full name and personal ID, or {@link AuditIdentity#NONE} when {@code userId} is
     *         {@code null} or names no account
     */
    AuditIdentity find(UserId userId);
}
