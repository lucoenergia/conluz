package org.lucoenergia.conluz.domain.consumption.datadis.importing;

/**
 * An hourly curve file holds no hour: it is empty, blank, or only a header.
 */
public class HourlyCurveFileEmptyException extends RuntimeException {

    public HourlyCurveFileEmptyException() {
        super("The hourly curve file holds no hour.");
    }
}
