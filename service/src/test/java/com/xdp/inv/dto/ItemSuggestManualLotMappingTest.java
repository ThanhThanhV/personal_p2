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

        ItemDTO result = ItemDTO.toDTO(response);

        assertThat(result.getUseManualLot()).isTrue();
    }

    @Test
    void mapsMissingManualLotFlagToFalseForBackwardCompatibility() {
        ItemSuggestResponse response = mock(ItemSuggestResponse.class);

        ItemDTO result = ItemDTO.toDTO(response);

        assertThat(result.getUseManualLot()).isFalse();
    }
}
