package com.xdp.inv.serial.service.transfer;

import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.serial.service.support.SerialInventorySelectionService;
import com.xdp.inv.serial.service.support.SerialReservationSupport;
import com.xdp.inv.serial.service.transfer.TransferSerialPlanningService.TransferPair;
import com.xdp.inv.serial.service.transfer.TransferSerialPlanningService.TransferPlan;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Quan ly reservation DRAFT cua TRANSFER.
 *
 * <p>Create/update giai reservation cu, lap lai toan bo cap source-target, chon
 * serial theo source lot va ghi to_site/to_warehouse/to_location/to_lot vao
 * history. Inventory chua di chuyen o buoc nay. Cancel chi giai reservation.</p>
 */
@Service
@RequiredArgsConstructor
public class TransferSerialDraftService {

    private final TransferSerialPlanningService planningService;
    private final SerialInventorySelectionService selectionService;
    private final SerialReservationSupport reservationSupport;

    public void create(RequestContext context, Long headerId) {
        reservationSupport.release(context, headerId);
        TransferPlan plan = planningService.load(context, headerId);
        Map<Long, List<SerialInventory>> inventoriesBySourceLot = selectionService.selectByLots(
                context, plan.pairs().stream().map(TransferPair::source).toList());
        List<InvTransactionSerial> reservations = new ArrayList<>();
        for (TransferPair pair : plan.pairs()) {
            for (SerialInventory inventory : inventoriesBySourceLot
                    .getOrDefault(pair.source().getId(), List.of())) {
                reservations.add(InvTransactionSerial.ofTransfer(
                        inventory, pair.source(), pair.target(), headerId,
                        SerialState.DRAFT.getValue()));
            }
        }
        reservationSupport.reserve(context, reservations);
    }

    public void update(RequestContext context, Long headerId) {
        create(context, headerId);
    }

    public void cancel(RequestContext context, Long headerId) {
        reservationSupport.release(context, headerId);
    }
}
