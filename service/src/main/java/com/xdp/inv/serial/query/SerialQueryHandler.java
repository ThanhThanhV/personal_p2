package com.xdp.inv.serial.query;

import com.xdp.inv.dto.filter.SerialFilter;
import com.xdp.inv.dto.response.SerialTransactionResponse;
import com.xdp.inv.dto.response.SerialByHeaderResponse;
import com.xdp.inv.dto.response.SerialDetailsResponse;
import com.xdp.inv.dto.response.SerialInventoryResponse;
import com.xdp.inv.dto.response.SerialSummaryResponse;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.model.Serial;
import com.xdp.inv.repository.SerialTransactionRepo;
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
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Dau moi chi doc cho cac API tra cuu serial.
 * Moi truy van deu nhan company tu context de khong doc cheo du lieu tenant.
 */
@Component
@RequiredArgsConstructor
public class SerialQueryHandler {

    private final SerialRepo serialRepository;
    private final SerialInventoryRepo serialInventoryRepository;
    private final SerialTransactionRepo serialTransactionRepository;

    /** Tim serial theo ma, item, lot, vi tri va trang thai trong mot company. */
    @Transactional(readOnly = true)
    public Page<SerialSummaryResponse> search(
            RequestContext context,
            SerialFilter filter,
            Pageable pageable
    ) {
        SerialFilter effectiveFilter = filter != null ? filter : new SerialFilter();
        Page<SerialSummaryResponse> result = serialRepository.search(
                context.getCompanyId(),
                effectiveFilter.getKeyword(),
                effectiveFilter.getState(),
                pageable);
        enrichLifecycle(context, result.getContent());
        return result;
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
        List<SerialTransactionResponse> transactionSerials = serialTransactionRepository
                .getTransactionBySerialId(context.getCompanyId(), serialId);
        boolean reserved = transactionSerials.stream().anyMatch(this::isOutboundDraft);
        String latestActiveTransaction = transactionSerials.stream()
                .filter(history -> ApplicationConstants.SerialState.ACTIVE.getValue()
                        .equals(history.getHistoryState()))
                .map(SerialTransactionResponse::getTransaction)
                .findFirst()
                .orElse(null);
        SerialLifecycleStatus lifecycleStatus = SerialLifecycleResolver.resolve(
                serial.getState(), serial.getSourceTransactionId(), inventory != null,
                reserved, latestActiveTransaction);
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

    private void enrichLifecycle(
            RequestContext context,
            List<SerialSummaryResponse> serials
    ) {
        if (serials.isEmpty()) {
            return;
        }
        Set<Long> serialIds = serials.stream()
                .map(SerialSummaryResponse::getId)
                .collect(Collectors.toSet());
        Map<Long, SerialTransactionRepo.LatestActiveTransaction> latestBySerial =
                serialTransactionRepository.findLatestActiveBySerialIds(
                                context.getCompanyId(), serialIds,
                                ApplicationConstants.SerialState.ACTIVE.getValue())
                        .stream().collect(Collectors.toMap(
                                SerialTransactionRepo.LatestActiveTransaction::getSerialId,
                                Function.identity()));
        for (SerialSummaryResponse serial : serials) {
            SerialTransactionRepo.LatestActiveTransaction latest = latestBySerial.get(serial.getId());
            SerialLifecycleStatus lifecycle = SerialLifecycleResolver.resolve(
                    serial.getState(), serial.getSourceTransactionId(),
                    Boolean.TRUE.equals(serial.getInStock()),
                    Boolean.TRUE.equals(serial.getReserved()),
                    latest != null ? latest.getTransaction() : null);
            serial.setLifecycleStatus(lifecycle.name());
        }
    }

    private boolean isOutboundDraft(SerialTransactionResponse history) {
        return ApplicationConstants.SerialState.DRAFT.getValue().equals(history.getHistoryState())
                && (isOutboundMovement(history)
                || ApplicationConstants.TransactionType.TRANSFER.getValue()
                .equals(history.getTransaction()));
    }

    private boolean isOutboundMovement(SerialTransactionResponse history) {
        String transaction = history.getTransaction();
        return ApplicationConstants.TransactionType.GI.getValue().equals(transaction)
                || ApplicationConstants.TransactionType.ADJ_OUT.getValue().equals(transaction);
    }
}
