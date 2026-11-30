package org.lucoenergia.conluz.infrastructure.shared.db.influxdb;

import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;

import static org.assertj.core.api.Assertions.assertThat;

class InfluxQueryErrorsTest {

    private static final String CUPS = "ES0031000000000000ZZ0F";

    private final Supply supply = SupplyMother.random().withCode(CUPS).build();

    @Test
    void everyOccurrenceOfTheCupsIsMasked() {
        String error = "error parsing query: SELECT * FROM \"m\" WHERE cups = '" + CUPS + "' GROUP BY cups -- " + CUPS;

        assertThat(InfluxQueryErrors.maskCups(error, supply))
                .isEqualTo("error parsing query: SELECT * FROM \"m\" WHERE cups = '<cups>' GROUP BY cups -- <cups>");
    }

    @Test
    void anErrorWithoutTheCupsIsUnchanged() {
        assertThat(InfluxQueryErrors.maskCups("database not found: conluz", supply))
                .isEqualTo("database not found: conluz");
    }

    @Test
    void noErrorStaysNoError() {
        assertThat(InfluxQueryErrors.maskCups(null, supply)).isNull();
    }
}
