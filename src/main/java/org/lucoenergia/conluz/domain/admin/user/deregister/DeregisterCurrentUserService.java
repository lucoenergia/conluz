package org.lucoenergia.conluz.domain.admin.user.deregister;

import org.lucoenergia.conluz.domain.admin.user.auth.Token;
import org.lucoenergia.conluz.domain.shared.UserId;

/**
 * A person closes their own access to the platform, keeping every membership and member record (ACC-025).
 */
public interface DeregisterCurrentUserService {

    /**
     * @param userId          the caller
     * @param currentPassword the caller's current password, checked as {@code changePassword} checks it
     * @param usedToken       the token the request was authenticated with, which stops working
     * @param clientIp        the client address, counted by the throttling of wrong passwords
     * @throws org.lucoenergia.conluz.domain.admin.user.password.IncorrectCurrentPasswordException if the password is
     *         wrong; nothing is locked or changed
     * @throws org.lucoenergia.conluz.domain.admin.user.platformadmin.LastPlatformAdminException if the caller is the
     *         last enabled platform admin; nothing is changed
     * @throws org.lucoenergia.conluz.domain.admin.community.MembershipLastActiveAdminException if the caller is the
     *         last active admin of a community; nothing is changed
     */
    void deregister(UserId userId, String currentPassword, Token usedToken, String clientIp);
}
