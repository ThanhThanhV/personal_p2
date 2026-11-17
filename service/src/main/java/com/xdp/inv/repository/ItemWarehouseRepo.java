package com.xdp.inv.repository;

import java.math.BigDecimal;
import java.time.Instant;
import com.xdp.inv.dto.response.TransferWarehouseBalanceResponse;
import com.xdp.inv.dto.response.TransferSourceCandidateResponse;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseResponse;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.LotMaster;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface ItemWarehouseRepo extends BaseRepo<ItemWarehouse, Long> {

    // Nguồn tồn cố định theo endpoint; mã/tên và tập hàng ứng viên được giải quyết tại MD.
    String SUGGESTION_STOCK = """
            SELECT iw.item_id, iw.site_id, iw.warehouse_id, iw.location_id,
                   iw.on_hand, iw.allocated, iw.available
            FROM {h-schema}item_warehouse iw
            WHERE :physical = FALSE AND iw.company_id = :companyId
              AND iw.warehouse_id IN (:warehouseIds)
              AND (-1 IN (:siteIds) OR iw.site_id IN (:siteIds))
              AND (-1 IN (:locationIds) OR iw.location_id IN (:locationIds))
            UNION ALL
            SELECT iw.item_id, iw.site_id, iw.warehouse_id, iw.location_id,
                   iw.on_hand, iw.allocated, iw.available
            FROM {h-schema}item_location iw
            WHERE :physical = TRUE AND iw.company_id = :companyId
              AND iw.warehouse_id IN (:warehouseIds)
              AND (-1 IN (:siteIds) OR iw.site_id IN (:siteIds))
              AND (-1 IN (:locationIds) OR iw.location_id IN (:locationIds))
            """;

    @Query(value = """
            WITH stock AS (
            """ + SUGGESTION_STOCK + """
            )
            SELECT stock.item_id
            FROM stock
            JOIN unnest(CAST(:itemIds AS bigint[])) WITH ORDINALITY chosen(id, ordinal)
              ON chosen.id = stock.item_id
            GROUP BY stock.item_id
            HAVING SUM(COALESCE(stock.available, 0)) > 0
            ORDER BY MIN(chosen.ordinal)
            """, countQuery = """
            WITH stock AS (
            """ + SUGGESTION_STOCK + """
            )
            SELECT COUNT(*) FROM (
                SELECT stock.item_id
                FROM stock
                JOIN unnest(CAST(:itemIds AS bigint[])) chosen(id) ON chosen.id = stock.item_id
                GROUP BY stock.item_id
                HAVING SUM(COALESCE(stock.available, 0)) > 0
            ) candidates
            """, nativeQuery = true)
    Page<Long> findSuggestionItemIds(
            @Param("companyId") Long companyId,
            @Param("itemIds") String itemIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("locationIds") Set<Long> locationIds,
            @Param("physical") boolean physical,
            Pageable pageable
    );

    @Query(value = """
            WITH stock AS (
            """ + SUGGESTION_STOCK + """
            )
            SELECT stock.item_id AS "itemId", stock.site_id AS "siteId",
                   stock.warehouse_id AS "warehouseId", stock.location_id AS "locationId",
                   SUM(COALESCE(stock.on_hand, 0)) AS "onHand",
                   SUM(COALESCE(stock.allocated, 0)) AS allocated,
                   SUM(COALESCE(stock.available, 0)) AS available
            FROM stock
            WHERE stock.item_id IN (:itemIds)
            GROUP BY stock.item_id, stock.site_id, stock.warehouse_id, stock.location_id
            ORDER BY stock.item_id, stock.site_id, stock.warehouse_id, stock.location_id
            LIMIT 20001
            """, nativeQuery = true)
    List<ItemWarehouseResponse> findSuggestionBuckets(
            @Param("companyId") Long companyId,
            @Param("itemIds") Set<Long> itemIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("locationIds") Set<Long> locationIds,
            @Param("physical") boolean physical
    );

    @Query("""
            SELECT DISTINCT iw
            FROM ItemWarehouse iw
            JOIN WmsRequestLine line
              ON line.companyId = iw.companyId
             AND line.itemId = iw.itemId
             AND line.siteId = iw.siteId
             AND line.warehouseId = iw.warehouseId
             AND ((line.locationId IS NULL AND iw.locationId IS NULL)
                  OR line.locationId = iw.locationId)
            WHERE iw.companyId = :cid
              AND line.headerId = :headerId
              AND iw.status = 1
            ORDER BY iw.id
            """)
    List<ItemWarehouse> findForOutboundReservation(
            @Param("cid") Long cid,
            @Param("headerId") Long headerId
    );

    @Query("""
            SELECT DISTINCT iw
            FROM ItemWarehouse iw
            JOIN WmsRequestLine line
              ON line.companyId = iw.companyId
             AND line.itemId = iw.itemId
             AND line.siteId = iw.siteId
             AND line.warehouseId = iw.warehouseId
             AND ((line.locationId IS NULL AND iw.locationId IS NULL)
                  OR line.locationId = iw.locationId)
            WHERE iw.companyId = :cid
              AND line.headerId = :headerId
              AND iw.status = 1
            ORDER BY iw.id
            """)
    Stream<ItemWarehouse> streamForOutboundReservation(
            @Param("cid") Long cid,
            @Param("headerId") Long headerId
    );

    /** Giai đoạn 2: bản cũ đọc quyền/danh mục Kho, giữ để đối chiếu.
    @Query(value = """
            SELECT DISTINCT
                source.item_id AS "itemId",
                source.warehouse_id AS "warehouseId",
                CASE
                    WHEN site.is_location = TRUE THEN NULLIF(source.location_id, 0)
                    ELSE NULL
                END AS "locationId"
            FROM (
                SELECT
                    iw.item_id,
                    iw.site_id,
                    iw.warehouse_id,
                    COALESCE(iw.location_id, 0) AS location_id
                FROM {h-schema}item_warehouse iw
                WHERE iw.company_id = :companyId
                  AND iw.status = :status
                  AND (
                        COALESCE(iw.on_hand, 0) > 0
                        OR COALESCE(iw.available, 0) > 0
                        OR COALESCE(iw.allocated, 0) > 0
                  )

                UNION

                SELECT
                    lot.item_id,
                    lot.site_id,
                    lot.warehouse_id,
                    COALESCE(lot.location_id, 0) AS location_id
                FROM {h-schema}lot_master lot
                WHERE lot.company_id = :companyId
                  AND lot.status = :status
                  AND COALESCE(lot.available, 0) > 0
            ) source
            JOIN {h-schema}item item
              ON item.id = source.item_id
             AND item.company_id = :companyId
             AND item.status = :status
             AND item.stock = TRUE
            JOIN {h-schema}warehouse warehouse
              ON warehouse.id = source.warehouse_id
             AND warehouse.company_id = :companyId
             AND warehouse.status = :status
            JOIN {h-schema}site site
              ON site.id = source.site_id
             AND site.id = warehouse.site_id
             AND site.company_id = :companyId
             AND site.status = :status
            LEFT JOIN {h-schema}warehouse_location location
              ON location.id = NULLIF(source.location_id, 0)
             AND location.company_id = :companyId
            WHERE (:itemId IS NULL OR source.item_id = :itemId)
              AND EXISTS (
                  SELECT 1 FROM {h-schema}lot_master visible_lot
                  JOIN {h-schema}involve access ON access.entity_id = visible_lot.site_id
                  WHERE visible_lot.company_id = :companyId
                    AND visible_lot.item_id = source.item_id
                    AND visible_lot.site_id = source.site_id
                    AND visible_lot.warehouse_id = source.warehouse_id
                    AND COALESCE(visible_lot.location_id, 0) = source.location_id
                    AND visible_lot.status = :status AND visible_lot.available > 0
                    AND access.company_id = :companyId AND access.entity = 'Site'
                    AND access.involve_id = :uid
                    AND (access.role = 'admin' OR (access.role = 'member'
                        AND (site.permission = 'READ_GROUP' OR (site.permission = 'READ_ONLY'
                            AND (visible_lot.create_by = :uid OR visible_lot.create_by = 'system')))))
              )
              AND (:siteId IS NULL OR source.site_id = :siteId)
              AND (:warehouseId IS NULL OR source.warehouse_id = :warehouseId)
              AND (
                    :locationId IS NULL
                    OR (site.is_location = TRUE AND NULLIF(source.location_id, 0) = :locationId)
              )
              AND (
                    (COALESCE(site.is_location, FALSE) = FALSE
                        AND source.location_id = 0)
                    OR (site.is_location = TRUE
                        AND source.location_id <> 0
                        AND location.status = :status
                        AND location.is_leaf = TRUE)
              )
            ORDER BY 1, 2, 3
            """, nativeQuery = true)
    List<TransferSourceCandidateResponse> findTransferSourceCandidates(
            @Param("companyId") Long companyId,
            @Param("uid") String uid,
            @Param("itemId") Long itemId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("status") Integer status,
            Pageable pageable
    );
     */

    @Query("""
            SELECT lot FROM LotMaster lot
            WHERE lot.companyId = :companyId
              AND lot.status = :status
              AND lot.available > 0
              AND :uid <> ''
              AND (-1L = :itemId OR lot.itemId = :itemId)
              AND (-1L = :siteId OR lot.siteId = :siteId)
              AND (-1L = :warehouseId OR lot.warehouseId = :warehouseId)
              AND (-1L = :locationId OR lot.locationId = :locationId)
            ORDER BY lot.itemId, lot.warehouseId, lot.locationId, lot.id
            """)
    List<LotMaster> findTransferSourceCandidates(
            @Param("companyId") Long companyId,
            @Param("uid") String uid,
            @Param("itemId") Long itemId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("""
            SELECT
                COALESCE(SUM(iw.onHand), 0) AS onHand,
                COALESCE(SUM(iw.allocated), 0) AS allocated,
                COALESCE(SUM(iw.allocatedSo), 0) AS allocatedSo,
                COALESCE(SUM(iw.allocatedGi), 0) AS allocatedGi,
                COALESCE(SUM(iw.available), 0) AS available
            FROM ItemWarehouse iw
            WHERE iw.companyId = :companyId
              AND iw.itemId = :itemId
              AND iw.siteId = :siteId
              AND iw.warehouseId = :warehouseId
              AND iw.unit = :unit
              AND iw.status = :status
              AND (
                    (:locationId IS NULL AND (iw.locationId IS NULL OR iw.locationId = 0))
                    OR (:locationId IS NOT NULL AND iw.locationId = :locationId)
              )
            """)
    TransferWarehouseBalanceResponse getBalanceForTransfer(
            @Param("companyId") Long companyId,
            @Param("itemId") Long itemId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("unit") String unit,
            @Param("status") Integer status
    );

    /**
     * Đọc tồn cho nhiều nguồn TRANSFER trong một query. Các tập ID chỉ là miền
     * ứng viên; service ghép lại đúng tuple item/site/warehouse/location để
     * tránh Cartesian input và hỗ trợ site quản lý theo kho có dữ liệu vị trí cũ.
     */
    /** Giai đoạn 2: bản cũ đọc quyền/danh mục Kho, giữ để đối chiếu.
    @Query("""
            SELECT iw
            FROM ItemWarehouse iw
            JOIN Site site ON site.id = iw.siteId
            WHERE iw.companyId = :companyId
              AND iw.itemId IN :itemIds
              AND iw.siteId IN :siteIds
              AND iw.warehouseId IN :warehouseIds
              AND iw.status = :status
              AND (
                    (COALESCE(site.isLocation, FALSE) = FALSE
                        AND (iw.locationId IS NULL OR iw.locationId = 0))
                    OR (site.isLocation = TRUE
                        AND iw.locationId IS NOT NULL AND iw.locationId <> 0)
              )
            """)
    List<ItemWarehouse> findTransferBalancesBulk(
            @Param("companyId") Long companyId,
            @Param("itemIds") Set<Long> itemIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("status") Integer status
    );
     */
    @Query("""
            SELECT iw
            FROM ItemWarehouse iw
            WHERE iw.companyId = :companyId
              AND iw.itemId IN :itemIds
              AND iw.siteId IN :siteIds
              AND iw.warehouseId IN :warehouseIds
              AND iw.status = :status
            """)
    List<ItemWarehouse> findTransferBalancesBulk(
            @Param("companyId") Long companyId,
            @Param("itemIds") Set<Long> itemIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("status") Integer status
    );

    /** Giai đoạn 2: hàm cũ dùng danh mục Kho, giữ để đối chiếu.
    @Query("SELECT iw FROM ItemWarehouse iw JOIN Item i ON i.id = iw.itemId JOIN Warehouse w ON w.id = iw.warehouseId JOIN Site s ON s.id = iw.siteId WHERE iw.companyId = :cid AND i.code IN :itemCodes AND w.code IN :warehouseCodes AND s.code IN :siteCodes")
    Stream<ItemWarehouse> findByCompanyIdAndItemCodeInAndWarehouseCodeInAndSiteCodeIn(
            @Param("cid") Long cid, @Param("itemCodes") Set<String> itemCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes, @Param("siteCodes") Set<String> siteCodes);
     */


    Stream<ItemWarehouse> findByCompanyIdAndItemIdInAndWarehouseIdInAndSiteIdIn(
            Long cid, Set<Long> itemIds, Set<Long> warehouseIds, Set<Long> siteIds
    );

    Stream<ItemWarehouse> findByCompanyIdAndItemIdInAndWarehouseIdInAndSiteIdInAndLocationIdIn(
            Long cid, Set<Long> itemIds, Set<Long> warehouseIds, Set<Long> siteIds, Set<Long> locationIds
    );

    Stream<ItemWarehouse> findByCompanyIdAndIdIn(Long cid, Set<Long> ids);

    /** Giai đoạn 2: hàm cũ JOIN danh mục, giữ để đối chiếu.
    @Query(
            value = """
                    WITH cfg AS (
                        SELECT
                            COALESCE((
                                SELECT config::jsonb ->> 'type'
                                FROM scm_inv_service.config
                                WHERE company_id = :cid
                                  AND type = 'item_site'
                                  AND status = 1
                                LIMIT 1
                            ), 'COMPANY') AS pricing_type
                    )
                    SELECT
                        iw.id               AS id,
                        iw.item_id          AS itemId,
                        iw.site_id          AS siteId,
                        iw.warehouse_id     AS warehouseId,
                        iw.location_id      AS locationId,
                        -- Warehouse
                        w.code              AS warehouseCode,
                        w.name              AS warehouseName,
                        -- Location
                        l.code              AS locationCode,
                        l.name              AS locationName,
                        -- Site
                        s.code              AS siteCode,
                        s.name              AS siteName,
                        -- Item
                        i.code              AS itemCode,
                        i.name              AS itemName,
                        i.pricing_method    AS pricingMethod,

                        iw.unit             AS unit,
                        iw.on_hand          AS onHand,
                        iw.available        AS available,
                        iw.allocated        AS allocated,
                        iw.allocated_so     AS allocatedSo,
                        iw.allocated_gi     AS allocatedGi,
                        iw.allocated_transfer AS allocatedTransfer,
                        iw.quantity_po      AS quantityPo,
                        iw.quantity_pp      AS quantityPp,

                        isite.last_cost     AS lastCost,
                        isite.average_cost  AS averageCost,
                        COALESCE(isite.average_cost, 0) * COALESCE(iw.available, 0) AS totalAmount

                    FROM {h-schema}item_warehouse iw
                    JOIN {h-schema}item i ON i.id = iw.item_id
                    JOIN {h-schema}site s ON s.id = iw.site_id
                    JOIN {h-schema}warehouse w ON w.id = iw.warehouse_id
                    LEFT JOIN {h-schema}warehouse_location l ON l.id = iw.location_id
                    LEFT JOIN cfg ON TRUE
                    LEFT JOIN {h-schema}item_site isite
                        ON isite.item_id = iw.item_id
                        AND isite.site_id = (
                            CASE
                                WHEN cfg.pricing_type = 'COMPANY' THEN 0
                                ELSE iw.site_id
                            END
                        )
                    WHERE iw.company_id = :cid
                        AND (
                            LOWER(CONCAT(
                                COALESCE(w.code, ''),
                                COALESCE(w.name, ''),
                                COALESCE(s.code, ''),
                                COALESCE(s.name, ''),
                                COALESCE(i.code, ''),
                                COALESCE(i.name, '')
                            ))
                            LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#'
                        )
                        AND (
                            LOWER(CONCAT(
                                COALESCE(i.code, ''),
                                COALESCE(i.name, '')
                            ))
                            LIKE CONCAT('%', LOWER(:itemCode), '%') OR :itemCode = '#'
                        )
                        AND ('#' IN :warehouseCodes OR w.code IN (:warehouseCodes))
                        AND ('#' IN :siteCodes OR s.code IN (:siteCodes))
                        AND ('#' IN :itemCodes OR i.code IN (:itemCodes))
                        AND ('#' IN :locationCodes OR l.code IN (:locationCodes))
                        AND ('#' IN :units OR iw.unit IN :units)
                    """,
            countQuery = """
                    SELECT COUNT(*)
                    FROM {h-schema}item_warehouse iw
                    JOIN {h-schema}item i ON i.id = iw.item_id
                    JOIN {h-schema}site s ON s.id = iw.site_id
                    JOIN {h-schema}warehouse w ON w.id = iw.warehouse_id
                    LEFT JOIN {h-schema}warehouse_location l ON l.id = iw.location_id
                    WHERE iw.company_id = :cid
                        AND (
                            LOWER(CONCAT(
                                COALESCE(w.code, ''),
                                COALESCE(w.name, ''),
                                COALESCE(s.code, ''),
                                COALESCE(s.name, ''),
                                COALESCE(i.code, ''),
                                COALESCE(i.name, '')
                            ))
                            LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#'
                        )
                        AND (
                            LOWER(CONCAT(
                                COALESCE(i.code, ''),
                                COALESCE(i.name, '')
                            ))
                            LIKE CONCAT('%', LOWER(:itemCode), '%') OR :itemCode = '#'
                        )
                        AND ('#' IN :warehouseCodes OR w.code IN (:warehouseCodes))
                        AND ('#' IN :siteCodes OR s.code IN (:siteCodes))
                        AND ('#' IN :itemCodes OR i.code IN (:itemCodes))
                        AND ('#' IN :locationCodes OR l.code IN (:locationCodes))
                        AND ('#' IN :units OR iw.unit IN :units)
                    """,
            nativeQuery = true
    )
    Page<ItemWarehouseResponse> search(
            @Param("cid") Long cid,
            @Param("keyword") String keyword,
            @Param("itemCode") String itemCode,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("locationCodes") Set<String> locationCodes,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("units") Set<String> units,
            Pageable pageable
    );
     */


    /** Giai đoạn 2: hàm cũ JOIN danh mục, giữ để đối chiếu.
    @Query(
            value = """
                    WITH cfg AS (
                        SELECT
                            COALESCE((
                                SELECT config::jsonb ->> 'type'
                                FROM scm_inv_service.config
                                WHERE company_id = :cid
                                  AND type = 'item_site'
                                  AND status = 1
                                LIMIT 1
                            ), 'COMPANY') AS pricing_type
                    )
                    SELECT
                        iw.id               AS id,
                        iw.item_id          AS itemId,
                        iw.site_id          AS siteId,
                        iw.warehouse_id     AS warehouseId,
                        iw.location_id      AS locationId,
                        -- Warehouse
                        w.code              AS warehouseCode,
                        w.name              AS warehouseName,
                        -- Location
                        l.code              AS locationCode,
                        l.name              AS locationName,
                        -- Site
                        s.code              AS siteCode,
                        s.name              AS siteName,
                        -- Item
                        i.code              AS itemCode,
                        i.name              AS itemName,
                        i.pricing_method    AS pricingMethod,

                        iw.unit             AS unit,
                        iw.on_hand          AS onHand,
                        iw.available        AS available,
                        iw.allocated        AS allocated,
                        iw.allocated_so     AS allocatedSo,
                        iw.allocated_gi     AS allocatedGi,
                        iw.allocated_transfer AS allocatedTransfer,
                        iw.quantity_po      AS quantityPo,
                        iw.quantity_pp      AS quantityPp,

                        isite.last_cost     AS lastCost,
                        isite.average_cost  AS averageCost,
                        COALESCE(isite.average_cost, 0) * COALESCE(iw.available, 0) AS totalAmount

                    FROM {h-schema}item_warehouse iw
                    JOIN {h-schema}item i ON i.id = iw.item_id
                    JOIN {h-schema}site s ON s.id = iw.site_id
                    JOIN {h-schema}warehouse w ON w.id = iw.warehouse_id
                    LEFT JOIN {h-schema}warehouse_location l ON l.id = iw.location_id
                    LEFT JOIN cfg ON TRUE
                    LEFT JOIN {h-schema}item_site isite
                        ON isite.item_id = iw.item_id
                        AND isite.site_id = (
                            CASE
                                WHEN cfg.pricing_type = 'COMPANY' THEN 0
                                ELSE iw.site_id
                            END
                        )
                    WHERE iw.company_id = :cid
                        AND (
                            LOWER(CONCAT(
                                COALESCE(w.code, ''),
                                COALESCE(w.name, ''),
                                COALESCE(s.code, ''),
                                COALESCE(s.name, ''),
                                COALESCE(i.code, ''),
                                COALESCE(i.name, '')
                            ))
                            LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#'
                        )
                        AND (
                            LOWER(CONCAT(
                                COALESCE(i.code, ''),
                                COALESCE(i.name, '')
                            ))
                            LIKE CONCAT('%', LOWER(:itemCode), '%') OR :itemCode = '#'
                        )
                        AND ('#' IN :warehouseCodes OR w.code IN (:warehouseCodes))
                        AND ('#' IN :siteCodes OR s.code IN (:siteCodes))
                        AND ('#' IN :itemCodes OR i.code IN (:itemCodes))
                        AND ('#' IN :locationCodes OR l.code IN (:locationCodes))
                        AND ('#' IN :units OR iw.unit IN :units)
                        AND (
                            iw.location_id IS NULL
                            OR iw.warehouse_id <> iw.location_id
                        )
                    """,
            nativeQuery = true
    )
    Stream<ItemWarehouseResponse> list(
            @Param("cid") Long cid,
            @Param("keyword") String keyword,
            @Param("itemCode") String itemCode,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("locationCodes") Set<String> locationCodes,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("units") Set<String> units
    );
     */


    /** Giai đoạn 2: hàm cũ JOIN danh mục, giữ để đối chiếu.
    @Query(
            value = """
                    WITH cfg AS (
                        SELECT
                            COALESCE((
                                SELECT config::jsonb ->> 'type'
                                FROM scm_inv_service.config
                                WHERE company_id = :cid
                                  AND type = 'item_site'
                                  AND status = 1
                                LIMIT 1
                            ), 'COMPANY') AS pricing_type
                    )
                    SELECT
                        iw.id               AS id,
                        iw.item_id          AS itemId,
                        iw.site_id          AS siteId,
                        iw.warehouse_id     AS warehouseId,
                        iw.location_id      AS locationId,
                        -- Warehouse
                        w.code              AS warehouseCode,
                        w.name              AS warehouseName,
                        -- Location
                        l.code              AS locationCode,
                        l.name              AS locationName,
                        -- Site
                        s.code              AS siteCode,
                        s.name              AS siteName,
                        -- Item
                        i.code              AS itemCode,
                        i.name              AS itemName,
                        i.pricing_method    AS pricingMethod,

                        iw.unit             AS unit,
                        iw.on_hand          AS onHand,
                        iw.available        AS available,
                        iw.allocated        AS allocated,
                        iw.allocated_so     AS allocatedSo,
                        iw.allocated_gi     AS allocatedGi,
                        iw.allocated_transfer AS allocatedTransfer,
                        iw.quantity_po      AS quantityPo,
                        iw.quantity_pp      AS quantityPp,

                        isite.last_cost     AS lastCost,
                        isite.average_cost  AS averageCost,
                        COALESCE(isite.average_cost, 0) * COALESCE(iw.available, 0) AS totalAmount

                    FROM {h-schema}item_warehouse iw
                    JOIN {h-schema}item i ON i.id = iw.item_id
                    JOIN {h-schema}site s ON s.id = iw.site_id
                    JOIN {h-schema}warehouse w ON w.id = iw.warehouse_id
                    LEFT JOIN {h-schema}warehouse_location l ON l.id = iw.location_id
                    LEFT JOIN cfg ON TRUE
                    LEFT JOIN {h-schema}item_site isite
                        ON isite.item_id = iw.item_id
                        AND isite.site_id = (
                            CASE
                                WHEN cfg.pricing_type = 'COMPANY' THEN 0
                                ELSE iw.site_id
                            END
                        )
                    WHERE iw.company_id = :cid
                        AND (iw.id IN (:ids))
                    """,
            nativeQuery = true
    )
    Stream<ItemWarehouseResponse> findByIds(
            @Param("cid") Long cid,
            @Param("ids") Set<Long> ids
    );
     */


    /** Giai đoạn 2: hàm cũ dùng danh mục Kho, giữ để đối chiếu.
    @Query("SELECT iw FROM ItemWarehouse iw JOIN Item i ON i.id = iw.itemId JOIN Warehouse w ON w.id = iw.warehouseId JOIN Site s ON s.id = iw.siteId WHERE iw.companyId = :companyId AND s.code = :siteCode AND " +
            "w.code = :warehouseCode AND i.code = :itemCode AND iw.unit = :unit")
    Optional<ItemWarehouse> findByCompanyIdAndSiteCodeAndWarehouseCodeAndItemCodeAndUnit(@Param("companyId") Long companyId,
                                                                                         @Param("siteCode") String siteCode,
                                                                                         @Param("warehouseCode") String warehouseCode,
                                                                                         @Param("itemCode") String itemCode,
                                                                                         @Param("unit") String unit);
     */


    Optional<ItemWarehouse> findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndUnit(
            Long companyId, Long siteId, Long warehouseId, Long itemId, String unit);

    /** Giai đoạn 2: hàm cũ dùng danh mục Kho, giữ để đối chiếu.
    @Query(
            value = """
                    SELECT
                        i.id                 AS id,
                        i.id                 AS itemId,
                        w.id                 AS warehouseId,
                        w.site_id            AS siteId,
                        SUM(iw.available)    AS available,
                        i.unit               AS unit,
                        i.code               AS code,
                        i.code               AS itemCode,
                        i.name               AS name,
                        i.name               AS itemName,
                        w.code               AS warehouseCode,
                        i.pricing_method     AS pricingMethod
                    FROM {h-schema}item_warehouse iw
                    INNER JOIN {h-schema}item i ON i.id = iw.item_id
                    INNER JOIN {h-schema}warehouse w ON w.id = iw.warehouse_id
                    WHERE iw.company_id   = :cid
                      AND w.code = :warehouseCode
                      AND i.code = :itemCode
                    GROUP BY
                        i.id,
                        i.unit,
                        i.code,
                        i.name,
                        w.code,
                        w.id,
                        w.site_id,
                        i.pricing_method
                    """,
            nativeQuery = true
    )
    Optional<ItemWarehouseResponse> getItemWareHouseBy(
            @Param("cid") Long cid,
            @Param("warehouseCode") String warehouseCode,
            @Param("itemCode") String itemCode
    );
     */


    /** Giai đoạn 2: hàm cũ dùng danh mục Kho, giữ để đối chiếu.
    @Query(
            value = """
                    SELECT
                        i.id                 AS id,
                        i.id                 AS itemId,
                        w.id                 AS warehouseId,
                        w.site_id            AS siteId,
                        l.id                 AS locationId,
                        SUM(iw.available)    AS available,
                        i.unit               AS unit,
                        i.code               AS code,
                        i.code               AS itemCode,
                        i.name               AS name,
                        i.name               AS itemName,
                        w.code               AS warehouseCode,
                        i.pricing_method     AS pricingMethod
                    FROM {h-schema}item_warehouse iw
                    INNER JOIN {h-schema}item i ON i.id = iw.item_id
                    INNER JOIN {h-schema}warehouse w ON w.id = iw.warehouse_id
                    INNER JOIN {h-schema}warehouse_location l ON l.id = iw.location_id
                    WHERE iw.company_id   = :cid
                      AND ('#' = :warehouseCode OR w.code = :warehouseCode)
                      AND l.code = :locationCode
                      AND i.code = :itemCode
                    GROUP BY
                        i.id,
                        i.unit,
                        i.code,
                        i.name,
                        w.code,
                        w.id,
                        w.site_id,
                        l.id,
                        i.pricing_method
                    """,
            nativeQuery = true
    )
    Optional<ItemWarehouseResponse> getItemWareHouseBy(
            @Param("cid") Long cid,
            @Param("warehouseCode") String warehouseCode,
            @Param("locationCode") String locationCode,
            @Param("itemCode") String itemCode
    );
     */


    /** Giai đoạn 2: hàm cũ JOIN danh mục, giữ để đối chiếu.
    @Query(value = """
            SELECT
                base.item_id          AS itemId,
                base.site_id          AS siteId,
                base.warehouse_id     AS warehouseId,
                i.code              AS itemCode,
                i.name              AS itemName,
                i.unit,

                s.code              AS siteCode,
                s.name              AS siteName,

                w.code              AS warehouseCode,
                w.name              AS warehouseName,

                base.available,
                base.allocated,
                base.allocated_gi   AS allocatedGi,
                base.allocated_transfer AS allocatedTransfer,
                base.allocated_so   AS allocatedSo,
                base.quantity_po    AS quantityPo,
                base.quantity_pp    AS quantityPp,
                base.on_hand        AS onHand,

                jsonb_agg(
                    jsonb_build_object(
                        'unit', u.unit_key,
                        'available', u.unit_value,
                        'rate', u.rate
                    )
                )::text AS stockUnits
            FROM (
                SELECT
                    wh.item_id,
                    wh.site_id,
                    wh.warehouse_id,

                    SUM(wh.available)      AS available,
                    SUM(wh.allocated)      AS allocated,
                    SUM(wh.allocated_gi)   AS allocated_gi,
                    SUM(wh.allocated_so)   AS allocated_so,
                    SUM(wh.quantity_po)    AS quantity_po,
                    SUM(wh.quantity_pp)    AS quantity_pp,
                    SUM(wh.on_hand)        AS on_hand

                FROM {h-schema}item_warehouse wh
                WHERE
                    wh.company_id = :cid
                    AND wh.available > 0
                    AND ('#' IN (:siteCodes) OR EXISTS (
                        SELECT 1 FROM {h-schema}site fs
                        WHERE fs.id = wh.site_id AND fs.code IN (:siteCodes)
                    ))
                    AND ('#' IN (:warehouseCodes) OR EXISTS (
                        SELECT 1 FROM {h-schema}warehouse fw
                        WHERE fw.id = wh.warehouse_id AND fw.code IN (:warehouseCodes)
                    ))

                GROUP BY
                    wh.item_id,
                    wh.site_id,
                    wh.warehouse_id

            ) base

            JOIN {h-schema}item i
                ON i.id = base.item_id
                AND i.company_id = :cid
                AND i.status = 1

            LEFT JOIN {h-schema}site s
                ON s.id = base.site_id

            LEFT JOIN {h-schema}warehouse w
                ON w.id = base.warehouse_id

            LEFT JOIN LATERAL (

                SELECT DISTINCT ON (unit_key)
                    unit_key,
                    unit_value,
                    rate
                FROM (
                    -- base
                    SELECT
                        i.unit AS unit_key,
                        base.available AS unit_value,
                        1 AS rate,
                        1 AS priority

                    UNION ALL

                    -- exchange
                    SELECT
                        e.from_unit AS unit_key,
                        base.available / NULLIF(e.rate, 0) AS unit_value,
                        e.rate,
                        2 AS priority
                    FROM {h-schema}item_exchange e
                    WHERE
                        e.item_id = i.id
                        AND e.company_id = i.company_id
                ) x
                ORDER BY unit_key, priority

            ) u ON TRUE

            WHERE ('#' IN (:itemCodes) OR i.code IN (:itemCodes))

            GROUP BY
                base.item_id, base.site_id, base.warehouse_id,
                i.code, i.name, i.unit,
                s.code, s.name,
                w.code, w.name,
                base.available,
                base.allocated,
                base.allocated_gi,
                base.allocated_so,
                base.quantity_po,
                base.quantity_pp,
                base.on_hand

            ORDER BY i.code DESC;
            """, nativeQuery = true)
    Stream<ItemWarehouseResponse> getItemWarehouseBy(
            @Param("cid") Long cid,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("itemCodes") Set<String> itemCodes
    );
     */


    /** Giai đoạn 2: hàm cũ dùng danh mục Kho, giữ để đối chiếu.
    @Query("""
            SELECT iwh
            FROM ItemWarehouse iwh
            JOIN Item item ON item.id = iwh.itemId
            JOIN Site site ON site.id = iwh.siteId
            JOIN Warehouse warehouse ON warehouse.id = iwh.warehouseId
            WHERE iwh.companyId   = :companyId
              AND ('#' IN :siteCodes OR site.code IN :siteCodes)
              AND ('#' IN :warehouseCodes OR warehouse.code IN :warehouseCodes)
              AND ('#' IN :itemCodes OR item.code IN :itemCodes)
              AND (iwh.status = 1)
            """)
    Stream<ItemWarehouse> getItemWareHouseBy(
            @Param("companyId") Long companyId,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("itemCodes") Set<String> itemCodes
    );
     */


    /** Giai đoạn 2: hàm cũ JOIN danh mục, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO(
                    iwh.id, iwh.warehouseId, iwh.locationId, iwh.siteId, iwh.itemId,
                    warehouse.code, location.code, iwh.locationType, site.code, item.code,
                    iwh.unit, iwh.available, iwh.onHand, iwh.allocated, iwh.allocatedSo, iwh.allocatedGi,
                    iwh.allocatedTransfer,
                    iwh.quantityPo, iwh.quantityPp,
                    iwh.companyId, iwh.createDate, iwh.createBy, iwh.modifiedDate,
                    iwh.updateBy, iwh.version, iwh.status
                )
            FROM ItemWarehouse iwh
            JOIN Item item ON item.id = iwh.itemId
            JOIN Site site ON site.id = iwh.siteId
            JOIN Warehouse warehouse ON warehouse.id = iwh.warehouseId
            LEFT JOIN WarehouseLocation location ON location.id = iwh.locationId
            WHERE iwh.companyId = :companyId
              AND ('#' IN :siteCodes OR site.code IN :siteCodes)
              AND ('#' IN :warehouseCodes OR warehouse.code IN :warehouseCodes)
              AND ('#' IN :itemCodes OR item.code IN :itemCodes)
              AND (iwh.status = 1)
            """)
    Stream<ItemWarehouseDTO> getItemWareHouseDTOsBy(
            @Param("companyId") Long companyId,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("itemCodes") Set<String> itemCodes
    );
     */


    /** Giai đoạn 2: hàm cũ JOIN danh mục, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO(
                    iwh.id, iwh.warehouseId, iwh.locationId, iwh.siteId, iwh.itemId, wh.code, wh.name,
                    lc.code, lc.type, lc.name,
                    st.code, st.name, it.code, it.name,
                    iwh.unit, iwh.available, iwh.onHand, it.minOnHand, it.maxOnHand,
                    iwh.allocated, iwh.allocatedSo, iwh.allocatedGi, iwh.allocatedTransfer,
                    iwh.quantityPo, iwh.quantityPp,
                    iwh.companyId, iwh.createDate, iwh.createBy, iwh.modifiedDate,
                    iwh.updateBy, iwh.version, iwh.status
                )
            FROM ItemWarehouse iwh
                LEFT JOIN Item it ON it.id = iwh.itemId
                LEFT JOIN Site st ON st.id = iwh.siteId
                LEFT JOIN Warehouse wh ON wh.id = iwh.warehouseId
                LEFT JOIN WarehouseLocation lc ON lc.id = iwh.locationId
            WHERE iwh.companyId = :companyId
              AND (it.code = :itemCode)
              AND (-1 = :status OR iwh.status = :status)
            """)
    Stream<ItemWarehouseDTO> getItemWareHouseDTOsBy(
            @Param("companyId") Long companyId,
            @Param("itemCode") String itemCode,
            @Param("status") Integer status
    );
     */


    /** Giai đoạn 2: hàm cũ JOIN danh mục, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO(
                    iwh.id, iwh.warehouseId, iwh.locationId, iwh.siteId, iwh.itemId, wh.code, wh.name,
                    lc.code, lc.type, lc.name,
                    st.code, st.name, it.code, it.name,
                    iwh.unit, iwh.available, iwh.onHand, it.minOnHand, it.maxOnHand,
                    iwh.allocated, iwh.allocatedSo, iwh.allocatedGi, iwh.allocatedTransfer,
                    iwh.quantityPo, iwh.quantityPp,
                    iwh.companyId, iwh.createDate, iwh.createBy, iwh.modifiedDate,
                    iwh.updateBy, iwh.version, iwh.status
                )
            FROM ItemWarehouse iwh
                LEFT JOIN Item it ON it.id = iwh.itemId
                LEFT JOIN Site st ON st.id = iwh.siteId
                LEFT JOIN Warehouse wh ON wh.id = iwh.warehouseId
                LEFT JOIN WarehouseLocation lc ON lc.id = iwh.locationId
            WHERE iwh.companyId = :companyId
              AND (iwh.itemId IN :itemIds)
              AND (iwh.status = 1)
            """)
    Stream<ItemWarehouseDTO> getItemWareHouseDTOsBy(
            @Param("companyId") Long companyId,
            @Param("itemIds") Set<Long> itemIds
    );
     */


    /** Giai đoạn 2: hàm cũ dùng danh mục Kho, giữ để đối chiếu.
    @Query("""
            SELECT iwh
            FROM ItemWarehouse iwh
            JOIN Warehouse warehouse ON warehouse.id = iwh.warehouseId
            WHERE iwh.companyId   = :companyId
              AND (warehouse.code IN :warehouseCodes)
              AND (iwh.status = 1)
            """)
    List<ItemWarehouse> getItemWareHouse(
            @Param("companyId") Long companyId,
            @Param("warehouseCodes") Set<String> warehouseCodes
    );
     */


    /** Giai đoạn 2: hàm cũ JOIN danh mục, giữ để đối chiếu.
    @Query(value = """
            SELECT
                iw.id               AS id,
                iw.item_id          AS itemId,
                iw.site_id          AS siteId,
                iw.warehouse_id     AS warehouseId,
                iw.location_id      AS locationId,
                NULL                AS warehouseCode,
                NULL                AS warehouseName,
                NULL                AS locationCode,
                NULL                AS locationName,
                NULL                AS siteCode,
                NULL                AS siteName,
                i.code              AS itemCode,
                i.name              AS itemName,
                i.pricing_method    AS pricingMethod,
                iw.unit             AS unit,
                iw.available        AS available,
                iw.on_hand          AS onHand,
                iw.allocated        AS allocated,
                iw.allocated_so     AS allocatedSo,
                iw.allocated_gi     AS allocatedGi,
                iw.allocated_transfer AS allocatedTransfer,
                iw.quantity_po      AS quantityPo,
                iw.quantity_pp      AS quantityPp,
                NULL                AS lastCost,
                NULL                AS unitCost,
                NULL                AS averageCost,
                NULL                AS totalAmount,
                NULL                AS stockUnits,
                i.code              AS code,
                i.name              AS name
            FROM {h-schema}item_warehouse iw
            LEFT JOIN {h-schema}item i ON i.id = iw.item_id AND i.company_id = iw.company_id
            LEFT JOIN {h-schema}site s ON s.id = iw.site_id
            LEFT JOIN {h-schema}warehouse w ON w.id = iw.warehouse_id
            LEFT JOIN {h-schema}warehouse_location l ON l.id = iw.location_id
            WHERE iw.company_id = :cid
              AND iw.status = 1
              AND ('#' IN (:itemCodes)      OR i.code IN (:itemCodes))
              AND ('#' IN (:warehouseCodes) OR w.code IN (:warehouseCodes))
              AND ('#' IN (:siteCodes)      OR s.code IN (:siteCodes))
              AND ('#' IN (:locationCodes)  OR l.code IN (:locationCodes))
              AND (-1 IN (:goodsGroupIds)   OR i.goods_group_id     IN (:goodsGroupIds))
              AND (-1 IN (:goodsTypeIds)    OR i.goods_type_id      IN (:goodsTypeIds))
            """, nativeQuery = true)
    Stream<ItemWarehouseResponse> findByContext(
            @Param("cid") Long cid,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("locationCodes") Set<String> locationCodes,
            @Param("goodsGroupIds") Set<Long> goodsGroupIds,
            @Param("goodsTypeIds") Set<Long> goodsTypeIds
    );
     */


    /** Giai đoạn 2: hàm cũ dùng danh mục Kho, giữ để đối chiếu.
    @Query("""
            SELECT COUNT(iw) > 0
            FROM ItemWarehouse iw
            JOIN WarehouseLocation location ON location.id = iw.locationId
            WHERE iw.companyId = :companyId
              AND location.code = :locationCode
              AND (iw.onHand > 0 OR iw.allocated > 0)
              AND iw.status = 1
            """)
    boolean existsActiveInventoryByLocation(
            @Param("companyId") Long companyId,
            @Param("locationCode") String locationCode
    );
     */



    interface RawStockView extends ItemWarehouseResponse {
        Long getCompanyId();
        Long getVersion();
        Integer getStatus();
        Instant getCreateDate();
        Instant getModifiedDate();
        String getCreateBy();
        String getUpdateBy();
        String getLocationType();
    }

    @Query(value = """
            WITH cfg AS (
                SELECT COALESCE((SELECT config::jsonb ->> 'type'
                    FROM {h-schema}config WHERE company_id=:cid AND type='item_site' AND status=1 LIMIT 1),
                    'COMPANY') AS pricing_type
            )
            SELECT iw.id AS id, iw.company_id AS companyId, iw.version AS version, iw.status AS status,
                   iw.create_date AS createDate, iw.modified_date AS modifiedDate,
                   iw.create_by AS createBy, iw.update_by AS updateBy,
                   iw.item_id AS itemId, iw.site_id AS siteId, iw.warehouse_id AS warehouseId,
                   iw.location_id AS locationId, iw.location_type AS locationType,
                   iw.unit AS unit, iw.available AS available, iw.on_hand AS onHand,
                   iw.allocated AS allocated, iw.allocated_so AS allocatedSo, iw.allocated_gi AS allocatedGi,
                   iw.allocated_transfer AS allocatedTransfer, iw.quantity_po AS quantityPo, iw.quantity_pp AS quantityPp,
                   price.last_cost AS lastCost, price.average_cost AS averageCost, price.unit_cost AS unitCost,
                   COALESCE(price.average_cost, 0) * COALESCE(iw.available, 0) AS totalAmount
            FROM {h-schema}item_warehouse iw
            CROSS JOIN cfg
            LEFT JOIN {h-schema}item_site price ON price.company_id=iw.company_id AND price.item_id=iw.item_id
                AND price.site_id=CASE WHEN cfg.pricing_type='COMPANY' THEN 0 ELSE iw.site_id END
            WHERE iw.company_id=:cid AND (:status=-1 OR iw.status=:status)
              AND (-1 IN (:ids) OR iw.id IN (:ids))
              AND (-1 IN (:itemIds) OR iw.item_id IN (:itemIds))
              AND (-1 IN (:siteIds) OR iw.site_id IN (:siteIds))
              AND (-1 IN (:warehouseIds) OR iw.warehouse_id IN (:warehouseIds))
              AND (-1 IN (:locationIds) OR iw.location_id IN (:locationIds))
              AND ('#' IN (:units) OR iw.unit IN (:units))
            ORDER BY iw.id
            """, nativeQuery = true)
    Stream<RawStockView> streamRawStock(
            @Param("cid") Long cid, @Param("ids") Set<Long> ids, @Param("itemIds") Set<Long> itemIds,
            @Param("siteIds") Set<Long> siteIds, @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("locationIds") Set<Long> locationIds, @Param("units") Set<String> units,
            @Param("status") Integer status);

    @Query("""
            SELECT stock
            FROM ItemWarehouse stock
            WHERE stock.companyId = :cid
              AND (:status = -1 OR stock.status = :status)
              AND (-1L IN :siteIds OR stock.siteId IN :siteIds)
              AND (-1L IN :warehouseIds OR stock.warehouseId IN :warehouseIds)
              AND (-1L IN :itemIds OR stock.itemId IN :itemIds)
            """)
    Stream<ItemWarehouse> streamEntitiesByCatalogIds(
            @Param("cid") Long cid,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("status") Integer status
    );

    @Query("""
            SELECT COUNT(stock) > 0
            FROM ItemWarehouse stock
            WHERE stock.companyId = :cid
              AND stock.locationId = :locationId
              AND stock.status = 1
              AND (stock.onHand > 0 OR stock.allocated > 0)
            """)
    boolean existsActiveInventoryByLocationId(@Param("cid") Long cid, @Param("locationId") Long locationId);

    @Query(value = """
            SELECT stock.item_id AS id,
                   stock.item_id AS itemId,
                   stock.warehouse_id AS warehouseId,
                   stock.site_id AS siteId,
                   stock.location_id AS locationId,
                   SUM(stock.available) AS available
            FROM {h-schema}item_warehouse stock
            WHERE stock.company_id = :cid
              AND stock.item_id = :itemId
              AND stock.location_id = :locationId
            GROUP BY stock.item_id, stock.site_id, stock.warehouse_id, stock.location_id
            """, nativeQuery = true)
    Optional<ItemWarehouseResponse> findAggregateByItemAndLocationId(
            @Param("cid") Long cid,
            @Param("itemId") Long itemId,
            @Param("locationId") Long locationId
    );
}
