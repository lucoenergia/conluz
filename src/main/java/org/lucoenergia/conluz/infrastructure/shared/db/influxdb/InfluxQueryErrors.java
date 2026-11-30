package org.lucoenergia.conluz.infrastructure.shared.db.influxdb;

import org.lucoenergia.conluz.domain.admin.supply.Supply;

/**
 * Makes an InfluxDB query error safe to log. The error can quote the query, and a query on a supply's series filters
 * on its CUPS, which must never reach the log.
 */
public final class InfluxQueryErrors {

    static final String CUPS_MASK = "<cups>";

    private InfluxQueryErrors() {
    }

    /**
     * @return the error with every occurrence of the supply's stored code replaced by {@code <cups>}; {@code null} for
     * no error
     */
    public static String maskCups(String error, Supply supply) {
        return error == null ? null : error.replace(supply.getCode(), CUPS_MASK);
    }
}
