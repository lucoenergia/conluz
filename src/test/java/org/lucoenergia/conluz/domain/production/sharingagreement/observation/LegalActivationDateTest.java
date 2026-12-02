package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests of the legal activation date of Orden TED/1247/2021 (OBS-021), written from the rule and the acceptance
 * criteria of #658.
 */
class LegalActivationDateTest {

    @ParameterizedTest(name = "OBS-021 sent on {0}, in force by law from {1}")
    @DisplayName("OBS-021 a file sent from the 1st to the 10th is in force on the 1st of the next month, from the 11th on the 1st of the month after next")
    @CsvSource({
            "2024-04-01, 2024-05-01",
            "2024-04-06, 2024-05-01",
            "2024-04-10, 2024-05-01",
            "2024-04-11, 2024-06-01",
            "2024-04-30, 2024-06-01",
            "2024-12-05, 2025-01-01",
            "2024-12-11, 2025-02-01",
            "2024-11-12, 2025-01-01"
    })
    void legalActivationDate(LocalDate sentOn, LocalDate expected) {
        assertThat(LegalActivationDate.of(sentOn)).isEqualTo(expected);
    }

    @Test
    @DisplayName("OBS-021 an agreement without a sent date has no legal activation date")
    void noSentDateHasNone() {
        assertThat(LegalActivationDate.of(null)).isNull();
        assertThat(new ObservedAgreement(null, "A", null, null, null).legalActivationDate()).isNull();
    }
}
