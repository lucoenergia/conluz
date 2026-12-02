package org.lucoenergia.conluz.infrastructure.shared;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CommittedDataGuardTest {

    @Test
    void nothingChangedIsNoLeak() {
        Map<String, Long> counts = Map.of("supplies", 3L, "influx datadis_consumption_kwh", 2L);

        assertEquals(List.of(), CommittedDataGuard.leaks(counts, counts));
    }

    @Test
    void everyChangedCountIsALeak_inNameOrder() {
        assertEquals(List.of("influx omie_prices_kwh: 0 -> 1", "plants: 2 -> 1", "supplies: 3 -> 5"),
                CommittedDataGuard.leaks(
                        Map.of("supplies", 3L, "plants", 2L),
                        Map.of("supplies", 5L, "plants", 1L, "influx omie_prices_kwh", 1L)));
    }

    @Test
    void theUsersMembershipsAndCommunitiesTheLoginHelpersCreateAreLeftInPlace() {
        assertEquals(List.of(), CommittedDataGuard.leaks(
                Map.of("users", 1L, "community_memberships", 1L, "communities", 1L),
                Map.of("users", 4L, "community_memberships", 3L, "communities", 2L)));
    }

    @Test
    void aCommittedDefaultPlatformAdminIsALeak_althoughUsersAreLeftInPlace() {
        assertEquals(List.of(CommittedDataGuard.DEFAULT_PLATFORM_ADMIN + ": 0 -> 1"), CommittedDataGuard.leaks(
                Map.of("users", 1L, CommittedDataGuard.DEFAULT_PLATFORM_ADMIN, 0L),
                Map.of("users", 2L, CommittedDataGuard.DEFAULT_PLATFORM_ADMIN, 1L)));
    }
}
