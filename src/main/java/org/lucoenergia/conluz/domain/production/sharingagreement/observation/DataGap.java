package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

/**
 * How much of the analysed range a supply's records miss (OBS-020).
 *
 * @param incompleteDays the local days whose records do not cover every expected hour, days without any included
 * @param missingHours   the expected hours of those days no record covers
 */
public record DataGap(long incompleteDays, long missingHours) {
}
