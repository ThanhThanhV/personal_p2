package com.xdp.inv.service;

import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.PrdMatCommitmentDTO;
import com.xdp.scm_inv.sdk.dto.search.PrdMatCommitmentSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;

@Service
@RequiredArgsConstructor
public class PrdMatCommitmentQueryService {

    private final InvTransactionRepo invTransactionRepo;

    @Transactional(readOnly = true)
    public List<PrdMatCommitmentDTO> summarize(
            RequestContext context,
            PrdMatCommitmentSearch search
    ) {
        if (search == null || search.getPrdOrdIds() == null || search.getPrdOrdIds().isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        LinkedHashSet<Long> orderIds = new LinkedHashSet<>(search.getPrdOrdIds());
        if (orderIds.contains(null) || orderIds.size() != search.getPrdOrdIds().size()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        return invTransactionRepo.sumProductionMaterialCommitments(
                context.getCompanyId(), orderIds, search.getExcludeHeaderId());
    }
}
