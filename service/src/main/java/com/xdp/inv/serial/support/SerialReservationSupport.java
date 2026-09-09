package com.xdp.inv.serial.support;

import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.repository.InvTransactionSerialRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Ho tro doc, tao va giai reservation DRAFT theo batch.
 * Unique index tai database ngan mot serial bi hai phieu giu cung luc; conflict
 * duoc chuyen thanh ma loi nghiep vu serial.validate.*.
 */
@Component
@RequiredArgsConstructor
public class SerialReservationSupport {

    private final InvTransactionSerialRepo transactionSerialRepository;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;

    /** Tai toan bo reservation DRAFT cua mot header trong mot lan doc. */
    public List<InvTransactionSerial> loadDrafts(Long companyId, Long headerId) {
        return transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
                companyId, headerId, SerialState.DRAFT.getValue());
    }

    /**
     * Ghi reservation theo batch. Unique reservation la hang rao cuoi khi hai
     * phieu dong thoi chon cung mot serial.
     */
    public void reserve(RequestContext context, List<InvTransactionSerial> reservations) {
        if (reservations.isEmpty()) {
            return;
        }
        try {
            serialInventoryCustomRepository.insertTransactionSerials(context, reservations);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(ValidationCode.serial_validate_reservation_conflict);
        }
    }

    /** Giai toan bo reservation DRAFT cua header bang mot lenh bulk. */
    public void release(RequestContext context, Long headerId) {
        transactionSerialRepository.deleteByCompanyIdAndHeaderIdAndState(
                context.getCompanyId(), headerId, SerialState.DRAFT.getValue());
    }
}
