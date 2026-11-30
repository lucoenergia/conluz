package org.lucoenergia.conluz.domain.consumption.datadis.importing;

/**
 * Why a row or a day of an hourly curve file was refused. Each code carries the parameters listed for it, always with
 * the {@code line} of the file it refers to; none ever carries the CUPS.
 */
public enum HourlyCurveFileErrorCode {

    /** The row does not have the columns of the header. Parameters: {@code line}. */
    ROW_MALFORMED,
    /** The row is for another supply. Parameters: {@code line}. */
    CUPS_MISMATCH,
    /** The date is not a {@code dd/MM/yyyy} calendar date. Parameters: {@code line}, {@code value}. */
    DATE_INVALID,
    /** The hour is not a positive whole number. Parameters: {@code line}, {@code value}. */
    HOUR_INVALID,
    /** An energy value is not a non-negative decimal number. Parameters: {@code line}, {@code column}, {@code value}. */
    VALUE_INVALID,
    /** The reading kind is neither {@code R} nor {@code E}. Parameters: {@code line}, {@code value}. */
    OBTAIN_METHOD_INVALID,
    /**
     * A day does not have exactly one row for each of its hours, numbered from 1 with no gap or repetition.
     * Parameters: {@code line} (the day's first row), {@code date} ({@code yyyy-MM-dd}), {@code found},
     * {@code expected}.
     */
    DAY_HOURS_INVALID,
    /** A day has not ended yet. Parameters: {@code line} (the day's first row), {@code date} ({@code yyyy-MM-dd}). */
    DAY_NOT_ENDED
}
