package org.lucoenergia.conluz.infrastructure.production.sharingagreement.observation;

import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.production.sharingagreement.observation.ObservedSupply;
import org.lucoenergia.conluz.domain.production.sharingagreement.observation.UnallocatedSupplyShare;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class UnallocatedSupplyResponseTest {

    @Test
    void mapsEveryFieldOfTheSupplyShare() {
        ObservedSupply supply = new ObservedSupply(UUID.randomUUID(), "S1", "Supply S1");

        UnallocatedSupplyResponse response = new UnallocatedSupplyResponse(
                new UnallocatedSupplyShare(supply, new BigDecimal("0.033333"), 0.0123, -0.0042, 12));

        assertThat(response.getSupply().getId()).isEqualTo(supply.id());
        assertThat(response.getSupply().getCode()).isEqualTo("S1");
        assertThat(response.getSupply().getName()).isEqualTo("Supply S1");
        assertThat(response.getRegisteredBeta()).isEqualTo(new BigDecimal("0.033333"));
        assertThat(response.getShareWithoutData()).isEqualTo(0.0123);
        assertThat(response.getDeviation()).isEqualTo(-0.0042);
        assertThat(response.getDaysWithoutData()).isEqualTo(12);
    }
}
