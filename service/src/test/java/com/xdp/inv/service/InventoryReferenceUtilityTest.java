package com.xdp.inv.service;

import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static com.xdp.scm_inv.sdk.utils.CommonUtils.hasWarehouseLocation;
import static com.xdp.scm_inv.sdk.utils.CommonUtils.locationLabel;
import static com.xdp.scm_inv.sdk.utils.CommonUtils.warehouseLabel;
import static com.xdp.scm_inv.sdk.utils.StringUtils.displayCodeAndName;
import static com.xdp.scm_inv.sdk.utils.StringUtils.displayOrPlaceholder;
import static org.assertj.core.api.Assertions.assertThat;

class InventoryReferenceUtilityTest {
    @Test
    void storageReferencesPreserveWarehouseAliasesAndNeverDiscardAnExplicitLocationId() {
        assertThat(hasWarehouseLocation(null, null, "WH-A")).isFalse();
        assertThat(hasWarehouseLocation(null, "  ", "WH-A")).isFalse();
        assertThat(hasWarehouseLocation(null, "WH-A", "WH-A")).isFalse();
        assertThat(hasWarehouseLocation(null, "LOC-A", "WH-A")).isTrue();
        assertThat(hasWarehouseLocation(40L, "WH-A", "WH-A")).isTrue();
    }

    @Test
    void errorLabelsUseTheSamePlaceholderWithoutChangingBusinessCodes() {
        assertThat(displayOrPlaceholder("  ")).isEqualTo("—");
        assertThat(displayOrPlaceholder(" WH-A ")).isEqualTo(" WH-A ");
        assertThat(displayCodeAndName("HH-001", "Thép tấm")).isEqualTo("HH-001 - Thép tấm");
        assertThat(warehouseLabel(null)).isEqualTo("—");
        assertThat(warehouseLabel(WarehouseDTO.builder().code("WH-A").name("Kho A").build()))
                .isEqualTo("WH-A - Kho A");
        assertThat(locationLabel(null, Map.of())).isEqualTo("—");
        assertThat(locationLabel(40L, null)).isEqualTo("?");
        assertThat(locationLabel(40L, Map.of(40L,
                WarehouseLocationDTO.builder().id(40L).code("LOC-A").name("Vị trí A").build())))
                .isEqualTo("LOC-A - Vị trí A");
    }
}
