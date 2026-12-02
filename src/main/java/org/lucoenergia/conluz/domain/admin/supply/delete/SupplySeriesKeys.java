package org.lucoenergia.conluz.domain.admin.supply.delete;

import org.lucoenergia.conluz.domain.shared.SupplyCode;
import org.lucoenergia.conluz.domain.shared.SupplyId;

import java.util.Locale;
import java.util.Objects;

/**
 * The tag values a supply's time series are stored under, read before the supply is deleted so they can be purged
 * after the deletion commits.
 *
 * @param supplyId the deleted supply
 * @param code     its code, as stored
 * @param prefix   its Shelly MQTT prefix, or {@code null} when it had none
 */
public record SupplySeriesKeys(SupplyId supplyId, String code, String prefix) {

    public SupplySeriesKeys {
        Objects.requireNonNull(supplyId);
        Objects.requireNonNull(code);
        prefix = prefix == null || prefix.isBlank() ? null : prefix;
    }

    /**
     * Whether the code is a CUPS by its length (SUP-006), so its series may also be stored under the other forms of
     * the same point: its {@link SupplyCode#SHORT_CUPS_LENGTH}-character root, and the root followed by any two
     * characters.
     */
    public boolean hasCupsForms() {
        return code.length() == SupplyCode.SHORT_CUPS_LENGTH || code.length() == SupplyCode.CUPS_LENGTH;
    }

    /**
     * The upper-cased {@link SupplyCode#SHORT_CUPS_LENGTH}-character root of the code when {@link #hasCupsForms()};
     * otherwise the whole code upper-cased, for a code stored before SUP-006.
     */
    public String cupsRoot() {
        String upperCased = code.toUpperCase(Locale.ROOT);
        return hasCupsForms() ? upperCased.substring(0, SupplyCode.SHORT_CUPS_LENGTH) : upperCased;
    }

    public boolean hasPrefix() {
        return prefix != null;
    }
}
