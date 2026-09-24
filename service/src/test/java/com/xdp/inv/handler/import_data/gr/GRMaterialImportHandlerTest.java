package com.xdp.inv.handler.import_data.gr;

import com.xdp.inv.handler.import_data.material.ProductionMaterialImportValidator;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class GRMaterialImportHandlerTest {

    private final GRMaterialImportHandler handler = new GRMaterialImportHandler(
            mock(ProductionMaterialImportValidator.class));

    @Test
    void acceptsOnlyGrMaterialMasterDataType() {
        assertThat(handler.supportsImportTransType("GR-MATERIAL", "GR")).isTrue();
        assertThat(handler.supportsImportTransType("GR-PO", "GR")).isFalse();
        assertThat(handler.supportsImportTransType("GR", "GR")).isFalse();
    }
}
