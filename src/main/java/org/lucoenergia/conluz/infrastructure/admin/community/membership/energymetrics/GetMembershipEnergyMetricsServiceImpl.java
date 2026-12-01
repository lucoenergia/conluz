package org.lucoenergia.conluz.infrastructure.admin.community.membership.energymetrics;

import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.GetMembershipEnergyMetricsService;
import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.MembershipEnergyMetrics;
import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.MembershipEnergyMetricsScope;
import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.MembershipEnergyMetricsScopeResolver;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriod;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsReferencePeriod;
import org.lucoenergia.conluz.domain.consumption.GetSupplyEnergyMetricsService;
import org.lucoenergia.conluz.domain.consumption.SupplyEnergyMetrics;
import org.lucoenergia.conluz.domain.production.plant.get.GetPlantRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Resolves one period for the whole membership, computes every supply's metrics over it through
 * the per-supply metrics service, and adds them up.
 *
 * <p>Every supply is computed over the <em>same</em> period, even when the period is derived from
 * the stored records, so the expected hours of a supply with a shorter history still count against
 * coverage instead of silently shrinking the period. Each supply counts only in its active hours
 * there (ENM-010): the scope leaves out a supply with none, and the per-supply metrics sum, expect
 * and price only its active parts.
 *
 * <h2>Query cost</h2>
 *
 * <p>The cost of resolving the scope (see {@link MembershipEnergyMetricsScopeResolverImpl}), then
 * per supply: one supply lookup, one plant-link query (whether it is a plant's own supply), one
 * aggregate query and one pricing query per tariff segment, for each active part of the period. The cost grows with the number of
 * supplies, not with the length of the period, since every sum is pushed down to the store. When no
 * period resolves, a single batched plant-link query for every supply replaces all of that.
 */
@Service
@Transactional(readOnly = true)
public class GetMembershipEnergyMetricsServiceImpl implements GetMembershipEnergyMetricsService {

    private final MembershipEnergyMetricsScopeResolver membershipEnergyMetricsScopeResolver;
    private final GetSupplyEnergyMetricsService getSupplyEnergyMetricsService;
    private final GetPlantRepository getPlantRepository;

    public GetMembershipEnergyMetricsServiceImpl(
            MembershipEnergyMetricsScopeResolver membershipEnergyMetricsScopeResolver,
            GetSupplyEnergyMetricsService getSupplyEnergyMetricsService,
            GetPlantRepository getPlantRepository) {
        this.membershipEnergyMetricsScopeResolver = membershipEnergyMetricsScopeResolver;
        this.getSupplyEnergyMetricsService = getSupplyEnergyMetricsService;
        this.getPlantRepository = getPlantRepository;
    }

    @Override
    public MembershipEnergyMetrics getEnergyMetrics(UUID communityId, UUID userId, OffsetDateTime startDate,
                                                    OffsetDateTime endDate,
                                                    EnergyMetricsReferencePeriod referencePeriod) {

        MembershipEnergyMetricsScope scope = membershipEnergyMetricsScopeResolver.resolve(
                communityId, userId, startDate, endDate, referencePeriod);

        Optional<EnergyMetricsPeriod> period = scope.getPeriod();
        if (period.isEmpty()) {
            int plantSupplyCount = getPlantRepository.findReferencesBySupplies(scope.getSupplies().stream()
                    .map(supply -> SupplyId.of(supply.getId())).toList()).size();
            return MembershipEnergyMetrics.withoutPeriod(scope.getSupplies().size(), plantSupplyCount);
        }

        OffsetDateTime resolvedStartDate = period.get().getStartDate();
        OffsetDateTime resolvedEndDate = period.get().getEndDate();
        List<SupplyEnergyMetrics> metrics = scope.getSupplies().stream()
                .map(supply -> getSupplyEnergyMetricsService.getEnergyMetricsOverActiveHours(
                        SupplyId.of(supply.getId()), resolvedStartDate, resolvedEndDate, scope.getActivity(supply)))
                .toList();

        return MembershipEnergyMetrics.of(resolvedStartDate, resolvedEndDate, metrics);
    }
}
