package com.xdp.inv.dto;

import com.xdp.scm_inv.sdk.dto.ItemDTO;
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
        when(response.getSupplierSerialRequired()).thenReturn(true);
        when(response.getSystemSerial()).thenReturn(false);

        ItemDTO result = ItemDTO.toDTO(response);

        assertThat(result.getUseManualLot()).isTrue();
        assertThat(result.getLotManaged()).isTrue();
        assertThat(result.getSerialRequired()).isTrue();
        assertThat(result.getSupplierSerialRequired()).isTrue();
        assertThat(result.getSystemSerial()).isFalse();
    }

    @Test
    void mapsMissingManualLotFlagToFalseForBackwardCompatibility() {
        ItemSuggestResponse response = mock(ItemSuggestResponse.class);
        when(response.getSystemSerial()).thenReturn(null);

        ItemDTO result = ItemDTO.toDTO(response);

        assertThat(result.getUseManualLot()).isFalse();
        assertThat(result.getLotManaged()).isFalse();
        assertThat(result.getSerialRequired()).isFalse();
        assertThat(result.getSupplierSerialRequired()).isFalse();
        assertThat(result.getSystemSerial()).isTrue();
    }
}
