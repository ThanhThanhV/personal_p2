package com.xdp.inv.mcp.repository;

import com.xdp.inv.model.LotMaster;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Set;

/**
 * Tra lô theo scope đã xác thực, không JOIN danh mục legacy và không tải toàn bộ trước paging.
 */
@Transactional(readOnly = true)
public interface InvLotQueryRepository extends Repository<LotMaster, Long> {
    /**
     * Lọc scope, HSD và số dư trước khi phân trang; không cắt trang rồi mới bỏ lô đã hết hạn.
     */
    @Query("""
            SELECT lot FROM LotMaster lot
            WHERE lot.companyId = :companyId AND lot.status = 1
              AND lot.siteId IN :siteIds AND lot.itemId IN :itemIds
              AND (:allWarehouses = TRUE OR lot.warehouseId IN :warehouseIds)
              AND (CAST(:expiryAfter AS Instant) IS NULL OR lot.expiredDate > :expiryAfter)
              AND (CAST(:expiry AS Instant) IS NULL OR lot.expiredDate <= :expiry)
              AND (:remainingOnly = FALSE OR lot.available > 0)
            ORDER BY lot.expiredDate ASC NULLS LAST, lot.id
            """)
    Page<LotMaster> search(@Param("companyId") Long companyId, @Param("siteIds") Set<Long> siteIds,
                           @Param("itemIds") Set<Long> itemIds, @Param("warehouseIds") Set<Long> warehouseIds,
                           @Param("allWarehouses") boolean allWarehouses, @Param("expiryAfter") Instant expiryAfter,
                           @Param("expiry") Instant expiry,
                           @Param("remainingOnly") boolean remainingOnly, Pageable pageable);
}
