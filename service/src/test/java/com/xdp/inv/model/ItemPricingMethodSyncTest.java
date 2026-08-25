package com.xdp.inv.model;

import com.xdp.inv.dto.md.ItemSyncRequest;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ItemPricingMethodSyncTest {

    @Test
    void syncUpdatesPricingMethodWhenFieldIsProvided() {
        Item item = Item.builder()
                .pricingMethod("FIFO")
                .build();
        ItemSyncRequest request = ItemSyncRequest.builder()
                .pricingMethod("MOVING_AVERAGE")
                .build();

        boolean changed = item.updateFrom(
                RequestContext.of(10L, "md-sync"), request, Set.of("pricingMethod"));

        assertThat(changed).isTrue();
        assertThat(item.getPricingMethod()).isEqualTo("MOVING_AVERAGE");
    }

    @Test
    void syncKeepsPricingMethodWhenFieldIsAbsent() {
        Item item = Item.builder()
                .pricingMethod("FIFO")
                .build();
        ItemSyncRequest request = ItemSyncRequest.builder()
                .pricingMethod("MOVING_AVERAGE")
                .build();

        boolean changed = item.updateFrom(
                RequestContext.of(10L, "md-sync"), request, Set.of("description"));

        assertThat(changed).isFalse();
        assertThat(item.getPricingMethod()).isEqualTo("FIFO");
    }
}
