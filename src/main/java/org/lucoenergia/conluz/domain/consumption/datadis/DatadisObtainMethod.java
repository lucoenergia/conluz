package org.lucoenergia.conluz.domain.consumption.datadis;

/**
 * The values the {@code obtain_method} of an hourly consumption record takes: how the distributor obtained the hour's
 * reading. They are the values Datadis returns, stored as they are, so every writer of hourly consumption uses these
 * and the stored series keeps a single spelling.
 */
public final class DatadisObtainMethod {

    /**
     * The hour was read from the meter.
     */
    public static final String REAL = "Real";

    /**
     * The hour was estimated by the distributor. Datadis spells it in Spanish.
     */
    public static final String ESTIMATED = "Estimada";

    private DatadisObtainMethod() {
    }
}
