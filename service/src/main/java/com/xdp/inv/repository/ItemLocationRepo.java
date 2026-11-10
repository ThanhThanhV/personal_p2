package com.xdp.inv.repository;

import com.xdp.inv.dto.response.ItemLocationViewDTO;
import com.xdp.inv.dto.projection.PickingLocationStock;
import com.xdp.inv.model.ItemLocation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Collection;
import java.util.stream.Stream;
import java.util.Set;

@Repository
public interface ItemLocationRepo extends JpaRepository<ItemLocation, Long> {

    /** Giai đoạn 2: projection cũ JOIN danh mục Kho, giữ để đối chiếu.
    @Query("""
            SELECT il.id AS id,
                   il.siteId AS siteId, s.code AS siteCode, s.name AS siteName,
                   il.warehouseId AS warehouseId, w.code AS warehouseCode, w.name AS warehouseName, w.type AS warehouseType,
                   il.locationId AS locationId, loc.code AS locationCode, loc.name AS locationName,
                   COALESCE(il.locationType, loc.type) AS locationType,
                   loc.pathCode AS locationPathCode, loc.pathName AS locationPathName, loc.policy AS locationPolicy,
                   il.itemId AS itemId, i.code AS itemCode, i.sku AS itemSku, i.name AS itemName,
                   il.lotId AS lotId, lot.code AS lotCode, lot.receiverDate AS lotReceiverDate, lot.expiredDate AS lotExpiredDate,
                   il.unit AS unit, il.onHand AS onHand, il.allocated AS allocated, il.available AS available,
                   il.allocatedSo AS allocatedSo, il.allocatedGi AS allocatedGi,
                   il.status AS status, il.createDate AS createDate, il.modifiedDate AS modifiedDate
            FROM ItemLocation il
            JOIN Site s ON s.id = il.siteId AND s.companyId = il.companyId
            JOIN Warehouse w ON w.id = il.warehouseId AND w.companyId = il.companyId
            JOIN WarehouseLocation loc ON loc.id = il.locationId AND loc.companyId = il.companyId
            JOIN Item i ON i.id = il.itemId AND i.companyId = il.companyId
            LEFT JOIN LotMaster lot ON lot.id = il.lotId AND lot.companyId = il.companyId
            WHERE il.companyId = :cid
              AND (:keyword = '' OR
                   LOWER(COALESCE(s.code, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(s.name, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(w.code, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(w.name, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(loc.code, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(loc.name, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(loc.pathCode, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(i.code, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(i.sku, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(i.name, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(lot.code, '')) LIKE LOWER(CONCAT('%', :keyword, '%')))
              AND (-1L IN :ids OR il.id IN :ids)
              AND (-1L IN :siteIds OR il.siteId IN :siteIds)
              AND (-1L IN :warehouseIds OR il.warehouseId IN :warehouseIds)
              AND (-1L IN :locationIds OR il.locationId IN :locationIds)
              AND (-1L IN :itemIds OR il.itemId IN :itemIds)
              AND ('#' IN :siteCodes OR s.code IN :siteCodes)
              AND ('#' IN :warehouseCodes OR w.code IN :warehouseCodes)
              AND ('#' IN :locationCodes OR loc.code IN :locationCodes OR loc.pathCode IN :locationCodes)
              AND ('#' IN :itemCodes OR i.code IN :itemCodes)
              AND ('#' IN :locationTypes OR COALESCE(il.locationType, loc.type) IN :locationTypes)
              AND ('#' IN :units OR il.unit IN :units)
              AND (-1 IN :statuses OR il.status IN :statuses)
              AND (
                    ((-1L IN :lotIds) AND ('#' IN :lotCodes) AND (:includeWithoutLot = TRUE OR il.lotId IS NOT NULL))
                    OR (il.lotId IS NOT NULL AND (-1L IN :lotIds OR il.lotId IN :lotIds) AND ('#' IN :lotCodes OR lot.code IN :lotCodes))
                    OR (:includeWithoutLot = TRUE AND il.lotId IS NULL)
                  )
              AND (:includeZero = TRUE OR COALESCE(il.onHand, 0) <> 0 OR COALESCE(il.allocated, 0) <> 0 OR COALESCE(il.available, 0) <> 0)
            ORDER BY il.modifiedDate DESC, il.id DESC
            """)
    Page<ItemLocationViewProjection> searchView(
            @Param("cid") Long cid,
            @Param("keyword") String keyword,
            @Param("ids") Set<Long> ids,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("locationIds") Set<Long> locationIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("lotIds") Set<Long> lotIds,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("locationCodes") Set<String> locationCodes,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("lotCodes") Set<String> lotCodes,
            @Param("locationTypes") Set<String> locationTypes,
            @Param("units") Set<String> units,
            @Param("statuses") Set<Integer> statuses,
            @Param("includeWithoutLot") Boolean includeWithoutLot,
            @Param("includeZero") Boolean includeZero,
            Pageable pageable
    );
     */
    @Query("""
            SELECT NEW com.xdp.inv.dto.response.ItemLocationViewDTO(
                il.id,
                il.siteId,
                il.warehouseId,
                il.locationId,
                il.locationType,
                il.itemId,
                il.lotId,
                lot.code,
                lot.receiverDate,
                lot.expiredDate,
                il.unit,
                il.onHand,
                il.allocated,
                il.available,
                il.allocatedSo,
                il.allocatedGi,
                il.status,
                il.createDate,
                il.modifiedDate
            )
            FROM ItemLocation il
            LEFT JOIN LotMaster lot ON lot.id = il.lotId AND lot.companyId = il.companyId
            WHERE il.companyId = :cid
              AND (:keyword = ''
                   OR il.itemId IN :keywordItemIds
                   OR il.siteId IN :keywordSiteIds
                   OR il.warehouseId IN :keywordWarehouseIds
                   OR il.locationId IN :keywordLocationIds
                   OR LOWER(COALESCE(lot.code, '')) LIKE LOWER(CONCAT('%', :keyword, '%')))
              AND (-1L IN :ids OR il.id IN :ids)
              AND (-1L IN :siteIds OR il.siteId IN :siteIds)
              AND (-1L IN :warehouseIds OR il.warehouseId IN :warehouseIds)
              AND (-1L IN :locationIds OR il.locationId IN :locationIds)
              AND (-1L IN :itemIds OR il.itemId IN :itemIds)
              AND ('#' IN :locationTypes OR il.locationType IN :locationTypes
                   OR (il.locationType IS NULL AND il.locationId IN :locationTypeIds))
              AND ('#' IN :units OR il.unit IN :units)
              AND (-1 IN :statuses OR il.status IN :statuses)
              AND (
                    ((-1L IN :lotIds) AND ('#' IN :lotCodes) AND (:includeWithoutLot = TRUE OR il.lotId IS NOT NULL))
                    OR (il.lotId IS NOT NULL AND (-1L IN :lotIds OR il.lotId IN :lotIds) AND ('#' IN :lotCodes OR lot.code IN :lotCodes))
                    OR (:includeWithoutLot = TRUE AND il.lotId IS NULL)
                  )
              AND (:includeZero = TRUE OR COALESCE(il.onHand, 0) <> 0 OR COALESCE(il.allocated, 0) <> 0 OR COALESCE(il.available, 0) <> 0)
            ORDER BY il.modifiedDate DESC, il.id DESC
            """)
    Page<ItemLocationViewDTO> searchView(
            @Param("cid") Long cid,
            @Param("keyword") String keyword,
            @Param("keywordItemIds") Set<Long> keywordItemIds,
            @Param("keywordSiteIds") Set<Long> keywordSiteIds,
            @Param("keywordWarehouseIds") Set<Long> keywordWarehouseIds,
            @Param("keywordLocationIds") Set<Long> keywordLocationIds,
            @Param("ids") Set<Long> ids,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("locationIds") Set<Long> locationIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("lotIds") Set<Long> lotIds,
            @Param("lotCodes") Set<String> lotCodes,
            @Param("locationTypes") Set<String> locationTypes,
            @Param("locationTypeIds") Set<Long> locationTypeIds,
            @Param("units") Set<String> units,
            @Param("statuses") Set<Integer> statuses,
            @Param("includeWithoutLot") Boolean includeWithoutLot,
            @Param("includeZero") Boolean includeZero,
            Pageable pageable
    );

