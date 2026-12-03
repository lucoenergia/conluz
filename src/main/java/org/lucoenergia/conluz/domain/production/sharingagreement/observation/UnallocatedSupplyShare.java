package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

import java.math.BigDecimal;
import java.util.Comparator;

/**
 * One supply's part in an agreement's unattributed production (OBS-023), over the plant-valid days of its applied
 * window, on a 0-1 scale weighted by the plant's daily production.
 *
 * @param supply           the supply
 * @param registeredBeta   its row's value in the agreement, 0 when it holds none, at {@link ObservedBeta#SCALE}
 * @param shareWithoutData Σ registered β × G over the days it has no data, divided by ΣG
 * @param deviation        Σ (E − registered β × G) over the days it has data, divided by ΣG: positive when it
 *                         received more than registered
 * @param daysWithoutData  the plant-valid days of the window on which it has no data
 */
public record UnallocatedSupplyShare(ObservedSupply supply, BigDecimal registeredBeta, double shareWithoutData,
                                     double deviation, int daysWithoutData) {

    /**
     * The supplies that explain most of the unattributed production first: by |shareWithoutData − deviation|,
     * descending, then by CUPS and by id.
     */
    public static final Comparator<UnallocatedSupplyShare> ORDER = Comparator
            .comparingDouble((UnallocatedSupplyShare share) -> Math.abs(share.shareWithoutData() - share.deviation()))
            .reversed()
            .thenComparing(share -> share.supply().code())
            .thenComparing(share -> share.supply().id());
}
