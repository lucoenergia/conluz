package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.CreateSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.GetSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusChange;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusHistory;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.shared.BaseIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lucoenergia.conluz.domain.admin.community.CommunityMother.DEFAULT_COMMUNITY_ID;

@Transactional
class GetSupplyStatusChangeRepositoryDatabaseTest extends BaseIntegrationTest {

    /** Every change below is recorded at the same instant, so only the order they were recorded tells them apart. */
    private static final Instant SAME_INSTANT = Instant.parse("2026-01-01T00:00:00Z");

    @Autowired
    private GetSupplyStatusChangeRepository repository;
    @Autowired
    private CreateSupplyStatusChangeRepository createRepository;
    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateSupplyRepository createSupplyRepository;

    @Test
    @DisplayName("SUP-014 the latest changes are ordered by effective date, and by the order they were recorded "
            + "among changes with the same date, whatever their timestamps")
    void theLatestChangesAreOrderedByDateThenByTheOrderTheyWereRecorded() {
        User user = createUserRepository.create(UserMother.randomUser());
        Supply supply = createSupply(user);
        UUID first = record(supply, user, false, LocalDate.of(2025, 7, 1));
        UUID second = record(supply, user, true, LocalDate.of(2025, 9, 1));
        UUID third = record(supply, user, false, LocalDate.of(2025, 9, 1));

        List<SupplyStatusChange> latest = repository.findLatest(SupplyId.of(supply.getId()), 3);

        assertThat(latest).extracting(SupplyStatusChange::getId).containsExactly(third, second, first);
        assertThat(repository.findLatest(SupplyId.of(supply.getId()), 1))
                .extracting(SupplyStatusChange::getId).containsExactly(third);
    }

    @Test
    @DisplayName("SUP-014 only the changes of the supply count: a later change of another supply is not its last")
    void onlyTheChangesOfTheSupplyCount() {
        User user = createUserRepository.create(UserMother.randomUser());
        Supply supply = createSupply(user);
        Supply other = createSupply(user);
        UUID own = record(supply, user, false, LocalDate.of(2025, 7, 1));
        record(other, user, false, LocalDate.of(2025, 12, 1));

        assertThat(repository.findLatest(SupplyId.of(supply.getId()), 2))
                .extracting(SupplyStatusChange::getId).containsExactly(own);
    }

    @Test
    @DisplayName("SUP-016 a supply without recorded changes has none")
    void aSupplyWithoutChangesHasNone() {
        User user = createUserRepository.create(UserMother.randomUser());
        Supply supply = createSupply(user);
        record(createSupply(user), user, false, LocalDate.of(2025, 7, 1));

        assertThat(repository.findLatest(SupplyId.of(supply.getId()), 1)).isEmpty();
    }

    @Test
    @DisplayName("SUP-019 the histories of several supplies are read together: each with its status and its changes in "
            + "date order, then in the order they were recorded, with their author and timestamp")
    void theHistoriesOfSeveralSuppliesAreReadTogether() {
        User user = createUserRepository.create(UserMother.randomUser());
        Supply changed = createSupply(user, true);
        UUID first = record(changed, user, false, LocalDate.of(2025, 9, 1));
        UUID second = record(changed, user, true, LocalDate.of(2025, 9, 1));
        UUID earliest = record(changed, user, false, LocalDate.of(2025, 7, 1));
        Supply legacyDisabled = createSupply(user, false);
        Supply neverChanged = createSupply(user, true);
        SupplyId unknown = SupplyId.of(UUID.randomUUID());

        Map<SupplyId, SupplyStatusHistory> histories = repository.findHistories(List.of(SupplyId.of(changed.getId()),
                SupplyId.of(legacyDisabled.getId()), SupplyId.of(neverChanged.getId()), unknown));

        assertThat(histories).containsOnlyKeys(SupplyId.of(changed.getId()), SupplyId.of(legacyDisabled.getId()),
                SupplyId.of(neverChanged.getId()));
        SupplyStatusHistory history = histories.get(SupplyId.of(changed.getId()));
        assertThat(history.enabled()).isTrue();
        assertThat(history.changes()).extracting(SupplyStatusChange::getId).containsExactly(earliest, first, second);
        assertThat(history.changes().get(0).isEnabled()).isFalse();
        assertThat(history.changes().get(0).getEffectiveDate()).isEqualTo(LocalDate.of(2025, 7, 1));
        assertThat(history.changes().get(0).getChangedBy()).contains(UserId.of(user.getId()));
        assertThat(history.changes().get(0).getChangedAt()).isEqualTo(SAME_INSTANT);
        assertThat(histories.get(SupplyId.of(legacyDisabled.getId())).enabled()).isFalse();
        assertThat(histories.get(SupplyId.of(legacyDisabled.getId())).changes()).isEmpty();
        assertThat(histories.get(SupplyId.of(neverChanged.getId())).enabled()).isTrue();
        assertThat(histories.get(SupplyId.of(neverChanged.getId())).changes()).isEmpty();
    }

    @Test
    @DisplayName("SUP-019 no supply asked, no history read")
    void noSupplyAskedNoHistoryRead() {
        assertThat(repository.findHistories(List.of())).isEmpty();
    }

    private Supply createSupply(User owner, boolean enabled) {
        return createSupplyRepository.create(SupplyMother.random(owner).withEnabled(enabled).build(),
                UserId.of(owner.getId()), DEFAULT_COMMUNITY_ID);
    }

    private Supply createSupply(User owner) {
        return createSupplyRepository.create(SupplyMother.random(owner).build(), UserId.of(owner.getId()),
                DEFAULT_COMMUNITY_ID);
    }

    private UUID record(Supply supply, User user, boolean enabled, LocalDate effectiveDate) {
        return createRepository.create(new SupplyStatusChange.Builder()
                .withId(UUID.randomUUID())
                .withSupplyId(SupplyId.of(supply.getId()))
                .withEnabled(enabled)
                .withEffectiveDate(effectiveDate)
                .withChangedBy(UserId.of(user.getId()))
                .withChangedAt(SAME_INSTANT)
                .build()).getId();
    }
}
