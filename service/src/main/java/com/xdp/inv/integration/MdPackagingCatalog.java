package com.xdp.inv.integration;

import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemPackagingDTO;
import com.xdp.md.sdk.dto.request.ItemRequests.DetailKeysRequest;
import com.xdp.md.sdk.shared.ItemSharedService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Nạp quy cách trực tiếp từ MD theo Item, ID quy cách hoặc barcode, không đọc bảng danh mục Inventory. */
@Service
@RequiredArgsConstructor
public class MdPackagingCatalog {
    private static final int BATCH_SIZE = 500;
    private final ItemSharedService itemSharedService;

    public Map<Long, ItemPackagingDTO> resolve(
            RequestContext context, Set<Long> itemIds, Set<Long> ids, Set<String> barcodes) {
        Map<Long, ItemPackagingDTO> result = new HashMap<>();
        List<Long> parents = new ArrayList<>(itemIds);
        for (int start = 0; start < parents.size(); start += BATCH_SIZE) {
            Set<Long> batch = new HashSet<>(parents.subList(start, Math.min(start + BATCH_SIZE, parents.size())));
            itemSharedService.findPackagingMapByItemIds(context.getCompanyId(), context.getRequester(), batch)
                    .values().forEach(rows -> rows.forEach(row -> result.put(row.getId(), row)));
        }
        List<Long> keys = new ArrayList<>(ids);
        for (int start = 0; start < keys.size(); start += BATCH_SIZE) {
            DetailKeysRequest input = new DetailKeysRequest(
                    new HashSet<>(keys.subList(start, Math.min(start + BATCH_SIZE, keys.size()))),
                    Set.of(), Set.of(), null);
            itemSharedService.packagingRowsV2(context.getCompanyId(), context.getRequester(), input)
                    .forEach(row -> result.put(row.getId(), row));
        }
        List<String> barcodeKeys = new ArrayList<>(barcodes);
        for (int start = 0; start < barcodeKeys.size(); start += BATCH_SIZE) {
            DetailKeysRequest input = new DetailKeysRequest(Set.of(), Set.of(),
                    new HashSet<>(barcodeKeys.subList(start, Math.min(start + BATCH_SIZE, barcodeKeys.size()))), 1);
            itemSharedService.packagingRowsV2(context.getCompanyId(), context.getRequester(), input)
                    .forEach(row -> result.put(row.getId(), row));
        }
        return result;
    }
}
