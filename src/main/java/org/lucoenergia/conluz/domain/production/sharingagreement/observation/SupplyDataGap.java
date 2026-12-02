package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

/**
 * An analysed consumer supply's data gap over the analysed range (OBS-020).
 */
public record SupplyDataGap(ObservedSupply supply, DataGap gap) {
}
