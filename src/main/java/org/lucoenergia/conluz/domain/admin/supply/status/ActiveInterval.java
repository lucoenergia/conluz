package org.lucoenergia.conluz.domain.admin.supply.status;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * A half-open stretch of instants, {@code [from, toExclusive)}, during which a supply is in its community (ADR-0007).
 * It is never empty.
 */
public record ActiveInterval(Instant from, Instant toExclusive) {

    public ActiveInterval {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(toExclusive, "toExclusive");
        if (!from.isBefore(toExclusive)) {
            throw new IllegalArgumentException("An active interval must not be empty: " + from + " to " + toExclusive);
        }
    }

    /**
     * Whether {@code instant} falls inside the interval.
     */
    public boolean contains(Instant instant) {
        return !instant.isBefore(from) && instant.isBefore(toExclusive);
    }

    /**
     * The whole hours of the interval, counted on the instant line.
     */
    public long hours() {
        return Duration.between(from, toExclusive).toHours();
    }
}
