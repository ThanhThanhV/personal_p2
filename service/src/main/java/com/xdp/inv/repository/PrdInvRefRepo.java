package com.xdp.inv.repository;

import com.xdp.inv.model.PrdInvRef;
import com.xdp.scm_inv.sdk.dto.PrdMatIssueLineDTO;
import com.xdp.scm_inv.sdk.dto.PrdProdReceiptLineDTO;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;

@Repository
public interface PrdInvRefRepo extends JpaRepository<PrdInvRef, Long> {

    interface MaterialPostedProjection {
        Long getPrdOrdId();

        Long getItemId();

        BigDecimal getIssuedQuantity();

        BigDecimal getReturnedQuantity();
    }

    interface ProductPostedProjection {
        Long getPrdOrdId();

        Long getItemId();

        BigDecimal getReceivedQuantity();
    }

    List<PrdInvRef> findAllByCompanyIdAndIdIn(Long companyId, Collection<Long> ids);

    @Query("""
            SELECT ref.prdOrdId AS prdOrdId,
                   ref.itemId AS itemId,
                   SUM(CASE
                       WHEN ref.transType = 'GI-MATERIAL' AND ref.entrySign = 1 THEN ref.baseQuantity
                       WHEN ref.transType = 'GI-MATERIAL' AND ref.entrySign = -1 THEN -ref.baseQuantity
                       ELSE 0
                   END) AS issuedQuantity,
                   SUM(CASE
                       WHEN ref.transType = 'GR-MATERIAL' AND ref.entrySign = 1 THEN ref.baseQuantity
                       WHEN ref.transType = 'GR-MATERIAL' AND ref.entrySign = -1 THEN -ref.baseQuantity
                       ELSE 0
                   END) AS returnedQuantity
            FROM PrdInvRef ref
            WHERE ref.companyId = :companyId
              AND ref.prdOrdId IN :prdOrdIds
              AND (:excludeHeaderId IS NULL OR ref.invHeaderId <> :excludeHeaderId)
            GROUP BY ref.prdOrdId, ref.itemId
            """)
    List<MaterialPostedProjection> sumMaterialPosted(
            @Param("companyId") Long companyId,
            @Param("prdOrdIds") Collection<Long> prdOrdIds,
            @Param("excludeHeaderId") Long excludeHeaderId
    );

    @Query("""
            SELECT ref.prdOrdId AS prdOrdId,
                   ref.itemId AS itemId,
                   SUM(CASE
                       WHEN ref.entrySign = 1 THEN ref.baseQuantity
                       WHEN ref.entrySign = -1 THEN -ref.baseQuantity
                       ELSE 0
                   END) AS receivedQuantity
            FROM PrdInvRef ref
            WHERE ref.companyId = :companyId
              AND ref.transType = 'GR-PROD'
              AND ref.prdOrdId IN :prdOrdIds
              AND (:excludeHeaderId IS NULL OR ref.invHeaderId <> :excludeHeaderId)
            GROUP BY ref.prdOrdId, ref.itemId
            """)
    List<ProductPostedProjection> sumProductPosted(
            @Param("companyId") Long companyId,
            @Param("prdOrdIds") Collection<Long> prdOrdIds,
            @Param("excludeHeaderId") Long excludeHeaderId
    );

