/**
package com.xdp.scm_inv.sdk.client;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.api.SharedItemPackagingAPI;
import com.xdp.scm_inv.sdk.cache.AnnotationCacheService;
import com.xdp.scm_inv.sdk.dto.ItemPackagingDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Cache client quy cách đóng gói theo ID và barcode.
 *
 * @deprecated Legacy cache client scheduled for phased removal. Use the corresponding
 * Inventory service for local reads or {@link SharedItemPackagingAPI} for remote calls.
 * /
@Service
@RequiredArgsConstructor
@Deprecated(since = "2026-10", forRemoval = true)
public class ItemPackagingClient extends AnnotationCacheService<Long, ItemPackagingDTO> {

    private static final String CACHE_PREFIX = "scm:inventory:item-packaging";
    private static final String BARCODE_INDEX = "barcode";

    private final SharedItemPackagingAPI sharedItemPackagingAPI;

    @Override
    public String getPrefix() {
        return CACHE_PREFIX;
    }

    @Override
    protected Class<ItemPackagingDTO> getDtoClass() {
        return ItemPackagingDTO.class;
    }

    @Override
    protected List<ItemPackagingDTO> fetchByIds(RequestContext context, Set<Long> ids) {
        List<ItemPackagingDTO> result = sharedItemPackagingAPI.getByIds(context, ids);
        return result == null ? Collections.emptyList() : result;
    }

    @Override
    protected List<ItemPackagingDTO> fetchByIndex(
            RequestContext context,
            String indexName,
            Set<?> keys
    ) {
        if (!BARCODE_INDEX.equals(indexName)) {
            throw new IllegalArgumentException("Unknown ItemPackaging cache index: " + indexName);
        }

        @SuppressWarnings("unchecked")
        Set<String> barcodes = (Set<String>) keys;
        List<ItemPackagingDTO> result =
                sharedItemPackagingAPI.findActiveByBarcodes(context, barcodes);

        return result == null ? Collections.emptyList() : result;
    }

    public ItemPackagingDTO getActiveByBarcode(RequestContext context, String barcode) {
        return getByIndex(context, BARCODE_INDEX, barcode)
                .stream()
                .findFirst()
                .orElse(null);
    }
}
*/
