package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

/**
 * Why the observation of a plant could not be computed (OBS-006).
 */
public enum NotComputableReason {
    /**
     * The plant supply has no record, or no candidate month in which it and at least one analysed supply cover
     * every hour (OBS-001).
     */
    PLANT_SUPPLY_WITHOUT_DATA
}