    Optional<ItemLocation> findByCompanyIdAndSiteIdAndWarehouseIdAndLocationIdAndItemIdAndLotId(
            Long companyId, Long siteId, Long warehouseId, Long locationId, Long itemId, Long lotId
    );

    /** Đọc số dư mới theo chunk ứng viên Picking; tenant và đủ scope được bind rõ ràng. */
    @Query("""
            SELECT new com.xdp.inv.dto.projection.PickingLocationStock(
                il.siteId, il.warehouseId, il.locationId, il.itemId, il.lotId, il.onHand)
            FROM ItemLocation il
            WHERE il.companyId = :companyId
              AND il.siteId IN :siteIds AND il.warehouseId IN :warehouseIds
              AND il.locationId IN :locationIds AND il.itemId IN :itemIds AND il.lotId IN :lotIds
            """)
    List<PickingLocationStock> findPickingStocks(
            @Param("companyId") Long companyId, @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds, @Param("locationIds") Set<Long> locationIds,
            @Param("itemIds") Set<Long> itemIds, @Param("lotIds") Set<Long> lotIds);

    Optional<ItemLocation> findByCompanyIdAndSiteIdAndWarehouseIdAndLocationIdAndItemId(
            Long companyId, Long siteId, Long warehouseId, Long locationId, Long itemId
    );

