package com.xdp.inv.serial.support;

import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Ho tro doc, tao va giai reservation DRAFT theo batch.
 * Unique index tai database ngan mot serial bi hai phieu giu cung luc; conflict
 * duoc chuyen thanh ma loi nghiep vu serial.validate.*.
 */
@Component
@RequiredArgsConstructor
public class SerialReservationSupport {

    private final SerialTransactionRepo serialTransactionRepository;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;

    /** Tai toan bo reservation DRAFT cua mot header trong mot lan doc. */
    public List<SerialTransaction> loadDrafts(Long companyId, Long headerId) {
        return serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                companyId, headerId, SerialState.DRAFT.getValue());
    }

    /**
     * Ghi reservation theo batch. Unique reservation la hang rao cuoi khi hai
     * phieu dong thoi chon cung mot serial.
     */
    public void reserve(RequestContext context, List<SerialTransaction> reservations) {
        if (reservations.isEmpty()) {
            return;
        }
        lock(context, reservations);
        try {
            serialInventoryCustomRepository.insertSerialTransactions(context, reservations);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(ValidationCode.serial_validate_reservation_conflict);
        }
    }

    /**
     * Giu serial cho GI, ADJ-OUT va TRANSFER sau khi doi chieu lai ton theo batch.
     * Kiem tra nay thay the trigger database va dong cua so du lieu cu sau luc chon ton.
     */
    public void reserveOutbound(
            RequestContext context,
            List<SerialTransaction> reservations
    ) {
        if (reservations.isEmpty()) {
            return;
        }
        Set<Long> serialIds = reservations.stream()
                .map(SerialTransaction::getSerialId)
                .collect(Collectors.toSet());
        if (serialIds.contains(null) || serialIds.size() != reservations.size()) {
            throw new BusinessException(ValidationCode.serial_validate_reservation_conflict);
        }
        serialInventoryCustomRepository.lockSerialIds(context, serialIds);
        if (!serialInventoryCustomRepository.areOutboundReservationsAvailable(
                context, reservations)) {
            throw new BusinessException(ValidationCode.serial_validate_reservation_conflict);
        }
        try {
            serialInventoryCustomRepository.insertSerialTransactions(context, reservations);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(ValidationCode.serial_validate_reservation_conflict);
        }
    }

    private void lock(RequestContext context, List<SerialTransaction> reservations) {
        serialInventoryCustomRepository.lockSerialIds(context, reservations.stream()
                .map(SerialTransaction::getSerialId)
                .collect(Collectors.toSet()));
    }

    /** Giai toan bo reservation DRAFT cua header bang mot lenh bulk. */
    public void release(RequestContext context, Long headerId) {
        serialTransactionRepository.deleteByCompanyIdAndHeaderIdAndState(
                context.getCompanyId(), headerId, SerialState.DRAFT.getValue());
    }
}
