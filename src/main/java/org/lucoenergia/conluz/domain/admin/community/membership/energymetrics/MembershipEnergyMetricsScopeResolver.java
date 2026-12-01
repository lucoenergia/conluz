package org.lucoenergia.conluz.domain.admin.community.membership.energymetrics;

import org.lucoenergia.conluz.domain.consumption.EnergyMetricsReferencePeriod;

import java.time.OffsetDateTime;
import java.time.Period;
import java.util.UUID;

/**
 * Resolves the supplies and the single period the energy metrics of a membership are computed
 * over, so that every endpoint reporting on a membership agrees on both.
 */
public interface MembershipEnergyMetricsScopeResolver {

    /**
     * The member's supplies in the community and the period resolved for them.
     *
     * <p>The period is resolved in one of three ways: the explicit {@code startDate}, inclusive,
     * and {@code endDate}, exclusive; the {@code referencePeriod}; or, when neither is supplied,
     * from the earliest to the latest record stored for any of the member's supplies, each read only
     * in its active hours. An explicit period always resolves, even for a membership without
     * supplies.</p>
     *
     * <p>Each supply counts only while it is in its community (ENM-010): the scope keeps only the
     * supplies with an active hour in the period, or, when no period resolves, in the range searched
     * for one, and carries each one's activity over the period. The supplies' histories are read
     * once.</p>
     *
     * @param referencePeriod the reference period to resolve, or null when none is requested
     * @throws org.lucoenergia.conluz.domain.consumption.InvalidEnergyMetricsPeriodException when a
     *         reference period is requested together with a date, exactly one date is supplied, or
     *         the start is after the end
     * @throws org.lucoenergia.conluz.domain.admin.community.MembershipNotFoundException when the
     *         user holds no membership in the community
     */
    MembershipEnergyMetricsScope resolve(UUID communityId, UUID userId, OffsetDateTime startDate,
                                         OffsetDateTime endDate, EnergyMetricsReferencePeriod referencePeriod);

    /**
     * As {@link #resolve(UUID, UUID, OffsetDateTime, OffsetDateTime, EnergyMetricsReferencePeriod)},
     * with {@code maxLength} as the longest explicit period the operation accepts in place of
     * {@code EnergyMetricsPeriodValidator.MAX_LENGTH}.
     *
     * @param maxLength the longest explicit period the operation accepts
     */
    MembershipEnergyMetricsScope resolve(UUID communityId, UUID userId, OffsetDateTime startDate,
                                         OffsetDateTime endDate, EnergyMetricsReferencePeriod referencePeriod,
                                         Period maxLength);

    /**
     * The member's supplies in the community and the
     * {@link EnergyMetricsReferencePeriod#LATEST_PUBLISHED_MONTH latest published month} resolved
     * for them, exactly as {@link #resolve} resolves that reference period.
     *
     * @throws org.lucoenergia.conluz.domain.admin.community.MembershipNotFoundException when the
     *         user holds no membership in the community
     */
    MembershipEnergyMetricsScope resolveLatestPublishedMonth(UUID communityId, UUID userId);
}