    List<ItemLocation> findByCompanyIdAndLocationId(Long companyId, Long locationId);

    List<ItemLocation> findByCompanyIdAndWarehouseIdAndLocationIdIn(Long companyId, Long warehouseId, List<Long> locationIds);

    List<ItemLocation> findAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
            Long companyId, Collection<Long> siteIds, Collection<Long> warehouseIds,
            Collection<Long> locationIds, Collection<Long> itemIds
    );

    Stream<ItemLocation> streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
            Long companyId, Collection<Long> siteIds, Collection<Long> warehouseIds,
            Collection<Long> locationIds, Collection<Long> itemIds
    );

    /**
     * Load physical picking candidates without constraining the location.
     * The current location in {@code item_location} is authoritative after put-away;
     * the location carried by the original GR/GI transaction may be stale.
     */
    Stream<ItemLocation> streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(
            Long companyId, Collection<Long> siteIds, Collection<Long> warehouseIds,
            Collection<Long> itemIds
    );

    @Query("""
            SELECT DISTINCT row.itemId, row.siteId, row.warehouseId, row.locationId
            FROM ItemLocation row
            WHERE row.companyId = :cid
              AND (-1L IN :ids OR row.id IN :ids)
              AND (-1L IN :siteIds OR row.siteId IN :siteIds)
              AND (-1L IN :warehouseIds OR row.warehouseId IN :warehouseIds)
              AND (-1L IN :locationIds OR row.locationId IN :locationIds)
              AND (-1L IN :itemIds OR row.itemId IN :itemIds)
              AND (-1 IN :statuses OR row.status IN :statuses)
            """)
    List<Object[]> findCatalogDimensions(@Param("cid") Long cid, @Param("ids") Set<Long> ids,
            @Param("siteIds") Set<Long> siteIds, @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("locationIds") Set<Long> locationIds, @Param("itemIds") Set<Long> itemIds,
            @Param("statuses") Set<Integer> statuses);
}
