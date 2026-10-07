package com.xdp.inv.service;

import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.PrdInvRefRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.PrdProdCommitmentDTO;
import com.xdp.scm_inv.sdk.dto.search.PrdProdCommitmentSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Cung cap commitment GR-PROD cho MRP tinh so luong thanh pham con duoc nhap. */
@Service
@RequiredArgsConstructor
public class PrdProdCommitmentQueryService {

    private final InvTransactionRepo invTransactionRepo;
    private final PrdInvRefRepo prdInvRefRepo;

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
        Map<Key, PrdProdCommitmentDTO> result = new LinkedHashMap<>();
        invTransactionRepo.sumProductionProductReservations(
                        context.getCompanyId(), orderIds, search.getExcludeHeaderId())
                .forEach(commitment -> result.put(
                        new Key(commitment.getPrdOrdId(), commitment.getItemId()), commitment));
        prdInvRefRepo.sumProductPosted(
                        context.getCompanyId(), orderIds, search.getExcludeHeaderId())
                .forEach(posted -> result.compute(
                        new Key(posted.getPrdOrdId(), posted.getItemId()),
                        (key, reserved) -> new PrdProdCommitmentDTO(
                                key.prdOrdId(),
                                key.itemId(),
                                value(reserved == null ? null : reserved.getReservedQuantity()),
                                value(posted.getReceivedQuantity()))));
        return List.copyOf(result.values());
    }

    private static BigDecimal value(BigDecimal quantity) {
        return quantity == null ? BigDecimal.ZERO : quantity;
    }

    private record Key(Long prdOrdId, Long itemId) {
    }
}
