package com.xdp.inv.model;

import com.fasterxml.jackson.databind.ObjectMapper;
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
                .serialSupplierRequired(true)
                .build();
        ItemSyncRequest request = ItemSyncRequest.builder().name("Tên mới").build();

        item.updateFrom(CONTEXT, request, Set.of("name"));

        assertThat(item.getUseManualLot()).isTrue();
        assertThat(item.getSerialRequired()).isTrue();
        assertThat(item.getSerialSupplierRequired()).isTrue();
    }

    @Test
    void mdSyncUpdatesManualLotAndSerialPoliciesWhenFieldsAreProvided() {
        Item item = Item.builder()
                .useManualLot(false)
                .serialRequired(false)
                .serialSupplierRequired(false)
                .build();
        ItemSyncRequest request = ItemSyncRequest.builder()
                .useManualLot(true)
                .serialRequired(true)
                .serialSupplierRequired(true)
                .build();

        item.updateFrom(CONTEXT, request, Set.of(
                "useManualLot", "serialRequired",
                "serialSupplierRequired"));

        assertThat(item.getUseManualLot()).isTrue();
        assertThat(item.getSerialRequired()).isTrue();
        assertThat(item.getSerialSupplierRequired()).isTrue();
    }

    @Test
    void supplierFlagCanSwitchPolicyBackToSystemGenerated() {
        Item item = Item.builder()
                .serialRequired(true)
                .serialSupplierRequired(true)
                .build();
        ItemSyncRequest request = ItemSyncRequest.builder().serialSupplierRequired(false).build();

        item.updateFrom(CONTEXT, request, Set.of("serialSupplierRequired"));

        assertThat(item.getSerialSupplierRequired()).isFalse();
    }

    @Test
    void disablingSerialThroughPartialMdPatchAlsoClearsSupplierRequirement() {
        Item item = Item.builder()
                .serialRequired(true)
                .serialSupplierRequired(true)
                .build();
        ItemSyncRequest request = ItemSyncRequest.builder().serialRequired(false).build();

        item.updateFrom(CONTEXT, request, Set.of("serialRequired"));

        assertThat(item.getSerialRequired()).isFalse();
        assertThat(item.getSerialSupplierRequired()).isFalse();
    }

    @Test
    void mdCreateKeepsTheTwoCanonicalSerialFlags() {
        ItemSyncRequest request = ItemSyncRequest.builder()
                .id(10L)
                .serialRequired(true)
                .serialSupplierRequired(true)
                .build();

        Item item = Item.of(CONTEXT, request);

        assertThat(item.getSerialRequired()).isTrue();
        assertThat(item.getSerialSupplierRequired()).isTrue();
    }

    @Test
    void mdPayloadAcceptsLegacySupplierFieldAsInputAlias() throws Exception {
        ItemSyncRequest request = new ObjectMapper().readValue(
                "{\"supplierSerialRequired\":true}", ItemSyncRequest.class);

        assertThat(request.getSerialSupplierRequired()).isTrue();
    }
}
