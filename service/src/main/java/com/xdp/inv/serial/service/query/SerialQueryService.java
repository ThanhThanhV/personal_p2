package com.xdp.inv.serial.service.query;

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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Dau moi chi doc cho cac API tra cuu serial.
 * Moi truy van deu nhan company tu context de khong doc cheo du lieu tenant.
 */
@Service
@RequiredArgsConstructor
public class SerialQueryService {

    private final SerialRepo serialRepository;
    private final SerialInventoryRepo serialInventoryRepository;
    private final InvTransactionSerialRepo transactionSerialRepository;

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
