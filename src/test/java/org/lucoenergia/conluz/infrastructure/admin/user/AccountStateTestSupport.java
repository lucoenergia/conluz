package org.lucoenergia.conluz.infrastructure.admin.user;

import java.time.Instant;
import java.util.UUID;

/**
 * Disables an account created through the user repository or service, as the operator does by hand. No operation of
 * the API disables an account (ACC-024), so the state is set on the loaded entity, and every other column keeps the
 * value production gave it.
 */
public final class AccountStateTestSupport {

    private AccountStateTestSupport() {
    }

    /**
     * Marks the account disabled at {@code disabledAt}: from then on it cannot log in, and the tokens issued before
     * that instant are refused.
     */
    public static void markDisabled(UserRepository repository, UUID userId, Instant disabledAt) {
        UserEntity account = repository.findById(userId).orElseThrow();
        account.setEnabled(false);
        account.setDisabledAt(disabledAt);
        repository.saveAndFlush(account);
    }
}
