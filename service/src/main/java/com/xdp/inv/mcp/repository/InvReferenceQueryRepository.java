package com.xdp.inv.mcp.repository;

import com.xdp.inv.model.InvHeader;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

/**
 * Truy vết GR → phiếu Kho từ tham chiếu dòng đã lưu; quyền toàn phiếu áp dụng trước COUNT/paging.
 */
@Transactional(readOnly = true)
public interface InvReferenceQueryRepository extends Repository<InvHeader, Long> {
    @Query("""
            SELECT header FROM InvHeader header
            WHERE header.companyId = :companyId AND header.transType = 'GR-PO'
              AND (header.refType IS NULL OR header.refType NOT IN ('DOCUMENT-CANCEL', 'DOCUMENT-REPOST'))
              AND EXISTS (
                SELECT 1 FROM InvTransaction line
                WHERE line.companyId = header.companyId AND line.invHeaderId = header.id
                  AND line.refHeaderCode = :grCode
                  AND line.siteId IN :siteIds
                  AND (:allWarehouses = TRUE OR line.warehouseId IN :warehouseIds)
              )
              AND NOT EXISTS (
                SELECT 1 FROM InvTransaction outsideLine
                WHERE outsideLine.companyId = header.companyId AND outsideLine.invHeaderId = header.id
                  AND (outsideLine.siteId IS NULL OR outsideLine.siteId NOT IN :siteIds
                    OR (outsideLine.toWarehouseId IS NOT NULL AND outsideLine.toSiteId IS NULL)
                    OR (outsideLine.toSiteId IS NOT NULL AND outsideLine.toSiteId NOT IN :siteIds))
              )
            ORDER BY header.documentDate DESC, header.id DESC
            """)
    Page<InvHeader> receipts(@Param("companyId") Long companyId, @Param("grCode") String grCode,
                             @Param("siteIds") Set<Long> siteIds,
                             @Param("warehouseIds") Set<Long> warehouseIds,
                             @Param("allWarehouses") boolean allWarehouses, Pageable pageable);
}
