package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

import org.lucoenergia.conluz.domain.production.plant.energy.PlantDailyEnergy;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Everything the observation of a plant is computed from, already read from the stores.
 *
 * @param zone                   the zone the local days are read in
 * @param peakPowerKWp           the plant's peak power
 * @param plantSupply            the plant's own supply, never analysed as a consumer
 * @param analysedFrom           the first local day analysed, or null when the plant supply has no data
 * @param analysedTo             the last local day analysed, or null when the plant supply has no data
 * @param plantDays              the plant supply's days inside the range
 * @param plantCoverage          the hours the plant supply's records cover per local day (OBS-020), or null when
 *                               the plant supply has no data
 * @param supplies               the consumer supplies analysed
 * @param supplyDays             each analysed supply's days inside the range, keyed by supply id
 * @param supplyCoverage         each analysed supply's published hours per local day, from its first published
 *                               record, keyed by supply id; a supply without any published record is absent
 * @param notComputableSupplies  supplies whose energy cannot be attributed to this plant alone
 * @param agreements             the plant's agreements, DRAFT ones included; they are filtered here
 * @param coefficients           every coefficient row of the plant, of every agreement
 */
public record ObservationInput(ZoneId zone, double peakPowerKWp, ObservedSupply plantSupply,
                               LocalDate analysedFrom, LocalDate analysedTo, List<PlantDailyEnergy> plantDays,
                               HourlyCoverage plantCoverage, List<ObservedSupply> supplies,
                               Map<UUID, List<SupplyDailyEnergy>> supplyDays, Map<UUID, HourlyCoverage> supplyCoverage,
                               List<ObservedSupply> notComputableSupplies, List<ObservedAgreement> agreements,
                               List<ObservedCoefficient> coefficients) {
}
