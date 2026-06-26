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

    Page<LotHistory> findByCompanyIdAndLotMasterId(Long companyId, Long lotMasterId, Pageable pageable);

    Page<LotHistory> findByCompanyIdAndLotCode(Long companyId, String lotCode, Pageable pageable);

    /**
     * Tìm tất cả LotDetail theo lotMasterId, sắp xếp theo ngày giao dịch tăng dần
     *
     * @param lotMasterId ID của lot master
     * @return Danh sách LotDetail theo thứ tự thời gian
     */
    Page<LotHistory> findByLotMasterIdOrderByCreateDateDesc(Long lotMasterId, Pageable pageable);

    Page<LotHistory> findByLotCodeOrderByCreateDateDesc(String lotCode, Pageable pageable);

    @Query(value = """
            WITH RECURSIVE descendants AS (
                SELECT id, parent_id, lot_master_id
                FROM {h-schema}lot_history
                WHERE company_id = :companyId AND lot_master_id = :lotMasterId AND status = 1
                
                UNION ALL
                
                SELECT lh.id, lh.parent_id, lh.lot_master_id
                FROM {h-schema}lot_history lh
                INNER JOIN descendants d ON lh.parent_id = d.lot_master_id
                WHERE lh.company_id = :companyId AND lh.status = 1
            ),
            ancestors AS (
                SELECT id, parent_id, lot_master_id
                FROM {h-schema}lot_history
                WHERE company_id = :companyId AND lot_master_id = :lotMasterId AND status = 1
                
                UNION ALL
                
                SELECT lh.id, lh.parent_id, lh.lot_master_id
                FROM {h-schema}lot_history lh
                INNER JOIN ancestors a ON lh.lot_master_id = a.parent_id
                WHERE lh.company_id = :companyId AND lh.status = 1
            ),
            all_related_lots AS (
                SELECT lot_master_id FROM descendants
                UNION
                SELECT lot_master_id FROM ancestors
            )
            SELECT lh.*
            FROM {h-schema}lot_history lh
            INNER JOIN all_related_lots ar ON lh.lot_master_id = ar.lot_master_id
            WHERE lh.company_id = :companyId AND lh.status = 1
            ORDER BY lh.trans_date ASC, lh.create_date ASC
            """, nativeQuery = true)
    List<LotHistory> findLotLineage(
            @Param("companyId") Long companyId,
            @Param("lotMasterId") Long lotMasterId
    );

}
