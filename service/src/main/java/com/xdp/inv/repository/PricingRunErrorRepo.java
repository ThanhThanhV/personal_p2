package com.xdp.inv.repository;

import com.xdp.inv.dto.response.PricingRunErrorResponse;
import com.xdp.inv.model.PricingRunError;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;


@Repository
public interface PricingRunErrorRepo extends BaseRepo<PricingRunError, Long> {

    void deleteByPricingRunIdAndCompanyId(Long pricingRunId, Long companyId);

    /** Ma NVL (phan biet) co loi tinh gia trong 1 lan chay - dung cho MaterialCostingGateway (gate B3.1). */
    /** Giai đoạn 2: query cũ dùng danh mục Kho, giữ để đối chiếu.
    @Query("""
            SELECT DISTINCT item.code
            FROM PricingRunError pre
            JOIN Item item ON item.id = pre.itemId
            WHERE pre.companyId = :companyId AND pre.pricingRunId = :pricingRunId
            """)
    List<String> findDistinctItemCodesByPricingRunIdAndCompanyId(
            @Param("pricingRunId") Long pricingRunId,
            @Param("companyId") Long companyId
    );
     */
    @Query("""
            SELECT DISTINCT pre.itemId
            FROM PricingRunError pre
            WHERE pre.companyId = :companyId AND pre.pricingRunId = :pricingRunId
            """)
    List<Long> findDistinctItemIdsByPricingRunIdAndCompanyId(
            @Param("pricingRunId") Long pricingRunId,
            @Param("companyId") Long companyId
    );

    /** Giai đoạn 2: query cũ dùng danh mục Kho, giữ để đối chiếu.
    @Query("""
    SELECT NEW com.xdp.inv.dto.response.PricingRunErrorResponse(
        pre.id,
        pre.pricingRunId,
        pre.transactionId,
        pre.description,
        item.code,
        pre.errorMessage,
        ih.code,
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
     */
    @Query("""
            SELECT NEW com.xdp.inv.dto.response.PricingRunErrorResponse(
                pre.id,
                pre.pricingRunId,
                pre.transactionId,
                pre.description,
                pre.errorMessage,
                ih.code,
                ih.transaction,
                ih.transDate,
                pre.itemId
            )
            FROM PricingRunError pre
            LEFT JOIN InvTransaction it ON pre.transactionId = it.id
            LEFT JOIN InvHeader ih ON ih.id = it.invHeaderId
            WHERE pre.companyId = :companyId AND pre.pricingRunId = :pricingRunId
            """)
    Page<PricingRunErrorResponse> findByPricingRunIdAndCompanyId(Long pricingRunId, Long companyId, Pageable pageable);
}
