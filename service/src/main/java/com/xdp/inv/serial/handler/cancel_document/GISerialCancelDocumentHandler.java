package com.xdp.inv.serial.handler.cancel_document;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.support.SerialDocumentReversalSupport;
import com.xdp.inv.serial.support.SerialDocumentReversalSupport.ReversalData;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Dao serial khi duyet DOCUMENT-CANCEL cua GI.
 *
 * <p>Serial da xuat phai chua co inventory. Service khoi phuc dung vi tri nguon
 * va ghi history dao theo batch; unique inventory la hang rao cuoi khi co race.</p>
 */
@Component
@RequiredArgsConstructor
public class GISerialCancelDocumentHandler {

    private final SerialDocumentReversalSupport reversalSupport;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;

    /**
     * Dao mot batch phieu GI da duyet.
     * Serial duoc khoi phuc ve dung lot/site/kho/location cua history xuat.
     */
    public void reverse(RequestContext context, List<InvHeaderDTO> cancelHeaders) {
        // Vi du GI da xuat SN001 tu LOT-A: huy chung tu tao lai inventory SN001
        // tai LOT-A va ghi history CANCELLED tham chieu transaction huy.
        ReversalData data = reversalSupport.load(context, cancelHeaders);
        if (data.isEmpty()) {
            return;
        }
        List<SerialInventory> inventoriesToRestore = new ArrayList<>(data.serialIds().size());
        List<InvTransactionSerial> reverseHistories = new ArrayList<>(data.serialIds().size());
        for (InvHeaderDTO cancelHeader : data.cancelHeaderById().values()) {
            Long sourceHeaderId = data.sourceHeaderIdByCancelHeader().get(cancelHeader.getId());
            for (InvTransactionSerial sourceHistory : data.historiesByHeader()
                    .getOrDefault(sourceHeaderId, List.of())) {
                InvTransaction cancelTransaction = reversalSupport.requireCancelTransaction(
                        data, cancelHeader, sourceHistory);
                if (data.inventoryBySerialId().containsKey(sourceHistory.getSerialId())) {
                    throw new BusinessException(
                            ValidationCode.serial_validate_cancel_inventory_exists,
                            sourceHistory.getSerialId());
                }
                inventoriesToRestore.add(SerialInventory.of(context, sourceHistory));
                reverseHistories.add(reversalSupport.createReverseHistory(
                        sourceHistory, cancelHeader.getId(), cancelTransaction.getId()));
            }
        }

        try {
            // Unique inventory chan hai luong cung khoi phuc mot serial.
            serialInventoryCustomRepository.insertInventories(context, inventoriesToRestore);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(
                    ValidationCode.serial_validate_cancel_inventory_exists,
                    inventoriesToRestore.getFirst().getSerialId());
        }
        serialInventoryCustomRepository.insertTransactionSerials(context, reverseHistories);
    }

}
