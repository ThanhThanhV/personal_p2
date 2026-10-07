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
import java.util.stream.Collectors;

@Repository
public interface LotCatalogRepo extends BaseRepo<LotCatalog, Long> {
    Optional<LotCatalog> findByCompanyIdAndId(Long companyId, Long id);

    Optional<LotCatalog> findByCompanyIdAndNormalizedCode(Long companyId, String normalizedCode);

    boolean existsByCompanyIdAndNormalizedCodeAndIdNot(
            Long companyId, String normalizedCode, Long excludedId);

    @Query("""
            SELECT c FROM LotCatalog c
            WHERE c.companyId = :companyId
              AND (:filterKeyword = false
                   OR UPPER(c.code) LIKE CONCAT('%', :keyword, '%')
                   OR UPPER(COALESCE(c.name, '')) LIKE CONCAT('%', :keyword, '%'))
              AND (:filterStatuses = false OR c.status IN :statuses)
            """)
    Page<LotCatalog> search(@Param("companyId") Long companyId,
                            @Param("filterKeyword") boolean filterKeyword,
                            @Param("keyword") String keyword,
                            @Param("filterStatuses") boolean filterStatuses,
                            @Param("statuses") List<Integer> statuses,
                            Pageable pageable);

    /**
     * Trả catalog chưa từng bind hoặc đã bind đúng Item–Site–Warehouse đang chọn.
     * Catalog đã có WAREHOUSE binding ở bộ chiều khác bị loại khỏi kết quả.
     */
    @Query(value = """
            SELECT c.id AS "catalogId", c.code AS "code", c.name AS "name",
                   c.valid_from AS "validFrom", c.valid_to AS "validTo",
                   CASE WHEN b.id IS NULL THEN 'UNUSED' ELSE 'MATCHED' END AS "usageStatus",
                   lm.id AS "lotId", b.binding_level AS "bindingLevel",
                   CASE WHEN b.binding_level = 'WAREHOUSE' THEN b.id END AS "warehouseBindingId",
                   CASE WHEN b.binding_level = 'LOCATION' THEN b.id END AS "locationBindingId",
                   b.location_id AS "matchedLocationId"
            FROM {h-schema}lot_catalog c
            LEFT JOIN {h-schema}lot_binding b ON b.company_id = :companyId
                AND b.lot_catalog_id = c.id
                AND b.item_id = :itemId AND b.site_id = :siteId
                AND b.warehouse_id = :warehouseId
                AND b.state = 'ACTIVE' AND b.status = 1
                AND ((CAST(:locationId AS BIGINT) IS NULL
                      AND b.binding_level = 'WAREHOUSE' AND b.location_id IS NULL)
                  OR (CAST(:locationId AS BIGINT) IS NOT NULL
                      AND b.binding_level = 'LOCATION'
                      AND b.location_id = CAST(:locationId AS BIGINT)))
            LEFT JOIN {h-schema}lot_master lm ON lm.company_id = :companyId
                AND lm.lot_binding_id = b.id AND lm.status = 1
            WHERE c.company_id = :companyId AND c.status = 1
              AND c.valid_from <= CAST(:businessTime AS TIMESTAMP WITH TIME ZONE)
              AND c.valid_to > CAST(:businessTime AS TIMESTAMP WITH TIME ZONE)
              AND (c.expired_at IS NULL OR c.expired_at > CAST(:businessTime AS TIMESTAMP WITH TIME ZONE))
              AND (b.id IS NOT NULL OR NOT EXISTS (
                    SELECT 1 FROM {h-schema}lot_binding other
                    WHERE other.company_id = :companyId AND other.lot_catalog_id = c.id
                      AND other.state = 'ACTIVE' AND other.status = 1
              ))
            ORDER BY c.valid_from, c.code
            """, nativeQuery = true)
    List<EligibleLotCatalogProjection> findEligibleNative(
            @Param("companyId") Long companyId,
            @Param("itemId") Long itemId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("businessTime") Instant businessTime);

    default List<EligibleLotCatalogResponse> findEligible(
            Long companyId, Long itemId, Long siteId, Long warehouseId,
            Long locationId, Instant businessTime) {
        return findEligibleNative(companyId, itemId, siteId, warehouseId, locationId, businessTime)
                .stream()
                .map(value -> new EligibleLotCatalogResponse(value.getCatalogId(), value.getCode(), value.getName(),
                        value.getValidFrom().toInstant(), value.getValidTo().toInstant(), value.getUsageStatus(), value.getLotId(),
                        value.getBindingLevel(), value.getWarehouseBindingId(), value.getLocationBindingId(),
                        value.getMatchedLocationId()))
                .collect(Collectors.toList());
    }
}
