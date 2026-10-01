package com.xdp.inv.utils;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductionInventoryUtilsTest {

    @Test
    void nonNegativeNormalizesNullAndNegativeValues() {
        assertEquals(BigDecimal.ZERO, ProductionInventoryUtils.nonNegative(null));
        assertEquals(BigDecimal.ZERO,
                ProductionInventoryUtils.nonNegative(new BigDecimal("-1.25")));
        assertEquals(new BigDecimal("2.50"),
                ProductionInventoryUtils.nonNegative(new BigDecimal("2.50")));
    }

    @Test
    void sameUnitIgnoresCaseAndOuterWhitespace() {
        assertTrue(ProductionInventoryUtils.sameUnit("  kg ", "KG"));
        assertFalse(ProductionInventoryUtils.sameUnit(null, "KG"));
        assertFalse(ProductionInventoryUtils.sameUnit("KG", ""));
        assertFalse(ProductionInventoryUtils.sameUnit("KG", "L"));
    }

    @Test
    void normalizeCodeUsesStableLocaleAndTrimsWhitespace() {
        assertEquals("PRO-001", ProductionInventoryUtils.normalizeCode("  pro-001 "));
        assertEquals(null, ProductionInventoryUtils.normalizeCode(null));
    }

    @Test
    void productionOrderLockKeyIsStableAndSeparatesScopes() {
        long first = ProductionInventoryUtils.productionOrderLockKey(137L, 100L);
        assertEquals(first,
                ProductionInventoryUtils.productionOrderLockKey(137L, 100L));
        assertNotEquals(first,
                ProductionInventoryUtils.productionOrderLockKey(137L, 101L));
        assertNotEquals(first,
                ProductionInventoryUtils.productionOrderLockKey(138L, 100L));
    }
}
