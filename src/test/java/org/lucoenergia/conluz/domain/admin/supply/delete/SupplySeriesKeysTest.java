package org.lucoenergia.conluz.domain.admin.supply.delete;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.shared.SupplyId;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SupplySeriesKeysTest {

    private static final SupplyId ID = SupplyId.of(UUID.randomUUID());

    @Test
    @DisplayName("SUP-022 a 20- or 22-character code has the upper-cased first 20 characters as its root")
    void aCupsHasItsShortFormAsRoot() {
        SupplySeriesKeys shortCode = new SupplySeriesKeys(ID, "es0021000000000001ab", null);
        SupplySeriesKeys fullCode = new SupplySeriesKeys(ID, "ES0021000000000001AB1P", null);

        assertTrue(shortCode.hasCupsForms());
        assertEquals("ES0021000000000001AB", shortCode.cupsRoot());
        assertTrue(fullCode.hasCupsForms());
        assertEquals("ES0021000000000001AB", fullCode.cupsRoot());
    }

    @Test
    @DisplayName("SUP-022 a code of another length, stored before SUP-006, is its own root")
    void aLegacyCodeIsItsOwnRoot() {
        SupplySeriesKeys legacy = new SupplySeriesKeys(ID, "es0021000000000001ab0", null);

        assertFalse(legacy.hasCupsForms());
        assertEquals("ES0021000000000001AB0", legacy.cupsRoot());
    }

    @Test
    void aBlankPrefixIsNoPrefix() {
        SupplySeriesKeys keys = new SupplySeriesKeys(ID, "ES0021000000000001AB", " ");

        assertNull(keys.prefix());
        assertFalse(keys.hasPrefix());
    }
}
