package com.xdp.inv.mcp.repository;

import com.xdp.inv.model.InvTransaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Set;

/**
 * Chỉ đọc dòng chứng từ, dùng entity/mapping hiện hữu và phân trang tại database.
 */
public interface InvDocumentLineRepository extends Repository<InvTransaction, Long> {
    /**
     * Đọc đúng một trang dòng theo tenant và phiếu, thứ tự ID ổn định giữa các lượt paging.
     */
    @Query("""
            SELECT line FROM InvTransaction line
            WHERE line.companyId = :companyId AND line.invHeaderId = :headerId
            ORDER BY line.id
            """)
    Page<InvTransaction> findLines(@Param("companyId") Long companyId, @Param("headerId") Long headerId,
                                   Pageable pageable);

    /**
     * Đếm dòng vượt scope, gồm site đích và trường hợp có kho đích nhưng không xác định được site đích.
     */
    @Query("""
            SELECT COUNT(line) FROM InvTransaction line
            WHERE line.companyId = :companyId AND line.invHeaderId = :headerId
              AND (line.siteId IS NULL OR line.siteId NOT IN :siteIds
                   OR (line.toWarehouseId IS NOT NULL AND line.toSiteId IS NULL)
                   OR (line.toSiteId IS NOT NULL AND line.toSiteId NOT IN :siteIds))
            """)
    long countOutsideSites(@Param("companyId") Long companyId, @Param("headerId") Long headerId,
                           @Param("siteIds") Set<Long> siteIds);
}
