package com.xdp.inv.serial.query;

import com.xdp.inv.dto.filter.SerialFilter;
import com.xdp.inv.dto.response.InvTransactionSerialResponse;
import com.xdp.inv.dto.response.SerialByHeaderResponse;
import com.xdp.inv.dto.response.SerialDetailsResponse;
import com.xdp.inv.dto.response.SerialInventoryResponse;
import com.xdp.inv.dto.response.SerialSummaryResponse;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.InvTransactionSerialRepo;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.lib.dto.RequestContext;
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
        SerialInventory inventory = serialInventoryRepository
                .findByCompanyIdAndSerialId(context.getCompanyId(), serialId)
                .orElse(null);
        List<InvTransactionSerialResponse> transactionSerials = transactionSerialRepository
                .getTransactionBySerialId(context.getCompanyId(), serialId);
        return SerialDetailsResponse.builder()
                .inventory(SerialInventoryResponse.from(inventory))
                .transactionSerials(transactionSerials)
                .build();
    }
}
