package org.lucoenergia.conluz.domain.admin.user.audit;

/**
 * The copy of an account's full name and personal ID that an audit attribution stores next to its reference to the
 * account (ACC-023). It records who acted, so it is taken from the account when the attribution is written and never
 * follows a later change of the account. Both values are {@code null} when the attribution names no person.
 */
public record AuditIdentity(String fullName, String personalId) {

    public static final AuditIdentity NONE = new AuditIdentity(null, null);
}
