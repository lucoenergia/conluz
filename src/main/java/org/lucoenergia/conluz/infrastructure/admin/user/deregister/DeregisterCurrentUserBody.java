package org.lucoenergia.conluz.infrastructure.admin.user.deregister;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/**
 * Deliberately has no {@code toString}: the password may never reach a log line.
 */
@Schema(requiredProperties = {"password"})
public class DeregisterCurrentUserBody {

    @NotNull
    @Schema(description = "The caller's current password, exactly as it was set.")
    private String password;

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }
}
