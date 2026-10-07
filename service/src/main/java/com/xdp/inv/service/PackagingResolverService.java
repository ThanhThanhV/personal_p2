package com.xdp.inv.service;

import com.xdp.inv.model.ItemPackaging;
import com.xdp.inv.repository.ItemPackagingRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.Constants;
import com.xdp.scm_inv.sdk.client.ItemPackagingClient;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemPackagingDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

/**
 * Xác định quy cách đóng gói cho dòng giao dịch nhập tay hoặc quét barcode.
 *
 * <p>Thứ tự ưu tiên: ID do FE chọn, barcode, default theo nghiệp vụ,
 * quy cách duy nhất theo Item + UOM, cuối cùng là không gắn quy cách.</p>
 */
@Service
@RequiredArgsConstructor
public class PackagingResolverService {

    private final ItemPackagingRepo repo;
    private final ItemPackagingClient itemPackagingClient;

    /**
     * Chuẩn hóa snapshot packaging trực tiếp trên DTO.
     *
     * @return null nếu hợp lệ; trả ValidationCode nếu dữ liệu packaging được truyền nhưng không hợp lệ.
     */
    public ApplicationConstants.ValidationCode resolve(
            RequestContext context,
            String transaction,
            InvTransactionDTO dto
    ) {
        if (ObjectUtils.isEmpty(dto.getItemCode()) || ObjectUtils.isEmpty(dto.getUnit())) {
            clear(dto);
            return null;
        }

        ItemPackagingDTO packaging;
        ApplicationConstants.PackagingSelectionSource source;

        if (dto.getItemPackagingId() != null) {
            packaging = itemPackagingClient.getById(context, dto.getItemPackagingId()).orElse(null);
            source = ApplicationConstants.PackagingSelectionSource.MANUAL;
        } else if (ObjectUtils.isNotEmpty(dto.getPackagingBarcode())) {
            packaging = itemPackagingClient.getActiveByBarcode(context, dto.getPackagingBarcode());
            source = ApplicationConstants.PackagingSelectionSource.BARCODE;
        } else {
            List<ItemPackaging> candidates =
                    repo.findByCompanyIdAndItemIdAndUomIgnoreCaseAndStatus(
                            context.getCompanyId(),
                            dto.getItemId(),
                            dto.getUnit(),
                            Constants.ENTITY_ACTIVE
                    );

            packaging = selectDefault(candidates, transaction, dto.getItemCode());
            if (packaging != null) {
                source = ApplicationConstants.PackagingSelectionSource.DEFAULT;
            } else if (candidates.size() == 1) {
                packaging = candidates.getFirst().toDTO(dto.getItemCode());
                source = ApplicationConstants.PackagingSelectionSource.AUTO_UNIQUE;
            } else {
                clear(dto);
                return null;
            }
        }

        if (packaging == null || !Objects.equals(Constants.ENTITY_ACTIVE, packaging.getStatus())) {
            return ApplicationConstants.ValidationCode.item_packaging_transaction_not_found;
        }
        if (!packaging.getItemCode().equalsIgnoreCase(dto.getItemCode())) {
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

    private ItemPackagingDTO selectDefault(List<ItemPackaging> candidates, String transaction, String itemCode) {
        ApplicationConstants.TransactionType type;
        try {
            type = ApplicationConstants.TransactionType.fromValue(transaction);
        } catch (Exception ignored) {
            return null;
        }

        return candidates.stream()
                .filter(packaging -> isDefault(packaging, type))
                .findFirst()
                .map(value -> value.toDTO(itemCode))
                .orElse(null);
    }

    private boolean isDefault(ItemPackaging packaging, ApplicationConstants.TransactionType type) {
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
