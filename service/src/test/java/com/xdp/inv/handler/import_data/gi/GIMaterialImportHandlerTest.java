package com.xdp.inv.handler.import_data.gi;

import com.xdp.inv.handler.import_data.material.ProductionMaterialImportValidator;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class GIMaterialImportHandlerTest {

    private final GIMaterialImportHandler handler = new GIMaterialImportHandler(
            mock(ProductionMaterialImportValidator.class));

    @Test
    void acceptsOnlyGiMaterialMasterDataType() {
        assertThat(handler.supportsImportTransType("GI-MATERIAL", "GI")).isTrue();
        assertThat(handler.supportsImportTransType("GI-SO", "GI")).isFalse();
        assertThat(handler.supportsImportTransType("GI", "GI")).isFalse();
    }
}
