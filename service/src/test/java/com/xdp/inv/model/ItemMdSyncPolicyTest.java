package com.xdp.inv.model;

import com.xdp.inv.dto.md.ItemSyncRequest;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ItemMdSyncPolicyTest {

    private static final RequestContext CONTEXT = RequestContext.of(137L, "md-sync");

    @Test
    void partialMdSyncDoesNotOverwriteOmittedLotOrSerialPolicies() {
        Item item = Item.builder()
                .useManualLot(true)
                .serialRequired(true)
                .supplierSerialRequired(true)
                .systemSerial(false)
                .build();
        ItemSyncRequest request = ItemSyncRequest.builder().name("Tên mới").build();

        item.updateFrom(CONTEXT, request, Set.of("name"));

        assertThat(item.getUseManualLot()).isTrue();
        assertThat(item.getSerialRequired()).isTrue();
        assertThat(item.getSupplierSerialRequired()).isTrue();
        assertThat(item.getSystemSerial()).isFalse();
    }

    @Test
    void mdSyncUpdatesManualLotAndSerialPoliciesWhenFieldsAreProvided() {
        Item item = Item.builder()
                .useManualLot(false)
                .serialRequired(false)
                .supplierSerialRequired(false)
                .systemSerial(true)
                .build();
        ItemSyncRequest request = ItemSyncRequest.builder()
                .useManualLot(true)
                .serialRequired(true)
                .supplierSerialRequired(true)
                .systemSerial(true)
                .build();

        item.updateFrom(CONTEXT, request, Set.of(
                "useManualLot", "serialRequired",
                "supplierSerialRequired", "systemSerial"));

        assertThat(item.getUseManualLot()).isTrue();
        assertThat(item.getSerialRequired()).isTrue();
        assertThat(item.getSupplierSerialRequired()).isTrue();
        assertThat(item.getSystemSerial()).isFalse();
    }

    @Test
    void legacySystemSerialFieldCanSwitchPolicyBackToSystem() {
        Item item = Item.builder()
                .serialRequired(true)
                .supplierSerialRequired(true)
                .systemSerial(false)
                .build();
        ItemSyncRequest request = ItemSyncRequest.builder().systemSerial(true).build();

        item.updateFrom(CONTEXT, request, Set.of("systemSerial"));

        assertThat(item.getSupplierSerialRequired()).isFalse();
        assertThat(item.getSystemSerial()).isTrue();
    }

    @Test
    void mdCreateCanonicalizesSupplierAndSystemSerialFlags() {
        ItemSyncRequest request = ItemSyncRequest.builder()
                .id(10L)
                .serialRequired(true)
                .supplierSerialRequired(true)
                .systemSerial(true)
                .build();

        Item item = Item.of(CONTEXT, request);

        assertThat(item.getSerialRequired()).isTrue();
        assertThat(item.getSupplierSerialRequired()).isTrue();
        assertThat(item.getSystemSerial()).isFalse();
    }
}
