package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

import java.time.LocalDate;

/**
 * The day new coefficients take effect under Orden TED/1247/2021 (BOE-A-2021-18706), from the local day the
 * distributor had the agreement's file: the 1st of the next month when that day is the 1st to the 10th, the 1st of
 * the month after next from the 11th on (OBS-021).
 */
public final class LegalActivationDate {

    private static final int LAST_DAY_FOR_NEXT_MONTH = 10;

    private LegalActivationDate() {
    }

    /**
     * @param sentOn the local day the distributor file was sent, or null
     * @return the legal activation date, or null when no sent date is recorded
     */
    public static LocalDate of(LocalDate sentOn) {
        if (sentOn == null) {
            return null;
        }
        return sentOn.withDayOfMonth(1).plusMonths(sentOn.getDayOfMonth() <= LAST_DAY_FOR_NEXT_MONTH ? 1 : 2);
    }
}