    /** Giai đoạn 2: query danh mục cũ; hàm không còn caller chỉ giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.PrdMatIssueLineDTO(
                ref.invTransactionId, ref.invHeaderId, ref.invHeaderCode, ref.transType, 1,
                ref.transactionDate, ref.documentDate, ref.prdOrdId, ref.prdOrdCode,
                ref.itemId, item.code, item.name, ref.baseQuantity, ref.baseUnit,
                ref.siteId, ref.warehouseId, ref.unitCost, ref.totalAmount
            )
            FROM PrdInvRef ref
            LEFT JOIN Item item ON item.id = ref.itemId AND item.companyId = ref.companyId
            WHERE ref.companyId = :companyId
              AND ref.transType = 'GI-MATERIAL'
              AND ref.entryType = 'NORMAL'
              AND ref.transactionDate >= :fromDate
              AND ref.transactionDate <= :toDate
              AND (:itemId IS NULL OR ref.itemId = :itemId)
            ORDER BY ref.transactionDate ASC, ref.invHeaderCode ASC, ref.invTransactionId ASC
            """)
    List<PrdMatIssueLineDTO> findMaterialIssueLines(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemId") Long itemId
    );
     */
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.PrdMatIssueLineDTO(
                ref.invTransactionId,
                ref.invHeaderId,
                ref.invHeaderCode,
                ref.transType,
                1,
                ref.transactionDate,
                ref.documentDate,
                ref.prdOrdId,
                ref.prdOrdCode,
                ref.itemId,
                ref.baseQuantity,
                ref.baseUnit,
                ref.siteId,
                ref.warehouseId,
                ref.unitCost,
                ref.totalAmount
            )
            FROM PrdInvRef ref
            WHERE ref.companyId = :companyId
              AND ref.transType = 'GI-MATERIAL'
              AND ref.entryType = 'NORMAL'
              AND ref.transactionDate >= :fromDate
              AND ref.transactionDate <= :toDate
              AND (:itemId IS NULL OR ref.itemId = :itemId)
            ORDER BY ref.transactionDate ASC, ref.invHeaderCode ASC, ref.invTransactionId ASC
            """)
    List<PrdMatIssueLineDTO> findMaterialIssueLines(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemId") Long itemId
    );

    /** Giai đoạn 2: query danh mục cũ; hàm không còn caller chỉ giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.PrdProdReceiptLineDTO(
                ref.invTransactionId, ref.invHeaderId, ref.invHeaderCode, ref.transType, 1,
                ref.transactionDate, ref.documentDate, ref.prdOrdId, ref.prdOrdCode,
                ref.itemId, item.code, item.name, ref.baseQuantity, ref.baseUnit,
                ref.siteId, ref.warehouseId, ref.unitCost
            )
            FROM PrdInvRef ref
            LEFT JOIN Item item ON item.id = ref.itemId AND item.companyId = ref.companyId
            WHERE ref.companyId = :companyId
              AND ref.transType = 'GR-PROD'
              AND ref.entryType = 'NORMAL'
              AND ref.transactionDate >= :fromDate
              AND ref.transactionDate <= :toDate
              AND (:itemId IS NULL OR ref.itemId = :itemId)
            ORDER BY ref.transactionDate ASC, ref.invHeaderCode ASC, ref.invTransactionId ASC
            """)
    List<PrdProdReceiptLineDTO> findProductReceiptLines(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemId") Long itemId
    );
     */

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.PrdProdReceiptLineDTO(
                ref.invTransactionId,
                ref.invHeaderId,
                ref.invHeaderCode,
                ref.transType,
                1,
                ref.transactionDate,
                ref.documentDate,
                ref.prdOrdId,
                ref.prdOrdCode,
                ref.itemId,
                ref.baseQuantity,
                ref.baseUnit,
                ref.siteId,
                ref.warehouseId,
                ref.unitCost
            )
            FROM PrdInvRef ref
            WHERE ref.companyId = :companyId
              AND ref.transType = 'GR-PROD'
              AND ref.entryType = 'NORMAL'
              AND ref.transactionDate >= :fromDate
              AND ref.transactionDate <= :toDate
              AND (:itemId IS NULL OR ref.itemId = :itemId)
            ORDER BY ref.transactionDate, ref.invHeaderCode, ref.invTransactionId
            """)
    List<PrdProdReceiptLineDTO> findProductReceiptLines(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemId") Long itemId
    );


    @Query("""
            SELECT ref.originalRefId
            FROM PrdInvRef ref
            WHERE ref.companyId = :companyId
              AND ref.entryType = 'REVERSAL'
              AND ref.originalRefId IN :originalIds
            """)
    Set<Long> findReversedOriginalIds(
            @Param("companyId") Long companyId,
            @Param("originalIds") Collection<Long> originalIds
    );
}
