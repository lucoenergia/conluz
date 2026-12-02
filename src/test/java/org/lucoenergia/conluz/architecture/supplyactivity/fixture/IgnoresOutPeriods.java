package org.lucoenergia.conluz.architecture.supplyactivity.fixture;

import org.lucoenergia.conluz.domain.admin.community.energy.CommunityEnergyScope;
import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.MembershipEnergyMetricsScope;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivity;
import org.lucoenergia.conluz.domain.consumption.ReferenceMonthResolver;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

/**
 * Counts supplies as if they were never out of their community, in each of the four ways production code must not.
 */
public class IgnoresOutPeriods {

    void countEverySupplyAsAlwaysActive(ReferenceMonthResolver resolver) {
        SupplyActivity.always(Instant.EPOCH, Instant.EPOCH.plusSeconds(3600));
        new MembershipEnergyMetricsScope(List.of(), null);
        new CommunityEnergyScope(List.of(), ZoneId.of("Europe/Madrid"), null);
        resolver.resolveLatestPublishedMonth(List.of(), ZoneId.of("Europe/Madrid"));
    }
}
