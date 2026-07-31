package com.xdp.inv.model;

import com.xdp.inv.dto.md.ItemSyncRequest;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ItemSyncTest {

    @Test
    void mdUpdateCannotOverwriteInventoryOwnedFields() {
        Item item = existingItem();
        ItemSyncRequest request = ItemSyncRequest.builder()
                .code("MD-CHANGED-CODE")
                .sku("MD-CHANGED-SKU")
                .name("New name")
                .unit(null)
                .stock(false)
                .goodsTypeId(null)
                .goodsGroupId(null)
                .pricingMethod("LIFO")
                .netWeight(99D)
                .build();

        boolean changed = item.updateFrom(
                RequestContext.of(10L, "md-sync"),
                request,
                Set.of(
                        "code", "sku", "name", "unit", "stock", "goodsTypeId",
                        "goodsGroupId", "pricingMethod", "netWeight"
                )
        );

        assertThat(changed).isTrue();
        assertThat(item.getCode()).isEqualTo("ITEM-01");
        assertThat(item.getSku()).isEqualTo("ITEM-01");
        assertThat(item.getName()).isEqualTo("New name");
        assertThat(item.getDescription()).isEqualTo("Local description");
        assertThat(item.getUnit()).isEqualTo("EA");
        assertThat(item.getGoodsTypeId()).isEqualTo(200L);
        assertThat(item.getGoodsGroupId()).isEqualTo(300L);
        assertThat(item.getStock()).isTrue();
        assertThat(item.getPricingMethod()).isEqualTo("FIFO");
        assertThat(item.getNetWeight()).isEqualTo(10D);
        assertThat(item.getStatus()).isZero();
    }

    @Test
    void explicitNullClearsField() {
        Item item = existingItem();
        ItemSyncRequest request = ItemSyncRequest.builder().build();

        boolean changed = item.updateFrom(
                RequestContext.of(10L, "md-sync"),
                request,
                Set.of("description")
        );

        assertThat(changed).isTrue();
        assertThat(item.getDescription()).isNull();
        assertThat(item.getUnit()).isEqualTo("EA");
    }

    @Test
    void identicalPayloadDoesNotUpdateAuditFields() {
        Item item = existingItem();
        String previousUpdateBy = item.getUpdateBy();
        ItemSyncRequest request = ItemSyncRequest.builder()
                .name(item.getName())
                .build();

        boolean changed = item.updateFrom(
                RequestContext.of(10L, "md-sync"),
                request,
                Set.of("name")
        );

        assertThat(changed).isFalse();
        assertThat(item.getUpdateBy()).isEqualTo(previousUpdateBy);
    }

    private static Item existingItem() {
        return Item.builder()
                .id(100L)
                .companyId(10L)
                .code("ITEM-01")
                .sku("ITEM-01")
                .name("Old name")
                .description("Local description")
                .unit("EA")
                .goodsTypeId(200L)
                .goodsGroupId(300L)
                .stock(true)
                .pricingMethod("FIFO")
                .netWeight(10D)
                .status(0)
                .updateBy("local-user")
                .build();
    }
}
