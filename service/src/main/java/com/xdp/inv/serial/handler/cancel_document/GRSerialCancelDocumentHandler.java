package com.xdp.inv.serial.handler.cancel_document;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.support.SerialDocumentReversalSupport;
import com.xdp.inv.serial.support.SerialDocumentReversalSupport.ReversalData;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.BusinessType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialInventoryState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Dao serial khi duyet DOCUMENT-CANCEL cua GR.
 *
 * <p>Chi cho phep huy khi serial van con dung vi tri nhap ban dau. Inventory bi
 * xoa co dieu kien, master chuyen CANCELLED va history dao duoc ghi de giu dau vet.</p>
 */
@Component
@RequiredArgsConstructor
public class GRSerialCancelDocumentHandler {

    private final SerialTransactionSupport transactionSupport;
    private final SerialDocumentReversalSupport reversalSupport;
    private final SerialRepo serialRepository;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;

    /**
     * Dao mot batch phieu GR da duyet.
     * Serial chi duoc dao khi van con tai dung vi tri nhap ban dau.
     */
    public void reverse(RequestContext context, List<InvHeaderDTO> cancelHeaders) {
        // Vi du huy GR da nhap SN001 vao LOT-A: chi cho phep xoa inventory neu
        // SN001 van ACTIVE va con dung LOT-A/site/kho/location cua history nhap.
        ReversalData data = reversalSupport.load(context, cancelHeaders);
        if (data.isEmpty()) {
            return;
        }
        List<SerialInventory> inventoriesToDelete = new ArrayList<>(data.serialIds().size());
        List<InvTransactionSerial> reverseHistories = new ArrayList<>(data.serialIds().size());
        for (InvHeaderDTO cancelHeader : data.cancelHeaderById().values()) {
            Long sourceHeaderId = data.sourceHeaderIdByCancelHeader().get(cancelHeader.getId());
            for (InvTransactionSerial sourceHistory : data.historiesByHeader()
                    .getOrDefault(sourceHeaderId, List.of())) {
                InvTransaction cancelTransaction = reversalSupport.requireCancelTransaction(
                        data, cancelHeader, sourceHistory);
                SerialInventory inventory = data.inventoryBySerialId()
                        .get(sourceHistory.getSerialId());
                if (inventory == null) {
                    throw new BusinessException(
                            ValidationCode.serial_validate_cancel_not_found_inventory,
                            sourceHistory.getSerialId(), BusinessType.GR.getValue());
                }
                validatePosition(inventory, sourceHistory);
                inventoriesToDelete.add(inventory);
                reverseHistories.add(reversalSupport.createReverseHistory(
                        sourceHistory, cancelHeader.getId(), cancelTransaction.getId()));
            }
        }

        // Xoa co dieu kien snapshot de phat hien serial da bi xuat/dieu chuyen dong thoi.
        int deleted = serialInventoryCustomRepository.deleteAvailableAtPositions(
                context, inventoriesToDelete);
        if (deleted != inventoriesToDelete.size()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_inventory_position_changed,
                    inventoriesToDelete.getFirst().getSerialId());
        }
        // Giu master de truy vet nhung doi trang thai CANCELLED, khong xoa lich su cu.
        int updated = serialRepository.updateStateByCompanyIdAndIds(
                context.getCompanyId(), data.serialIds(),
                SerialState.ACTIVE.getValue(), SerialState.CANCELLED.getValue());
        if (updated != data.serialIds().size()) {
            throw new BusinessException(ValidationCode.serial_validate_cancel_not_found_master);
        }
        serialInventoryCustomRepository.insertTransactionSerials(context, reverseHistories);
    }

    private void validatePosition(SerialInventory inventory, InvTransactionSerial history) {
        if (!Objects.equals(inventory.getItemId(), history.getItemId())
                || !SerialInventoryState.AVAILABLE.getValue().equals(inventory.getState())
                || inventory.getQuantity() == null
                || inventory.getQuantity().compareTo(BigDecimal.ONE) != 0
                || !Objects.equals(inventory.getSiteId(), history.getSiteId())
                || !Objects.equals(inventory.getWarehouseId(), history.getWarehouseId())
                || !Objects.equals(inventory.getLocationId(), history.getLocationId())
                || !Objects.equals(
                        transactionSupport.normalizeLotId(inventory.getLotId()),
                        transactionSupport.normalizeLotId(history.getLotId()))) {
            throw new BusinessException(
                    ValidationCode.serial_validate_inventory_position_changed,
                    history.getSerialId());
        }
    }
}
