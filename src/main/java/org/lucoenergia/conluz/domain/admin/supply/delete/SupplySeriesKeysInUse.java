package org.lucoenergia.conluz.domain.admin.supply.delete;

/**
 * Whether a supply other than the deleted one still uses the tag values of the deleted supply's time series.
 *
 * @param cups   whether a supply's code, upper-cased, is the deleted code's {@link SupplySeriesKeys#cupsRoot() root},
 *               or, when the deleted code is a CUPS, the root followed by any two characters
 * @param prefix whether a supply has the deleted supply's Shelly prefix; {@code false} when it had none
 */
public record SupplySeriesKeysInUse(boolean cups, boolean prefix) {
}
