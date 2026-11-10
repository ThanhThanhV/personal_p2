package com.xdp.inv.dto;

import com.xdp.scm_inv.sdk.dto.response.ItemStockUnitsResponse;
import com.xdp.scm_inv.sdk.dto.response.ItemSuggestResponse;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ItemSuggestManualLotMappingTest {

    @Test
    void mapsManualLotFlagFromSuggestProjectionToItemDto() {
        ItemSuggestResponse response = mock(ItemSuggestResponse.class);
        when(response.getUseManualLot()).thenReturn(true);
        when(response.getLotManaged()).thenReturn(true);
        when(response.getSerialRequired()).thenReturn(true);
        when(response.getSerialSupplierRequired()).thenReturn(true);

        ItemStockUnitsResponse result = ItemStockUnitsResponse.from(response);

        assertThat(result.getUseManualLot()).isTrue();
        assertThat(result.getLotManaged()).isTrue();
        assertThat(result.getSerialRequired()).isTrue();
        assertThat(result.getSerialSupplierRequired()).isTrue();
    }

    @Test
    void mapsMissingManualLotFlagToFalseForBackwardCompatibility() {
        ItemSuggestResponse response = mock(ItemSuggestResponse.class);

        ItemStockUnitsResponse result = ItemStockUnitsResponse.from(response);

        assertThat(result.getUseManualLot()).isFalse();
        assertThat(result.getLotManaged()).isFalse();
        assertThat(result.getSerialRequired()).isFalse();
        assertThat(result.getSerialSupplierRequired()).isFalse();
    }
}
