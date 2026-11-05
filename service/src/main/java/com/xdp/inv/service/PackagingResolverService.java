package com.xdp.inv.service;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemPackagingDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.integration.MdPackagingCatalog;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.Constants;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Xác định quy cách đóng gói cho dòng giao dịch nhập tay hoặc quét barcode.
 *
 * <p>Thứ tự ưu tiên: ID do FE chọn, barcode, default theo nghiệp vụ,
 * quy cách duy nhất theo Item + UOM, cuối cùng là không gắn quy cách.</p>
 */
@Service
@RequiredArgsConstructor
public class PackagingResolverService {

    private final MdPackagingCatalog mdPackagingCatalog;

    public Snapshot prepare(RequestContext context, List<? extends BaseTransactionDTO> rows,
                            RefTransactionResponse references) {
        Set<Long> itemIds = new HashSet<>();
        Set<Long> ids = new HashSet<>();
        Set<String> barcodes = new HashSet<>();
        for (BaseTransactionDTO row : rows) {
            if (row instanceof InvTransactionDTO transaction) {
                ItemDTO item = ValidateUtils.resolveByCodeThenId(
                        transaction.getItemCode(), transaction.getItemId(),
                        references.getItemDTOMap(), references.getItemDTOByIdMap());
                if (item != null && item.getId() != null) {
                    itemIds.add(item.getId());
                }
                if (transaction.getItemPackagingId() != null) {
                    ids.add(transaction.getItemPackagingId());
                } else if (ObjectUtils.isNotEmpty(transaction.getPackagingBarcode())) {
                    barcodes.add(transaction.getPackagingBarcode());
                }
            }
        }
        Map<Long, ItemPackagingDTO> byId = mdPackagingCatalog.resolve(context, itemIds, ids, barcodes);
        Map<String, ItemPackagingDTO> byBarcode = new HashMap<>();
        Map<Long, List<ItemPackagingDTO>> byItem = new HashMap<>();
        for (ItemPackagingDTO dto : byId.values()) {
            if (Objects.equals(Constants.ENTITY_ACTIVE, dto.getStatus())) {
                if (dto.getBarcode() != null) {
                    byBarcode.put(dto.getBarcode(), dto);
                }
                byItem.computeIfAbsent(dto.getItemId(), ignored -> new ArrayList<>()).add(dto);
            }
        }
        return new Snapshot(byId, byBarcode, byItem);
    }

    public record Snapshot(Map<Long, ItemPackagingDTO> byId, Map<String, ItemPackagingDTO> byBarcode,
                           Map<Long, List<ItemPackagingDTO>> byItem) {
        public static Snapshot empty() {
            return new Snapshot(Map.of(), Map.of(), Map.of());
        }
    }

    /**
     * Chuẩn hóa snapshot packaging trực tiếp trên DTO.
     *
     * @return null nếu hợp lệ; trả ValidationCode nếu dữ liệu packaging được truyền nhưng không hợp lệ.
     */
    public ApplicationConstants.ValidationCode resolve(
            String transaction,
            InvTransactionDTO dto,
            Snapshot snapshot
    ) {
        if (ObjectUtils.isEmpty(dto.getItemCode()) || ObjectUtils.isEmpty(dto.getUnit())) {
            clear(dto);
            return null;
        }

        ItemPackagingDTO packaging;
        ApplicationConstants.PackagingSelectionSource source;

        if (dto.getItemPackagingId() != null) {
            packaging = snapshot.byId().get(dto.getItemPackagingId());
            source = ApplicationConstants.PackagingSelectionSource.MANUAL;
        } else if (ObjectUtils.isNotEmpty(dto.getPackagingBarcode())) {
            packaging = snapshot.byBarcode().get(dto.getPackagingBarcode());
            source = ApplicationConstants.PackagingSelectionSource.BARCODE;
        } else {
            List<ItemPackagingDTO> candidates = dto.getItemId() == null ? List.of()
                    : snapshot.byItem().getOrDefault(dto.getItemId(), List.of()).stream()
                            .filter(candidate -> dto.getUnit().equalsIgnoreCase(candidate.getUom()))
                            .toList();

            packaging = selectDefault(candidates, transaction);
            if (packaging != null) {
                source = ApplicationConstants.PackagingSelectionSource.DEFAULT;
            } else if (candidates.size() == 1) {
                packaging = candidates.getFirst();
                source = ApplicationConstants.PackagingSelectionSource.AUTO_UNIQUE;
            } else {
                clear(dto);
                return null;
            }
        }

        if (packaging == null || !Objects.equals(Constants.ENTITY_ACTIVE, packaging.getStatus())) {
            return ApplicationConstants.ValidationCode.item_packaging_transaction_not_found;
        }
        if (!Objects.equals(packaging.getItemId(), dto.getItemId())) {
            return ApplicationConstants.ValidationCode.item_packaging_transaction_item_mismatch;
        }
        if (!packaging.getUom().equalsIgnoreCase(dto.getUnit())) {
            return ApplicationConstants.ValidationCode.item_packaging_transaction_uom_mismatch;
        }
        if (ObjectUtils.isNotEmpty(dto.getPackagingBarcode())
                && !Objects.equals(packaging.getBarcode(), dto.getPackagingBarcode())) {
            return ApplicationConstants.ValidationCode.item_packaging_transaction_barcode_mismatch;
        }

        apply(dto, packaging, source);
        return null;
    }

    private ItemPackagingDTO selectDefault(List<ItemPackagingDTO> candidates, String transaction) {
        ApplicationConstants.TransactionType type;
        try {
            type = ApplicationConstants.TransactionType.fromValue(transaction);
        } catch (Exception ignored) {
            return null;
        }

        return candidates.stream()
                .filter(packaging -> isDefault(packaging, type))
                .findFirst()
                .orElse(null);
    }

    private boolean isDefault(ItemPackagingDTO packaging, ApplicationConstants.TransactionType type) {
        return switch (type) {
            case GR, GR_PO, INV_GR, SR, ADJ_IN ->
                    Boolean.TRUE.equals(packaging.getDefaultReceiving());
            case GI, GI_SO, GI_POS, INV_GI, SI, GI_RET, ADJ_OUT, INV_TRN, TRANSFER ->
                    Boolean.TRUE.equals(packaging.getDefaultPicking());
            default -> false;
        };
    }

    private void apply(
            InvTransactionDTO dto,
            ItemPackagingDTO packaging,
            ApplicationConstants.PackagingSelectionSource source
    ) {
        dto.setItemPackagingId(packaging.getId());
        dto.setPackagingCode(packaging.getCode());
        dto.setPackagingBarcode(packaging.getBarcode());
        dto.setPackagingSelectionSource(source.name());
    }

    private void clear(InvTransactionDTO dto) {
        dto.setItemPackagingId(null);
        dto.setPackagingCode(null);
        dto.setPackagingBarcode(null);
        dto.setPackagingSelectionSource(ApplicationConstants.PackagingSelectionSource.NONE.name());
    }
}
