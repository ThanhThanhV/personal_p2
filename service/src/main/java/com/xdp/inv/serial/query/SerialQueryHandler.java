package com.xdp.inv.serial.query;

import com.xdp.inv.dto.filter.SerialFilter;
import com.xdp.inv.dto.response.InvTransactionSerialResponse;
import com.xdp.inv.dto.response.SerialByHeaderResponse;
import com.xdp.inv.dto.response.SerialDetailsResponse;
import com.xdp.inv.dto.response.SerialInventoryResponse;
import com.xdp.inv.dto.response.SerialSummaryResponse;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.model.Serial;
import com.xdp.inv.repository.InvTransactionSerialRepo;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.inv.serial.domain.SerialLifecycleStatus;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Dau moi chi doc cho cac API tra cuu serial.
 * Moi truy van deu nhan company tu context de khong doc cheo du lieu tenant.
 */
@Component
@RequiredArgsConstructor
public class SerialQueryHandler {

    private final SerialRepo serialRepository;
    private final SerialInventoryRepo serialInventoryRepository;
    private final InvTransactionSerialRepo transactionSerialRepository;

    /** Tim serial theo ma, item, lot, vi tri va trang thai trong mot company. */
    @Transactional(readOnly = true)
    public Page<SerialSummaryResponse> search(
            RequestContext context,
            SerialFilter filter,
            Pageable pageable
    ) {
        SerialFilter effectiveFilter = filter != null ? filter : new SerialFilter();
        return serialRepository.search(
                context.getCompanyId(),
                effectiveFilter.getKeyword(),
                effectiveFilter.getState(),
                pageable);
    }

    /** Tim serial gan voi mot header va cac transaction cua header do. */
    @Transactional(readOnly = true)
    public Page<SerialByHeaderResponse> searchByHeader(
            RequestContext context,
            SerialFilter filter,
            Pageable pageable
    ) {
        SerialFilter effectiveFilter = filter != null ? filter : new SerialFilter();
        return serialRepository.searchByHeader(
                context.getCompanyId(),
                effectiveFilter.getKeyword(),
                effectiveFilter.getTransactionIds(),
                effectiveFilter.getHeaderId(),
                pageable);
    }

    /** Tra master, ton hien tai va toan bo history cua mot serial. */
    @Transactional(readOnly = true)
    public SerialDetailsResponse details(RequestContext context, Long serialId) {
        Serial serial = serialRepository.findByCompanyIdAndId(context.getCompanyId(), serialId)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.serial_validate_query_master_not_found,
                        serialId));
        SerialInventory inventory = serialInventoryRepository
                .findByCompanyIdAndSerialId(context.getCompanyId(), serialId)
                .orElse(null);
        List<InvTransactionSerialResponse> transactionSerials = transactionSerialRepository
                .getTransactionBySerialId(context.getCompanyId(), serialId);
        boolean reserved = transactionSerials.stream().anyMatch(this::isOutboundDraft);
        SerialLifecycleStatus lifecycleStatus = resolveLifecycle(serial, inventory,
                transactionSerials, reserved);
        return SerialDetailsResponse.builder()
                .serialId(serial.getId())
                .serialCode(serial.getSerialCode())
                .sourceType(serial.getSourceType())
                .masterState(serial.getState())
                .lifecycleStatus(lifecycleStatus.name())
                .inStock(inventory != null)
                .reserved(reserved)
                .dataValid(lifecycleStatus != SerialLifecycleStatus.INCONSISTENT)
                .inventory(SerialInventoryResponse.from(inventory))
                .transactionSerials(transactionSerials)
                .build();
    }

    private SerialLifecycleStatus resolveLifecycle(
            Serial serial,
            SerialInventory inventory,
            List<InvTransactionSerialResponse> histories,
            boolean reserved
    ) {
        if (ApplicationConstants.SerialState.CANCELLED.getValue().equals(serial.getState())) {
            return inventory == null ? SerialLifecycleStatus.CANCELLED
                    : SerialLifecycleStatus.INCONSISTENT;
        }
        if (ApplicationConstants.SerialState.DRAFT.getValue().equals(serial.getState())) {
            if (inventory != null) {
                return SerialLifecycleStatus.INCONSISTENT;
            }
            return serial.getSourceTransactionId() == null
                    ? SerialLifecycleStatus.PRE_REGISTERED
                    : SerialLifecycleStatus.PENDING_RECEIPT;
        }
        if (!ApplicationConstants.SerialState.ACTIVE.getValue().equals(serial.getState())) {
            return SerialLifecycleStatus.INCONSISTENT;
        }
        if (inventory != null) {
            return reserved ? SerialLifecycleStatus.RESERVED : SerialLifecycleStatus.IN_STOCK;
        }
        return histories.stream()
                .filter(history -> ApplicationConstants.SerialState.ACTIVE.getValue()
                        .equals(history.getHistoryState()))
                .findFirst()
                .filter(this::isOutboundMovement)
                .map(ignored -> SerialLifecycleStatus.OUT_OF_STOCK)
                .orElse(SerialLifecycleStatus.INCONSISTENT);
    }

    private boolean isOutboundDraft(InvTransactionSerialResponse history) {
        return ApplicationConstants.SerialState.DRAFT.getValue().equals(history.getHistoryState())
                && (isOutboundMovement(history)
                || ApplicationConstants.TransactionType.TRANSFER.getValue()
                .equals(history.getTransaction()));
    }

    private boolean isOutboundMovement(InvTransactionSerialResponse history) {
        String transaction = history.getTransaction();
        return ApplicationConstants.TransactionType.GI.getValue().equals(transaction)
                || ApplicationConstants.TransactionType.ADJ_OUT.getValue().equals(transaction);
    }
}
