package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class UnallocatedSupplyShareTest {

    @Test
    @DisplayName("OBS-023 the order puts the largest |shareWithoutData − deviation| first, whatever its sign, then the CUPS, then the id")
    void orderByPartThenCodeThenId() {
        UUID lower = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID higher = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UnallocatedSupplyShare received = share(UUID.randomUUID(), "S3", 0, 0.3);
        UnallocatedSupplyShare withoutData = share(UUID.randomUUID(), "S4", 0.2, 0);
        UnallocatedSupplyShare missed = share(UUID.randomUUID(), "S2", 0.05, -0.2);
        UnallocatedSupplyShare tieByCode = share(UUID.randomUUID(), "S1", 0.2, 0);
        UnallocatedSupplyShare tieByIdHigher = share(higher, "S5", 0, 0);
        UnallocatedSupplyShare tieByIdLower = share(lower, "S5", 0, 0);
        List<UnallocatedSupplyShare> shares = new ArrayList<>(
                List.of(tieByIdHigher, withoutData, tieByIdLower, missed, received, tieByCode));

        shares.sort(UnallocatedSupplyShare.ORDER);

        assertThat(shares).containsExactly(received, missed, tieByCode, withoutData, tieByIdLower, tieByIdHigher);
    }

    private static UnallocatedSupplyShare share(UUID id, String code, double shareWithoutData, double deviation) {
        return new UnallocatedSupplyShare(new ObservedSupply(id, code, "Supply " + code), BigDecimal.ZERO,
                shareWithoutData, deviation, 0);
    }
}
