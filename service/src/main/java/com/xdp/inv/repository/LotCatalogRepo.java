package com.xdp.inv.repository;

import com.xdp.inv.dto.response.EligibleLotCatalogResponse;
import com.xdp.inv.model.LotCatalog;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface LotCatalogRepo extends BaseRepo<LotCatalog, Long> {
    Optional<LotCatalog> findByCompanyIdAndId(Long companyId, Long id);

    boolean existsByCompanyIdAndNormalizedCodeAndIdNot(
            Long companyId, String normalizedCode, Long excludedId);

    @Query("""
            SELECT c FROM LotCatalog c
            WHERE c.companyId = :companyId
              AND (:keyword IS NULL OR UPPER(c.code) LIKE UPPER(CONCAT('%', :keyword, '%'))
                   OR UPPER(COALESCE(c.name, '')) LIKE UPPER(CONCAT('%', :keyword, '%')))
              AND (:filterStates = false OR c.state IN :states)
              AND (:filterStatuses = false OR c.status IN :statuses)
            """)
    Page<LotCatalog> search(@Param("companyId") Long companyId,
                            @Param("keyword") String keyword,
                            @Param("filterStates") boolean filterStates,
                            @Param("states") List<String> states,
                            @Param("filterStatuses") boolean filterStatuses,
                            @Param("statuses") List<Integer> statuses,
                            Pageable pageable);

    /**
     * Trả catalog chưa từng bind hoặc đã bind đúng Item–Site–Warehouse đang chọn.
     * Catalog đã có WAREHOUSE binding ở bộ chiều khác bị loại khỏi kết quả.
     */
    @Query("""
            SELECT new com.xdp.inv.dto.response.EligibleLotCatalogResponse(
                c.id, c.code, c.name, c.validFrom, c.validTo,
                CASE WHEN b.id IS NULL THEN 'UNUSED'
                     WHEN :locationId IS NULL THEN 'MATCHED'
                     WHEN lb.id IS NULL THEN 'WAREHOUSE_MATCHED'
                     ELSE 'LOCATION_MATCHED' END,
                lm.id,
                CASE WHEN lb.id IS NULL THEN b.bindingLevel ELSE lb.bindingLevel END,
                b.id, lb.id, lb.locationId)
            FROM LotCatalog c
            LEFT JOIN LotBinding b ON b.companyId = :companyId
                AND b.lotCatalogId = c.id
                AND b.bindingLevel = 'WAREHOUSE'
                AND b.itemId = :itemId
                AND b.siteId = :siteId
                AND b.warehouseId = :warehouseId
                AND b.state = 'ACTIVE' AND b.status = 1
            LEFT JOIN LotMaster lm ON lm.companyId = :companyId
                AND lm.lotBindingId = b.id AND lm.status = 1
            LEFT JOIN LotBinding lb ON lb.companyId = :companyId
                AND lb.parentBindingId = b.id
                AND lb.bindingLevel = 'LOCATION'
                AND lb.locationId = :locationId
                AND lb.state = 'ACTIVE' AND lb.status = 1
            WHERE c.companyId = :companyId
              AND c.state = 'ACTIVE' AND c.status = 1
              AND c.validFrom <= :businessTime
              AND c.validTo > :businessTime
              AND (c.expiredAt IS NULL OR c.expiredAt > :businessTime)
              AND NOT EXISTS (
                    SELECT other.id FROM LotBinding other
                    WHERE other.companyId = :companyId
                      AND other.lotCatalogId = c.id
                      AND other.bindingLevel = 'WAREHOUSE'
                      AND other.state = 'ACTIVE' AND other.status = 1
                      AND (other.itemId <> :itemId OR other.siteId <> :siteId
                           OR other.warehouseId <> :warehouseId)
              )
            ORDER BY c.validFrom, c.code
            """)
    List<EligibleLotCatalogResponse> findEligible(
            @Param("companyId") Long companyId,
            @Param("itemId") Long itemId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("businessTime") Instant businessTime);
}
