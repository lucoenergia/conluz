package org.lucoenergia.conluz.infrastructure.admin.community.membership.energymetrics;

import org.lucoenergia.conluz.domain.admin.community.MembershipNotFoundException;
import org.lucoenergia.conluz.domain.admin.community.membership.GetMembershipsRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.MembershipEnergyMetricsScope;
import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.MembershipEnergyMetricsScopeResolver;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.consumption.ActiveSupplyScope;
import org.lucoenergia.conluz.domain.consumption.ActiveSupplyScopeResolver;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriod;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriodValidator;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsReferencePeriod;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * Validates the requested period before anything is read, then looks up the membership and its
 * supplies, and resolves the period for them through {@link ActiveSupplyScopeResolver}, which keeps
 * the supplies in their community during at least one hour of it (ENM-010).
 *
 * <h2>Query cost</h2>
 *
 * <p>Two relational queries (membership, supplies), then what
 * {@link org.lucoenergia.conluz.infrastructure.consumption.ActiveSupplyScopeResolverImpl} costs: one
 * query for the supplies' histories, plus the cost of resolving the period.
 */
@Component
public class MembershipEnergyMetricsScopeResolverImpl implements MembershipEnergyMetricsScopeResolver {

    private final GetMembershipsRepository getMembershipsRepository;
    private final GetSupplyRepository getSupplyRepository;
    private final ActiveSupplyScopeResolver activeSupplyScopeResolver;
    private final ZoneResolver zoneResolver;
    private final Clock clock;

    public MembershipEnergyMetricsScopeResolverImpl(
            GetMembershipsRepository getMembershipsRepository,
            GetSupplyRepository getSupplyRepository,
            ActiveSupplyScopeResolver activeSupplyScopeResolver,
            ZoneResolver zoneResolver,
            Clock clock) {
        this.getMembershipsRepository = getMembershipsRepository;
        this.getSupplyRepository = getSupplyRepository;
        this.activeSupplyScopeResolver = activeSupplyScopeResolver;
        this.zoneResolver = zoneResolver;
        this.clock = clock;
    }

    @Override
    public MembershipEnergyMetricsScope resolve(UUID communityId, UUID userId, OffsetDateTime startDate,
                                                OffsetDateTime endDate,
                                                EnergyMetricsReferencePeriod referencePeriod) {
        return resolve(communityId, userId, startDate, endDate, referencePeriod, EnergyMetricsPeriodValidator.MAX_LENGTH);
    }

    @Override
    public MembershipEnergyMetricsScope resolve(UUID communityId, UUID userId, OffsetDateTime startDate,
                                                OffsetDateTime endDate,
                                                EnergyMetricsReferencePeriod referencePeriod,
                                                Period maxLength) {

        ZoneId zone = zoneResolver.resolveZoneIdForCommunity(communityId);
        OffsetDateTime startOfCurrentHour = EnergyMetricsPeriod.startOfCurrentHour(clock, zone);
        EnergyMetricsPeriodValidator.validate(startDate, endDate, referencePeriod, startOfCurrentHour, zone,
                maxLength);

        getMembershipsRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseThrow(() -> new MembershipNotFoundException(communityId, userId));

        List<Supply> supplies = getSupplyRepository.findAllByOwnerAndCommunityId(UserId.of(userId), communityId);

        ActiveSupplyScope scope = activeSupplyScopeResolver.resolve(supplies, startDate, endDate, referencePeriod,
                startOfCurrentHour, zone);
        return new MembershipEnergyMetricsScope(scope.getSupplies(), scope.getPeriod().orElse(null),
                scope.getActivities());
    }

    @Override
    public MembershipEnergyMetricsScope resolveLatestPublishedMonth(UUID communityId, UUID userId) {
        return resolve(communityId, userId, null, null, EnergyMetricsReferencePeriod.LATEST_PUBLISHED_MONTH);
    }
}
