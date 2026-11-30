package org.lucoenergia.conluz.domain.consumption.datadis.importing;

/**
 * Storing a valid hourly curve file failed part way: some of its hours may be stored and others not (HCU-AE-2).
 * Storing the same file again is safe, since every hour is written to the same point.
 *
 * <p>It carries no cause and no detail of the failure: the time-series store's errors can quote a query, which names
 * the CUPS. The failure is logged where it happens, without it.</p>
 */
public class HourlyCurveWriteException extends RuntimeException {

    public HourlyCurveWriteException() {
        super("Storing the hourly curve file failed.");
    }
}
