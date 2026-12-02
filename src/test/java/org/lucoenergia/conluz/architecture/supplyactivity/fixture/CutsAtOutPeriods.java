package org.lucoenergia.conluz.architecture.supplyactivity.fixture;

import org.lucoenergia.conluz.domain.admin.community.energy.CommunityEnergyScope;
import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.MembershipEnergyMetricsScope;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivity;
import org.lucoenergia.conluz.domain.consumption.ReferenceMonthResolver;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/**
 * Counts supplies only while they are in their community, through the overloads that take their activity.
 */
public class CutsAtOutPeriods {

    void countEverySupplyWhileActive(ReferenceMonthResolver resolver) {
        SupplyActivity.of(List.of(), Instant.EPOCH, Instant.EPOCH.plusSeconds(3600), ZoneId.of("Europe/Madrid"));
        new MembershipEnergyMetricsScope(List.of(), null, Map.of());
        new CommunityEnergyScope(List.of(), ZoneId.of("Europe/Madrid"), null, Map.of());
        resolver.resolveLatestPublishedMonth(List.of(), Map.of(), ZoneId.of("Europe/Madrid"));
    }
}
