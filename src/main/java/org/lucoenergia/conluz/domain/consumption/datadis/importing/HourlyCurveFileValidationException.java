package org.lucoenergia.conluz.domain.consumption.datadis.importing;

import java.util.List;

/**
 * An hourly curve file has invalid rows or days, so nothing of it is stored (HCU-002). It lists at most
 * {@link #MAX_LISTED_ERRORS} of them, in line order, and counts them all.
 */
public class HourlyCurveFileValidationException extends RuntimeException {

    /**
     * The most errors listed: enough to show the pattern of what is wrong, few enough to read.
     */
    public static final int MAX_LISTED_ERRORS = 20;

    private final List<HourlyCurveFileError> errors;
    private final int totalErrors;

    public HourlyCurveFileValidationException(List<HourlyCurveFileError> errors, int totalErrors) {
        super("Hourly curve file failed validation with " + totalErrors + " error(s).");
        this.errors = List.copyOf(errors);
        this.totalErrors = totalErrors;
    }

    /**
     * @return the first errors of the file, in line order, at most {@link #MAX_LISTED_ERRORS}
     */
    public List<HourlyCurveFileError> getErrors() {
        return errors;
    }

    public int getTotalErrors() {
        return totalErrors;
    }
}
