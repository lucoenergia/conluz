package org.lucoenergia.conluz.infrastructure.admin.community.energy;

import org.lucoenergia.conluz.domain.admin.community.energy.CommunityEnergyScope;
import org.lucoenergia.conluz.domain.admin.community.energy.CommunityEnergyScopeResolver;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.consumption.ActiveSupplyScope;
import org.lucoenergia.conluz.domain.consumption.ActiveSupplyScopeResolver;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriod;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriodValidator;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsReferencePeriod;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * Validates the requested period before anything is read, then lists every supply of the community, whatever its
 * status today, and resolves the period for them through {@link ActiveSupplyScopeResolver}, as
 * {@link org.lucoenergia.conluz.infrastructure.admin.community.membership.energymetrics.MembershipEnergyMetricsScopeResolverImpl}
 * does for a membership: only the supplies in their community during at least one hour of it are kept (CEM-002,
 * ENM-010).
 *
 * <h2>Query cost</h2>
 *
 * <p>One relational query (the supplies), then what
 * {@link org.lucoenergia.conluz.infrastructure.consumption.ActiveSupplyScopeResolverImpl} costs: one query for the
 * supplies' histories, plus the cost of resolving the period.
 */
@Component
public class CommunityEnergyScopeResolverImpl implements CommunityEnergyScopeResolver {

    private final GetSupplyRepository getSupplyRepository;
    private final ActiveSupplyScopeResolver activeSupplyScopeResolver;
    private final ZoneResolver zoneResolver;
    private final Clock clock;

    public CommunityEnergyScopeResolverImpl(
            GetSupplyRepository getSupplyRepository,
            ActiveSupplyScopeResolver activeSupplyScopeResolver,
            ZoneResolver zoneResolver,
            Clock clock) {
        this.getSupplyRepository = getSupplyRepository;
        this.activeSupplyScopeResolver = activeSupplyScopeResolver;
        this.zoneResolver = zoneResolver;
        this.clock = clock;
    }

    @Override
    public CommunityEnergyScope resolve(UUID communityId, OffsetDateTime startDate, OffsetDateTime endDate,
                                        EnergyMetricsReferencePeriod referencePeriod, Period maxLength) {

        ZoneId zone = zoneResolver.resolveZoneIdForCommunity(communityId);
        OffsetDateTime startOfCurrentHour = EnergyMetricsPeriod.startOfCurrentHour(clock, zone);
        EnergyMetricsPeriodValidator.validate(startDate, endDate, referencePeriod, startOfCurrentHour, zone,
                maxLength);

        // Whatever their status today and the membership status of their owner: a supply counts during the hours it
        // was in its community, when the energy flowed (CEM-002).
        List<Supply> supplies = getSupplyRepository.findAllByCommunityId(communityId);

        ActiveSupplyScope scope = activeSupplyScopeResolver.resolve(supplies, startDate, endDate, referencePeriod,
                startOfCurrentHour, zone);
        return new CommunityEnergyScope(scope.getSupplies(), zone, scope.getPeriod().orElse(null),
                scope.getActivities());
    }
}
