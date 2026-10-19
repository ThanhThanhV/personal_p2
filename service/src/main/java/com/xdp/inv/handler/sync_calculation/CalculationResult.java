package com.xdp.inv.handler.sync_calculation;

import com.xdp.inv.model.LotCatalog;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.inv.service.ManualLotReceiptResolver.PendingBinding;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.*;

/**
 * Kết quả tính trong bộ nhớ chuyển sang bước ghi batch của giao dịch kho.
 * Với GR lô thủ công, catalog mới/ngày bổ sung và binding được gom riêng để ghi
 * trước master; lots giữ số dư cuối, lotHistories/lotTransactions giữ biến động từng dòng.
 */
@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CalculationResult {

    @Builder.Default
    Map<String, Object> validate = new HashMap<>();

    @Builder.Default
    List<ItemWarehouseDTO> itemWarehouses = new ArrayList<>();

    @Builder.Default
    List<ItemWarehouseAllocationDTO> itemWarehouseAllocations = new ArrayList<>();

    @Builder.Default
    List<ItemWarehouseHistoryDTO> itemWarehouseHistories = new ArrayList<>();

    @Builder.Default
    List<ItemSiteDTO> itemSites = new ArrayList<>();

    @Builder.Default
    List<ItemSiteHistoryDTO> itemSiteHistories = new ArrayList<>();

    @Builder.Default
    List<LotMasterDTO> lots = new ArrayList<>();

    // Binding đã khử trùng theo catalog, kèm cờ insert/update để ghi trước master.
    @Builder.Default
    List<PendingBinding> lotBindings = new ArrayList<>();

    // Catalog kho tự tạo cho GR-PO auto; chỉ insert khi toàn bộ phép tính đã thành công.
    @Builder.Default
    List<LotCatalog> receiptCatalogInserts = new ArrayList<>();

    // Ngày thiếu được bổ sung cho catalog cũ chưa dùng, giữ version để kiểm tra xung đột.
    @Builder.Default
    List<LotCatalog> receiptCatalogUpdates = new ArrayList<>();

    @Builder.Default
    List<LotHistoryDTO> lotHistories = new ArrayList<>();

    @Builder.Default
    List<LotTransactionDTO> lotTransactions = new ArrayList<>();

    @Builder.Default
    List<InvTransactionDTO> invTransactions = new ArrayList<>();

    @Builder.Default
    List<InvAccountingDTO> invAccountings = new ArrayList<>();

    @Builder.Default
    Map<Long, ItemWarehouseAllocationDTO> giAllocationMap = new HashMap<>();

    @Builder.Default
    Map<Long, List<ItemWarehouseAllocationDTO>> giAllocationGroupMap = new HashMap<>();

    @Builder.Default
    Map<Long, ItemWarehouseAllocationDTO> doAllocationMap = new HashMap<>();

    @Builder.Default
    Map<Long, ItemWarehouseAllocationDTO> soAllocationMap = new HashMap<>();

    @Builder.Default
    Set<String> refHeaderCodes = new HashSet<>();

}
