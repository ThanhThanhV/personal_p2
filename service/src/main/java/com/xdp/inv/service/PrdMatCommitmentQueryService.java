package com.xdp.inv.service;

import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.PrdInvRefRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.PrdMatCommitmentDTO;
import com.xdp.scm_inv.sdk.dto.search.PrdMatCommitmentSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class PrdMatCommitmentQueryService {

    private final InvTransactionRepo invTransactionRepo;
    private final PrdInvRefRepo prdInvRefRepo;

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
        Map<Key, PrdMatCommitmentDTO> result = new LinkedHashMap<>();
        invTransactionRepo.sumProductionMaterialReservations(
                        context.getCompanyId(), orderIds, search.getExcludeHeaderId())
                .forEach(commitment -> result.put(
                        new Key(commitment.getPrdOrdId(), commitment.getItemId()), commitment));
        prdInvRefRepo.sumMaterialPosted(
                        context.getCompanyId(), orderIds, search.getExcludeHeaderId())
                .forEach(posted -> result.compute(
                        new Key(posted.getPrdOrdId(), posted.getItemId()),
                        (key, reserved) -> new PrdMatCommitmentDTO(
                                key.prdOrdId(),
                                key.itemId(),
                                value(reserved == null ? null : reserved.getReservedQuantity()),
                                value(posted.getIssuedQuantity()),
                                value(reserved == null ? null : reserved.getReturnReservedQuantity()),
                                value(posted.getReturnedQuantity()))));
        return List.copyOf(result.values());
    }

    private static BigDecimal value(BigDecimal quantity) {
        return quantity == null ? BigDecimal.ZERO : quantity;
    }

    private record Key(Long prdOrdId, Long itemId) {
    }
}
