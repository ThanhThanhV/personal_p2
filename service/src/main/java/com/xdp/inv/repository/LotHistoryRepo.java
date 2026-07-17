package com.xdp.inv.repository;

import com.xdp.inv.model.LotHistory;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface LotHistoryRepo extends BaseRepo<LotHistory, Long> {

    @Query("SELECT history FROM LotHistory history JOIN LotMaster lot ON lot.id = history.lotId WHERE history.companyId = :companyId AND lot.code = :lotCode")
    Page<LotHistory> findByCompanyIdAndLotCode(@Param("companyId") Long companyId, @Param("lotCode") String lotCode, Pageable pageable);

    @Query("SELECT history FROM LotHistory history JOIN LotMaster lot ON lot.id = history.lotId WHERE lot.code = :lotCode ORDER BY history.createDate DESC")
    Page<LotHistory> findByLotCodeOrderByCreateDateDesc(@Param("lotCode") String lotCode, Pageable pageable);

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
