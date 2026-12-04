package org.lucoenergia.conluz.infrastructure.admin.user.deregister;

import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserNotFoundException;
import org.lucoenergia.conluz.domain.admin.user.auth.AuthService;
import org.lucoenergia.conluz.domain.admin.user.auth.Token;
import org.lucoenergia.conluz.domain.admin.user.auth.throttle.AuthenticationThrottleService;
import org.lucoenergia.conluz.domain.admin.user.auth.throttle.PasswordChangeAttempt;
import org.lucoenergia.conluz.domain.admin.user.deregister.DeregisterCurrentUserService;
import org.lucoenergia.conluz.domain.admin.user.get.GetUserRepository;
import org.lucoenergia.conluz.domain.admin.user.password.IncorrectCurrentPasswordException;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.user.password.UserPasswordEncoder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Checks the password as {@code changePassword} does, through the same throttling, and only then deregisters in a
 * transaction of its own ({@link CurrentUserDeregistration}): a wrong password takes no lock.
 */
@Service
public class DeregisterCurrentUserServiceImpl implements DeregisterCurrentUserService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DeregisterCurrentUserServiceImpl.class);

    private final GetUserRepository getUserRepository;
    private final UserPasswordEncoder userPasswordEncoder;
    private final AuthenticationThrottleService authenticationThrottleService;
    private final AuthService authService;
    private final CurrentUserDeregistration deregistration;

    public DeregisterCurrentUserServiceImpl(GetUserRepository getUserRepository,
                                            UserPasswordEncoder userPasswordEncoder,
                                            AuthenticationThrottleService authenticationThrottleService,
                                            AuthService authService,
                                            CurrentUserDeregistration deregistration) {
        this.getUserRepository = getUserRepository;
        this.userPasswordEncoder = userPasswordEncoder;
        this.authenticationThrottleService = authenticationThrottleService;
        this.authService = authService;
        this.deregistration = deregistration;
    }

    @Override
    public void deregister(UserId userId, String currentPassword, Token usedToken, String clientIp) {
        User user = getUserRepository.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));

        // Admitted before the password is checked, so a throttled attempt costs no BCrypt comparison, and closed
        // whatever the outcome, so the slot it holds is always released
        try (PasswordChangeAttempt attempt = authenticationThrottleService.startPasswordChange(user, clientIp)) {
            if (!userPasswordEncoder.matches(currentPassword, user.getPassword())) {
                attempt.failed();
                throw new IncorrectCurrentPasswordException();
            }

            // A refusal here leaves the attempt unsettled: the password was right, so it neither counts as a failure
            // nor resets the counter
            int membershipsKept = deregistration.deregister(userId);

            // The password change instant is kept to the second, so the token of this request is ended explicitly
            authService.blacklistToken(usedToken);
            attempt.succeeded();
            LOGGER.info("User deregistered: userId={}, membershipsKept={}", userId.getId(), membershipsKept);
        }
    }
}
