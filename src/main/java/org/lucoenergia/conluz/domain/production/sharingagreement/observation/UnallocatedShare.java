package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

import java.time.LocalDate;
import java.util.List;

/**
 * The share of the plant's production no supply with data was observed to receive while an agreement was
 * applied, next to the share the agreement registers for the supplies without data, broken down per supply
 * (OBS-023) so that {@code unallocated = unregisteredShare + Σ shareWithoutData − Σ deviation}.
 *
 * @param unallocated               1 − ΣE / ΣG over the days used, weighted by production
 * @param registeredShareWithoutData the registered share of the supplies without data and of the plant's own supply,
 *                                  weighted by production
 * @param unregisteredShare         1 − the β of the listed supplies: the part the agreement does not register, plus
 *                                  rows of supplies the analysis cannot observe (another plant's own supply in the
 *                                  same community)
 * @param supplies                  each supply's part, in {@link UnallocatedSupplyShare#ORDER}: every row counted in
 *                                  the share without data, and every supply with energy in the window and no row
 * @param days                      the number of plant-valid days used
 * @param from                      the first local day of the agreement's applied window
 * @param to                        the last local day of the agreement's applied window
 */
public record UnallocatedShare(double unallocated, double registeredShareWithoutData, double unregisteredShare,
                               List<UnallocatedSupplyShare> supplies, int days, LocalDate from, LocalDate to) {
}
