package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.status.ActiveInterval;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivity;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivityResolver;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.infrastructure.shared.BaseIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Transactional, so nothing it writes is committed. The period is July to September 2026 in Madrid (#652).
 */
@Transactional
class SupplyActivityResolverTest extends BaseIntegrationTest {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final Instant FROM = midnight(LocalDate.of(2026, 7, 1));
    private static final Instant TO = midnight(LocalDate.of(2026, 10, 1));

    @Autowired
    private SupplyActivityResolver resolver;
    @Autowired
    private SupplyOutPeriodTestFixture fixture;
    @Autowired
    private EntityManager entityManager;

    @Test
    @DisplayName("ENM-010 each supply is cut at its own out periods: never out, out since a date, out and back, "
            + "and legacy disabled")
    void eachSupplyIsCutAtItsOwnOutPeriods() {
        Community community = fixture.community();
        Supply always = fixture.supply(community);
        Supply left = fixture.supply(community);
        fixture.disable(left, LocalDate.of(2026, 7, 15));
        Supply returned = fixture.supply(community);
        fixture.disable(returned, LocalDate.of(2026, 7, 15));
        fixture.enable(returned, LocalDate.of(2026, 9, 1));
        Supply legacy = fixture.legacyDisabledSupply(community);

        Map<SupplyId, SupplyActivity> activity = resolver.activity(
                List.of(id(always), id(left), id(returned), id(legacy)), FROM, TO, MADRID);

        assertThat(activity.get(id(always)).intervals()).containsExactly(new ActiveInterval(FROM, TO));
        assertThat(activity.get(id(left)).intervals())
                .containsExactly(new ActiveInterval(FROM, midnight(LocalDate.of(2026, 7, 15))));
        assertThat(activity.get(id(returned)).intervals()).containsExactly(
                new ActiveInterval(FROM, midnight(LocalDate.of(2026, 7, 15))),
                new ActiveInterval(midnight(LocalDate.of(2026, 9, 1)), TO));
        assertThat(activity.get(id(legacy)).intervals()).isEmpty();
    }

    @Test
    @DisplayName("ENM-010 a supply that does not exist has no active hour")
    void aSupplyThatDoesNotExistHasNoActiveHour() {
        SupplyId missing = SupplyId.of(UUID.randomUUID());

        assertThat(resolver.activity(List.of(missing), FROM, TO, MADRID).get(missing).isActiveInPeriod()).isFalse();
    }

    @Test
    @DisplayName("ENM-010 the histories of every supply are read in a single statement")
    void theHistoriesOfEverySupplyAreReadInASingleStatement() {
        Community community = fixture.community();
        Supply first = fixture.supply(community);
        Supply second = fixture.supply(community);
        fixture.disable(second, LocalDate.of(2026, 7, 15));
        Supply third = fixture.legacyDisabledSupply(community);
        entityManager.flush();
        entityManager.clear();
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        statistics.clear();

        resolver.activity(List.of(id(first), id(second), id(third)), FROM, TO, MADRID);

        assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("An empty set of supplies issues no read")
    void anEmptySetOfSuppliesIssuesNoRead() {
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        statistics.clear();

        assertThat(resolver.activity(List.of(), FROM, TO, MADRID)).isEmpty();
        assertThat(statistics.getPrepareStatementCount()).isZero();
    }

    private static SupplyId id(Supply supply) {
        return SupplyId.of(supply.getId());
    }

    private static Instant midnight(LocalDate date) {
        return date.atStartOfDay(MADRID).toInstant();
    }
}
