package org.lucoenergia.conluz.domain.admin.user.platformadmin;

/**
 * Raised when revoking the platform-admin role would leave the system without an enabled platform admin (ACC-013).
 */
public class LastPlatformAdminException extends RuntimeException {

    public LastPlatformAdminException() {
        super("Cannot perform this action as it would leave the system with zero platform admins.");
    }
}
