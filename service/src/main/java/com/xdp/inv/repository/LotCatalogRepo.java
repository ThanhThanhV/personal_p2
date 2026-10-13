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
import java.util.Set;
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
     * SQL eligibility dùng chung cho combobox và receipt để tránh lệch quy tắc binding.
     */
    String ELIGIBLE_QUERY = """
            SELECT c.id AS "catalogId", c.code AS "code", c.name AS "name",
                   c.valid_from AS "validFrom", c.valid_to AS "validTo",
                   CASE WHEN b.id IS NULL THEN 'UNUSED' ELSE 'MATCHED' END AS "usageStatus",
                   lm.id AS "lotId", b.binding_level AS "bindingLevel",
                   CASE WHEN b.binding_level = 'WAREHOUSE' THEN b.id END AS "warehouseBindingId",
                   CASE WHEN b.binding_level = 'LOCATION' THEN b.id END AS "locationBindingId",
                   b.location_id AS "matchedLocationId",
                   c.manufactured_at AS "manufacturedAt", c.expired_at AS "expiredAt"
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
            """;

    @Query(value = ELIGIBLE_QUERY + " ORDER BY c.valid_from, c.code", nativeQuery = true)
    List<EligibleLotCatalogProjection> findEligibleNative(
            @Param("companyId") Long companyId,
            @Param("itemId") Long itemId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("businessTime") Instant businessTime);

    /**
     * Receipt chỉ đọc mã lô đã chọn, không quét toàn bộ danh mục như combobox.
     */
    @Query(value = ELIGIBLE_QUERY + " AND c.id IN (:catalogIds) ORDER BY c.valid_from, c.code", nativeQuery = true)
    List<EligibleLotCatalogProjection> findReceiptEligibleNative(
            @Param("companyId") Long companyId,
            @Param("itemId") Long itemId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("businessTime") Instant businessTime,
            @Param("catalogIds") Set<Long> catalogIds);

    default List<EligibleLotCatalogResponse> findReceiptEligible(
            Long companyId, Long itemId, Long siteId, Long warehouseId,
            Long locationId, Instant businessTime, Set<Long> catalogIds) {
        if (catalogIds.isEmpty()) {
            return List.of();
        }
        return toEligibleResponses(findReceiptEligibleNative(
                companyId, itemId, siteId, warehouseId, locationId, businessTime, catalogIds));
    }

    default List<EligibleLotCatalogResponse> findEligible(
            Long companyId, Long itemId, Long siteId, Long warehouseId,
            Long locationId, Instant businessTime) {
        return toEligibleResponses(findEligibleNative(
                companyId, itemId, siteId, warehouseId, locationId, businessTime));
    }

    private static List<EligibleLotCatalogResponse> toEligibleResponses(List<EligibleLotCatalogProjection> rows) {
        return rows.stream()
                .map(value -> new EligibleLotCatalogResponse(
                        value.getCatalogId(), value.getCode(), value.getName(),
                        value.getValidFrom().toInstant(), value.getValidTo().toInstant(),
                        value.getUsageStatus(), value.getLotId(), value.getBindingLevel(),
                        value.getWarehouseBindingId(), value.getLocationBindingId(), value.getMatchedLocationId(),
                        value.getManufacturedAt() == null ? null
                                : value.getManufacturedAt().toInstant(),
                        value.getExpiredAt() == null ? null : value.getExpiredAt().toInstant()))
                .collect(Collectors.toList());
    }
}
