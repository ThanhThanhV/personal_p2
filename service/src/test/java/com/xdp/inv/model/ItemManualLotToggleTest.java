package com.xdp.inv.model;

import com.xdp.inv.dto.md.ItemSyncRequest;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ItemManualLotToggleTest {

    @Test
    void apiUpdateCanToggleManualLotWithoutChangingTransferLotManaged() {
        Item item = Item.builder().lotManaged(true).useManualLot(false).build();
        ItemRequest request = ItemRequest.builder().lotManaged(true).useManualLot(true).build();

        item.update(RequestContext.of(1L, "tester"), request);

        assertThat(item.getUseManualLot()).isTrue();
        assertThat(item.getLotManaged()).isTrue();
    }

    @Test
    void partialMdSyncWithoutManualFlagPreservesCurrentValue() {
        Item item = Item.builder().name("Old").lotManaged(true).useManualLot(true).build();
        ItemSyncRequest patch = ItemSyncRequest.builder().name("New").build();

        item.updateFrom(RequestContext.of(1L, "tester"), patch, Set.of("name"));

        assertThat(item.getName()).isEqualTo("New");
        assertThat(item.getUseManualLot()).isTrue();
        assertThat(item.getLotManaged()).isTrue();
    }

    @Test
    void partialMdSyncCanToggleOnlyManualFlag() {
        Item item = Item.builder().lotManaged(true).useManualLot(true).build();
        ItemSyncRequest patch = ItemSyncRequest.builder().useManualLot(false).build();

        item.updateFrom(RequestContext.of(1L, "tester"), patch, Set.of("useManualLot"));

        assertThat(item.getUseManualLot()).isFalse();
        assertThat(item.getLotManaged()).isTrue();
    }
}
