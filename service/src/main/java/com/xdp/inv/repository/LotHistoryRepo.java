package com.xdp.inv.repository;

import com.xdp.inv.model.LotHistory;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface LotHistoryRepo extends BaseRepo<LotHistory, Long> {

    @Query("SELECT history FROM LotHistory history JOIN LotMaster lot ON lot.id = history.lotId WHERE history.companyId = :companyId AND lot.code = :lotCode")
    Page<LotHistory> findByCompanyIdAndLotCode(@Param("companyId") Long companyId, @Param("lotCode") String lotCode, Pageable pageable);

    @Query("SELECT history FROM LotHistory history JOIN LotMaster lot ON lot.id = history.lotId WHERE lot.code = :lotCode ORDER BY history.createDate DESC")
    Page<LotHistory> findByLotCodeOrderByCreateDateDesc(@Param("lotCode") String lotCode, Pageable pageable);

    // --- Site-level lot history queries ---

    @Query(value = """
            SELECT lh.item_id, lh.site_id,
              SUM(CASE WHEN lh.command = 'INCREASE' THEN COALESCE(lh.total_amount, 0) ELSE 0 END) AS inbound_amount,
              SUM(CASE WHEN lh.command = 'DECREASE' THEN COALESCE(lh.total_amount, 0) ELSE 0 END) AS outbound_amount
            FROM scm_inv_service.lot_history lh
            JOIN scm_inv_service.inv_header ih ON ih.id = lh.inv_header_id
            WHERE lh.company_id = :companyId AND lh.status = 1 AND ih.status = 1
              AND ih.trans_date >= :fromDate AND ih.trans_date < :toDate
              AND (:itemIdsEmpty = true OR lh.item_id IN (:itemIds))
              AND (:siteIdsEmpty = true OR lh.site_id IN (:siteIds))
            GROUP BY lh.item_id, lh.site_id
            """, nativeQuery = true)
    List<Object[]> findInboundOutboundAmountBySiteInRange(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty,
            @Param("siteIds") List<Long> siteIds,
            @Param("siteIdsEmpty") boolean siteIdsEmpty
    );

    @Query(value = """
            SELECT lh.item_id, lh.site_id,
              SUM(CASE WHEN lh.command = 'INCREASE' THEN COALESCE(lh.total_amount, 0)
                       ELSE -COALESCE(lh.total_amount, 0) END) AS net_amount
            FROM scm_inv_service.lot_history lh
            JOIN scm_inv_service.inv_header ih ON ih.id = lh.inv_header_id
            WHERE lh.company_id = :companyId AND lh.status = 1 AND ih.status = 1
              AND ih.trans_date >= :fromDate AND ih.trans_date < :toDate
              AND (:itemIdsEmpty = true OR lh.item_id IN (:itemIds))
              AND (:siteIdsEmpty = true OR lh.site_id IN (:siteIds))
            GROUP BY lh.item_id, lh.site_id
            """, nativeQuery = true)
    List<Object[]> findNetAmountBySiteInRange(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty,
            @Param("siteIds") List<Long> siteIds,
            @Param("siteIdsEmpty") boolean siteIdsEmpty
    );

    @Query(value = """
            SELECT lh.item_id, lh.site_id,
              SUM(CASE WHEN lh.command = 'INCREASE' THEN COALESCE(lh.total_amount, 0)
                       ELSE -COALESCE(lh.total_amount, 0) END) AS net_amount
            FROM scm_inv_service.lot_history lh
            JOIN scm_inv_service.inv_header ih ON ih.id = lh.inv_header_id
            WHERE lh.company_id = :companyId AND lh.status = 1 AND ih.status = 1
              AND ih.trans_date < :asOf
              AND (:itemIdsEmpty = true OR lh.item_id IN (:itemIds))
              AND (:siteIdsEmpty = true OR lh.site_id IN (:siteIds))
            GROUP BY lh.item_id, lh.site_id
            """, nativeQuery = true)
    List<Object[]> findNetAmountBySiteUpTo(
            @Param("companyId") Long companyId,
            @Param("asOf") Instant asOf,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty,
            @Param("siteIds") List<Long> siteIds,
            @Param("siteIdsEmpty") boolean siteIdsEmpty
    );

    @Query(value = """
            WITH RECURSIVE descendants(id, parent_id, lot_id) AS (
                SELECT history.id, history.parent_id, history.lot_id
                FROM {h-schema}lot_history history
                JOIN {h-schema}lot_master lot ON lot.id = history.lot_id
                WHERE history.company_id = :companyId AND lot.code = :lotCode AND history.status = 1
            
                UNION ALL
            
                SELECT lh.id, lh.parent_id, lh.lot_id
                FROM {h-schema}lot_history lh
                INNER JOIN descendants d ON lh.parent_id = d.lot_id
                WHERE lh.company_id = :companyId AND lh.status = 1
            ),
            ancestors(id, parent_id, lot_id) AS (
                SELECT history.id, history.parent_id, history.lot_id
                FROM {h-schema}lot_history history
                JOIN {h-schema}lot_master lot ON lot.id = history.lot_id
                WHERE history.company_id = :companyId AND lot.code = :lotCode AND history.status = 1
            
                UNION ALL
            
                SELECT lh.id, lh.parent_id, lh.lot_id
                FROM {h-schema}lot_history lh
                INNER JOIN ancestors a ON lh.lot_id = a.parent_id
                WHERE lh.company_id = :companyId AND lh.status = 1
            ),
            all_related_lots AS (
                SELECT lot_id FROM descendants
                UNION
                SELECT lot_id FROM ancestors
            )
            SELECT lh.*
            FROM {h-schema}lot_history lh
            INNER JOIN all_related_lots ar ON lh.lot_id = ar.lot_id
            WHERE lh.company_id = :companyId AND lh.status = 1
            ORDER BY lh.trans_date ASC, lh.create_date ASC
            """, nativeQuery = true)
    List<LotHistory> findLotLineage(
            @Param("companyId") Long companyId,
            @Param("lotCode") String lotCode
    );

}
