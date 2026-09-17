package com.xdp.inv.dto.response;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ItemTransactionResponseDTOManualLotTest {

    @Test
    void autoTransactionReturnsActualLotWithoutCatalogSelection() {
        ItemTransactionResponse source = mock(ItemTransactionResponse.class);
        when(source.getLotId()).thenReturn(801L);
        when(source.getLotCode()).thenReturn("AUTO-202609-001");
        when(source.getUseManualLot()).thenReturn(false);
        when(source.getSelectedLotCatalogId()).thenReturn(null);
        when(source.getSelectedLotCatalogCode()).thenReturn(null);

        ItemTransactionResponseDTO result = ItemTransactionResponseDTO.of(source);

        assertThat(result.getLotId()).isEqualTo(801L);
        assertThat(result.getLotCode()).isEqualTo("AUTO-202609-001");
        assertThat(result.getUseManualLot()).isFalse();
        assertThat(result.getSelectedLotCatalogId()).isNull();
        assertThat(result.getSelectedLotCatalogCode()).isNull();
    }

    @Test
    void manualDraftReturnsCatalogSelectionBeforeLotMasterExists() {
        ItemTransactionResponse source = mock(ItemTransactionResponse.class);
        when(source.getLotId()).thenReturn(null);
        when(source.getLotCode()).thenReturn(null);
        when(source.getUseManualLot()).thenReturn(true);
        when(source.getSelectedLotCatalogId()).thenReturn(501L);
        when(source.getSelectedLotCatalogCode()).thenReturn("LOT-MANUAL-09");

        ItemTransactionResponseDTO result = ItemTransactionResponseDTO.of(source);

        assertThat(result.getLotId()).isNull();
        assertThat(result.getLotCode()).isNull();
        assertThat(result.getUseManualLot()).isTrue();
        assertThat(result.getSelectedLotCatalogId()).isEqualTo(501L);
        assertThat(result.getSelectedLotCatalogCode()).isEqualTo("LOT-MANUAL-09");
    }

    @Test
    void approvedManualTransactionReturnsBothActualLotAndCatalogSelection() {
        ItemTransactionResponse source = mock(ItemTransactionResponse.class);
        when(source.getLotId()).thenReturn(901L);
        when(source.getLotCode()).thenReturn("LOT-MANUAL-09");
        when(source.getUseManualLot()).thenReturn(true);
        when(source.getSelectedLotCatalogId()).thenReturn(501L);
        when(source.getSelectedLotCatalogCode()).thenReturn("LOT-MANUAL-09");

        ItemTransactionResponseDTO result = ItemTransactionResponseDTO.of(source);

        assertThat(result.getLotId()).isEqualTo(901L);
        assertThat(result.getLotCode()).isEqualTo("LOT-MANUAL-09");
        assertThat(result.getUseManualLot()).isTrue();
        assertThat(result.getSelectedLotCatalogId()).isEqualTo(501L);
        assertThat(result.getSelectedLotCatalogCode()).isEqualTo("LOT-MANUAL-09");
    }

    @Test
    void transactionReturnsItemSerialPolicyForTheUi() {
        ItemTransactionResponse source = mock(ItemTransactionResponse.class);
        when(source.getItemSerialRequired()).thenReturn(true);
        when(source.getItemSupplierSerialRequired()).thenReturn(true);
        when(source.getItemSystemSerial()).thenReturn(false);

        ItemTransactionResponseDTO result = ItemTransactionResponseDTO.of(source);

        assertThat(result.getItemSerialRequired()).isTrue();
        assertThat(result.getItemSupplierSerialRequired()).isTrue();
        assertThat(result.getItemSystemSerial()).isFalse();
    }

    @Test
    void missingItemSerialPolicyUsesBackwardCompatibleDefaults() {
        ItemTransactionResponse source = mock(ItemTransactionResponse.class);
        when(source.getItemSystemSerial()).thenReturn(null);

        ItemTransactionResponseDTO result = ItemTransactionResponseDTO.of(source);

        assertThat(result.getItemSerialRequired()).isFalse();
        assertThat(result.getItemSupplierSerialRequired()).isFalse();
        assertThat(result.getItemSystemSerial()).isTrue();
    }
}
