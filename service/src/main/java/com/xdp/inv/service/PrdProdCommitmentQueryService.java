package com.xdp.inv.service;

import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.PrdProdCommitmentDTO;
import com.xdp.scm_inv.sdk.dto.search.PrdProdCommitmentSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;

/** Cung cap commitment GR-PROD cho MRP tinh so luong thanh pham con duoc nhap. */
@Service
@RequiredArgsConstructor
public class PrdProdCommitmentQueryService {

    private final InvTransactionRepo invTransactionRepo;

    @Transactional(readOnly = true)
    public List<PrdProdCommitmentDTO> summarize(
            RequestContext context,
            PrdProdCommitmentSearch search
    ) {
        if (search == null || search.getPrdOrdIds() == null || search.getPrdOrdIds().isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        LinkedHashSet<Long> orderIds = new LinkedHashSet<>(search.getPrdOrdIds());
        if (orderIds.contains(null) || orderIds.size() != search.getPrdOrdIds().size()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        return invTransactionRepo.sumProductionProductCommitments(
                context.getCompanyId(), orderIds, search.getExcludeHeaderId());
    }
}
