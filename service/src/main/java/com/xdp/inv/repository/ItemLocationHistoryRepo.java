package com.xdp.inv.repository;

import com.xdp.inv.dto.response.ItemLocationHistoryViewDTO;
import com.xdp.inv.model.ItemLocationHistory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Set;

@Repository
public interface ItemLocationHistoryRepo extends JpaRepository<ItemLocationHistory, Long> {

    /** Giai đoạn 2: projection cũ JOIN danh mục Kho, giữ để đối chiếu.
    @Query("""
            SELECT h.id AS id, h.itemLocationId AS itemLocationId,
                   h.siteId AS siteId, s.code AS siteCode, s.name AS siteName,
                   h.warehouseId AS warehouseId, w.code AS warehouseCode, w.name AS warehouseName,
                   h.locationId AS locationId, loc.code AS locationCode, loc.name AS locationName,
                   loc.type AS locationType, loc.pathCode AS locationPathCode, loc.pathName AS locationPathName,
                   h.itemId AS itemId, i.code AS itemCode, i.sku AS itemSku, i.name AS itemName,
                   h.lotId AS lotId, lot.code AS lotCode, lot.receiverDate AS lotReceiverDate, lot.expiredDate AS lotExpiredDate,
                   h.invHeaderId AS invHeaderId, ih.code AS invHeaderCode, ih.documentNo AS documentNo,
                   ih.transaction AS headerTransaction, ih.transCode AS headerTransCode,
                   ih.refType AS headerRefType, ih.refCode AS headerRefCode, ih.status AS headerStatus,
                   h.invTransactionId AS invTransactionId, it.code AS invTransactionCode,
                   it.refCode AS invTransactionRefCode, it.refHeaderCode AS invTransactionRefHeaderCode,
                   h.lotTransactionId AS lotTransactionId, lt.refCode AS lotTransactionRefCode,
                   lt.refType AS lotTransactionRefType, lt.action AS lotTransactionAction,
                   h.transType AS transType, h.unit AS unit, h.transDate AS transDate, h.quantity AS quantity,
                   CASE WHEN h.command = 'DECREASE' THEN -h.quantity ELSE h.quantity END AS signedQuantity,
                   h.onHand AS onHand, h.allocated AS allocated, h.available AS available,
                   h.command AS command, h.action AS action, h.refHeaderCode AS refHeaderCode, h.refId AS refId,
                   h.cancelled AS cancelled, h.status AS status, h.createDate AS createDate, h.modifiedDate AS modifiedDate
            FROM ItemLocationHistory h
            JOIN Site s ON s.id = h.siteId AND s.companyId = h.companyId
            JOIN Warehouse w ON w.id = h.warehouseId AND w.companyId = h.companyId
            JOIN WarehouseLocation loc ON loc.id = h.locationId AND loc.companyId = h.companyId
            JOIN Item i ON i.id = h.itemId AND i.companyId = h.companyId
            LEFT JOIN LotMaster lot ON lot.id = h.lotId AND lot.companyId = h.companyId
            LEFT JOIN InvHeader ih ON ih.id = h.invHeaderId AND ih.companyId = h.companyId
            LEFT JOIN InvTransaction it ON it.id = h.invTransactionId AND it.companyId = h.companyId
            LEFT JOIN LotTransaction lt ON lt.id = h.lotTransactionId AND lt.companyId = h.companyId
            WHERE h.companyId = :cid
              AND (:keyword = '' OR
                   LOWER(COALESCE(s.code, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(w.code, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(loc.code, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(loc.pathCode, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(i.code, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(i.sku, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(i.name, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(lot.code, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(ih.code, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(ih.documentNo, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(h.refHeaderCode, '')) LIKE LOWER(CONCAT('%', :keyword, '%')))
              AND (-1L IN :ids OR h.id IN :ids)
              AND (-1L IN :itemLocationIds OR h.itemLocationId IN :itemLocationIds)
              AND (-1L IN :siteIds OR h.siteId IN :siteIds)
              AND (-1L IN :warehouseIds OR h.warehouseId IN :warehouseIds)
              AND (-1L IN :locationIds OR h.locationId IN :locationIds)
              AND (-1L IN :itemIds OR h.itemId IN :itemIds)
              AND (-1L IN :invHeaderIds OR h.invHeaderId IN :invHeaderIds)
              AND (-1L IN :invTransactionIds OR h.invTransactionId IN :invTransactionIds)
              AND ('#' IN :siteCodes OR s.code IN :siteCodes)
              AND ('#' IN :warehouseCodes OR w.code IN :warehouseCodes)
              AND ('#' IN :locationCodes OR loc.code IN :locationCodes OR loc.pathCode IN :locationCodes)
              AND ('#' IN :itemCodes OR i.code IN :itemCodes)
              AND (((-1L IN :lotIds) AND ('#' IN :lotCodes)) OR
                   (h.lotId IS NOT NULL AND (-1L IN :lotIds OR h.lotId IN :lotIds) AND ('#' IN :lotCodes OR lot.code IN :lotCodes)))
              AND ('#' IN :transTypes OR h.transType IN :transTypes)
              AND ('#' IN :commands OR h.command IN :commands)
              AND ('#' IN :actions OR h.action IN :actions)
              AND (:filterTransDateFrom = FALSE OR h.transDate >= :transDateFrom)
              AND (:filterTransDateTo = FALSE OR h.transDate <= :transDateTo)
              AND (:filterCancelled = FALSE OR COALESCE(h.cancelled, FALSE) = :cancelled)
              AND (-1 IN :statuses OR h.status IN :statuses)
            ORDER BY h.transDate DESC, h.id DESC
            """)
    Page<ItemLocationHistoryViewProjection> searchView(
            @Param("cid") Long cid,
            @Param("keyword") String keyword,
            @Param("ids") Set<Long> ids,
            @Param("itemLocationIds") Set<Long> itemLocationIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("locationIds") Set<Long> locationIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("lotIds") Set<Long> lotIds,
            @Param("invHeaderIds") Set<Long> invHeaderIds,
            @Param("invTransactionIds") Set<Long> invTransactionIds,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("locationCodes") Set<String> locationCodes,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("lotCodes") Set<String> lotCodes,
            @Param("transTypes") Set<String> transTypes,
            @Param("commands") Set<String> commands,
            @Param("actions") Set<String> actions,
            @Param("filterTransDateFrom") Boolean filterTransDateFrom,
            @Param("transDateFrom") Instant transDateFrom,
            @Param("filterTransDateTo") Boolean filterTransDateTo,
            @Param("transDateTo") Instant transDateTo,
            @Param("filterCancelled") Boolean filterCancelled,
            @Param("cancelled") Boolean cancelled,
            @Param("statuses") Set<Integer> statuses,
            Pageable pageable
    );
     */
    @Query("""
            SELECT NEW com.xdp.inv.dto.response.ItemLocationHistoryViewDTO(
                h.id,
                h.itemLocationId,
                h.siteId,
                h.warehouseId,
                h.locationId,
                h.itemId,
                h.lotId,
                lot.code,
                lot.receiverDate,
                lot.expiredDate,
                h.invHeaderId,
                ih.code,
                ih.documentNo,
                ih.transaction,
                ih.transCode,
                ih.refType,
                ih.refCode,
                ih.status,
                h.invTransactionId,
                it.code,
                it.refCode,
                it.refHeaderCode,
                h.lotTransactionId,
                lt.refCode,
                lt.refType,
                lt.action,
                h.transType,
                h.unit,
                h.transDate,
                h.quantity,
                CASE WHEN h.command = 'DECREASE' THEN -h.quantity ELSE h.quantity END,
                h.onHand,
                h.allocated,
                h.available,
                h.command,
                h.action,
                h.refHeaderCode,
                h.refId,
                h.cancelled,
                h.status,
                h.createDate,
                h.modifiedDate
            )
            FROM ItemLocationHistory h
            LEFT JOIN LotMaster lot ON lot.id = h.lotId AND lot.companyId = h.companyId
            LEFT JOIN InvHeader ih ON ih.id = h.invHeaderId AND ih.companyId = h.companyId
            LEFT JOIN InvTransaction it ON it.id = h.invTransactionId AND it.companyId = h.companyId
            LEFT JOIN LotTransaction lt ON lt.id = h.lotTransactionId AND lt.companyId = h.companyId
            WHERE h.companyId = :cid
              AND (:keyword = ''
                   OR h.itemId IN :keywordItemIds
                   OR h.siteId IN :keywordSiteIds
                   OR h.warehouseId IN :keywordWarehouseIds
                   OR h.locationId IN :keywordLocationIds
                   OR LOWER(COALESCE(lot.code, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(ih.code, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(ih.documentNo, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                   LOWER(COALESCE(h.refHeaderCode, '')) LIKE LOWER(CONCAT('%', :keyword, '%')))
              AND (-1L IN :ids OR h.id IN :ids)
              AND (-1L IN :itemLocationIds OR h.itemLocationId IN :itemLocationIds)
              AND (-1L IN :siteIds OR h.siteId IN :siteIds)
              AND (-1L IN :warehouseIds OR h.warehouseId IN :warehouseIds)
              AND (-1L IN :locationIds OR h.locationId IN :locationIds)
              AND (-1L IN :itemIds OR h.itemId IN :itemIds)
              AND (-1L IN :invHeaderIds OR h.invHeaderId IN :invHeaderIds)
              AND (-1L IN :invTransactionIds OR h.invTransactionId IN :invTransactionIds)
              AND (((-1L IN :lotIds) AND ('#' IN :lotCodes)) OR
                   (h.lotId IS NOT NULL AND (-1L IN :lotIds OR h.lotId IN :lotIds) AND ('#' IN :lotCodes OR lot.code IN :lotCodes)))
              AND ('#' IN :transTypes OR h.transType IN :transTypes)
              AND ('#' IN :commands OR h.command IN :commands)
              AND ('#' IN :actions OR h.action IN :actions)
              AND (:filterTransDateFrom = FALSE OR h.transDate >= :transDateFrom)
              AND (:filterTransDateTo = FALSE OR h.transDate <= :transDateTo)
              AND (:filterCancelled = FALSE OR COALESCE(h.cancelled, FALSE) = :cancelled)
              AND (-1 IN :statuses OR h.status IN :statuses)
            ORDER BY h.transDate DESC, h.id DESC
            """)
    Page<ItemLocationHistoryViewDTO> searchView(
            @Param("cid") Long cid,
            @Param("keyword") String keyword,
            @Param("keywordItemIds") Set<Long> keywordItemIds,
            @Param("keywordSiteIds") Set<Long> keywordSiteIds,
            @Param("keywordWarehouseIds") Set<Long> keywordWarehouseIds,
            @Param("keywordLocationIds") Set<Long> keywordLocationIds,
            @Param("ids") Set<Long> ids,
            @Param("itemLocationIds") Set<Long> itemLocationIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("locationIds") Set<Long> locationIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("lotIds") Set<Long> lotIds,
            @Param("invHeaderIds") Set<Long> invHeaderIds,
            @Param("invTransactionIds") Set<Long> invTransactionIds,
            @Param("lotCodes") Set<String> lotCodes,
            @Param("transTypes") Set<String> transTypes,
            @Param("commands") Set<String> commands,
            @Param("actions") Set<String> actions,
            @Param("filterTransDateFrom") Boolean filterTransDateFrom,
            @Param("transDateFrom") Instant transDateFrom,
            @Param("filterTransDateTo") Boolean filterTransDateTo,
            @Param("transDateTo") Instant transDateTo,
            @Param("filterCancelled") Boolean filterCancelled,
            @Param("cancelled") Boolean cancelled,
            @Param("statuses") Set<Integer> statuses,
            Pageable pageable
    );

    List<ItemLocationHistory> findByCompanyIdAndInvHeaderId(Long companyId, Long invHeaderId);

    List<ItemLocationHistory> findByCompanyIdAndLocationId(Long companyId, Long locationId);

    @Query("""
            SELECT DISTINCT row.itemId, row.siteId, row.warehouseId, row.locationId
            FROM ItemLocationHistory row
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
