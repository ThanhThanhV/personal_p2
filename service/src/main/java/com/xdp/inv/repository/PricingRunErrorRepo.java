package com.xdp.inv.repository;

import com.xdp.inv.dto.response.PricingRunErrorResponse;
import com.xdp.inv.model.PricingRunError;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;


@Repository
public interface PricingRunErrorRepo extends BaseRepo<PricingRunError, Long> {

    void deleteByPricingRunIdAndCompanyId(Long pricingRunId, Long companyId);

    @Query("""
    SELECT NEW com.xdp.inv.dto.response.PricingRunErrorResponse(
        pre.id,
        pre.pricingRunId,
        pre.transactionId,
        pre.description,
        item.code,
        pre.errorMessage,
        it.code,
        ih.transaction,
        ih.transDate
    )
    FROM PricingRunError pre
    LEFT JOIN Item item ON item.id = pre.itemId
    LEFT JOIN InvTransaction it ON pre.transactionId = it.id
    LEFT JOIN InvHeader ih ON ih.id = it.invHeaderId
    WHERE pre.companyId = :companyId AND pre.pricingRunId = :pricingRunId
    """)
    Page<PricingRunErrorResponse> findByPricingRunIdAndCompanyId(Long pricingRunId, Long companyId, Pageable pageable);
}
