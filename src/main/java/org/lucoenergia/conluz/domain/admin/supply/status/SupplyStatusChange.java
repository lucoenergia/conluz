package org.lucoenergia.conluz.domain.admin.supply.status;

import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/**
 * The record of one change of a supply's status (SUP-013): from its effective date, the supply is out of its
 * community if it was disabled, or back in it if it was enabled (ADR-0007). It is written once, when the change is
 * made; only the effective date of a supply's last change may be corrected afterwards (SUP-015).
 */
public class SupplyStatusChange {

    private final UUID id;
    private final SupplyId supplyId;
    private final boolean enabled;
    private final LocalDate effectiveDate;
    private final UserId changedBy;
    private final Instant changedAt;

    private SupplyStatusChange(Builder builder) {
        this.id = builder.id;
        this.supplyId = builder.supplyId;
        this.enabled = builder.enabled;
        this.effectiveDate = builder.effectiveDate;
        this.changedBy = builder.changedBy;
        this.changedAt = builder.changedAt;
    }

    public UUID getId() {
        return id;
    }

    public SupplyId getSupplyId() {
        return supplyId;
    }

    /**
     * @return {@code true} if the supply rejoined its community from the effective date, {@code false} if it left it
     */
    public boolean isEnabled() {
        return enabled;
    }

    public LocalDate getEffectiveDate() {
        return effectiveDate;
    }

    /**
     * @return the user who made the change, or empty if their account has been deleted
     */
    public Optional<UserId> getChangedBy() {
        return Optional.ofNullable(changedBy);
    }

    public Instant getChangedAt() {
        return changedAt;
    }

    public static class Builder {
        private UUID id;
        private SupplyId supplyId;
        private boolean enabled;
        private LocalDate effectiveDate;
        private UserId changedBy;
        private Instant changedAt;

        public Builder withId(UUID id) {
            this.id = id;
            return this;
        }

        public Builder withSupplyId(SupplyId supplyId) {
            this.supplyId = supplyId;
            return this;
        }

        public Builder withEnabled(boolean enabled) {
            this.enabled = enabled;
            return this;
        }

        public Builder withEffectiveDate(LocalDate effectiveDate) {
            this.effectiveDate = effectiveDate;
            return this;
        }

        public Builder withChangedBy(UserId changedBy) {
            this.changedBy = changedBy;
            return this;
        }

        public Builder withChangedAt(Instant changedAt) {
            this.changedAt = changedAt;
            return this;
        }

        public SupplyStatusChange build() {
            return new SupplyStatusChange(this);
        }
    }
}
