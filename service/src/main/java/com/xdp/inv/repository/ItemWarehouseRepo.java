package com.xdp.inv.repository;

import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseResponse;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface ItemWarehouseRepo extends BaseRepo<ItemWarehouse, Long> {

    Stream<ItemWarehouse> findByCompanyIdAndItemIdInAndWarehouseIdInAndSiteIdIn(
            Long cid, Set<Long> itemIds, Set<Long> warehouseIds, Set<Long> siteIds
    );

    Stream<ItemWarehouse> findByCompanyIdAndIdIn(Long cid, Set<Long> ids);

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
                        -- Warehouse
                        iw.warehouse_id     AS warehouseId,
                        w.code              AS warehouseCode,
                        w.name              AS warehouseName,
                        -- Location
                        iw.location_id      AS locationId,
                        l.code              AS locationCode,
                        l.name              AS locationName,
                        -- Site
                        iw.site_id          AS siteId,
                        s.code              AS siteCode,
                        s.name              AS siteName,
                        -- Item
                        iw.item_id          AS itemId,
                        i.code              AS itemCode,
                        i.name              AS itemName,
                        i.pricing_method    AS pricingMethod,

                        iw.unit             AS unit,
                        iw.on_hand          AS onHand,
                        iw.available        AS available,
                        iw.allocated        AS allocated,
                        iw.allocated_so     AS allocatedSo,
                        iw.allocated_gi     AS allocatedGi,
                        iw.quantity_po      AS quantityPo,
                        iw.quantity_pp      AS quantityPp,

                        isite.last_cost     AS lastCost,
                        isite.average_cost  AS averageCost,
                        COALESCE(isite.average_cost, 0) * COALESCE(iw.available, 0) AS totalAmount
                        
                    FROM {h-schema}item_warehouse iw
                    JOIN {h-schema}item i ON i.id = iw.item_id
                    JOIN {h-schema}site s ON s.id = iw.site_id
                    JOIN {h-schema}warehouse w ON w.id = iw.warehouse_id
                    LEFT JOIN {h-schema}warehouse l 
                        ON l.id = iw.location_id
                        AND l.id = iw.warehouse_id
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
                        AND (-1 IN :warehouseIds OR iw.warehouse_id IN (:warehouseIds))
                        AND (-1 IN :siteIds OR iw.site_id IN (:siteIds))
                        AND (-1 IN :itemIds OR iw.item_id IN (:itemIds))
                        AND (-1 IN :locationIds OR iw.location_id IN (:locationIds))
                        AND ('#' IN :units OR iw.unit IN :units)
                    """,
            countQuery = """
                    SELECT COUNT(*)
                    FROM {h-schema}item_warehouse iw
                    JOIN {h-schema}item i ON i.id = iw.item_id
                    JOIN {h-schema}site s ON s.id = iw.site_id
                    JOIN {h-schema}warehouse w ON w.id = iw.warehouse_id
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
                        AND (-1 IN :warehouseIds OR iw.warehouse_id IN (:warehouseIds))
                        AND (-1 IN :siteIds OR iw.site_id IN (:siteIds))
                        AND (-1 IN :itemIds OR iw.item_id IN (:itemIds))
                        AND (-1 IN :locationIds OR iw.location_id IN (:locationIds))
                        AND ('#' IN :units OR iw.unit IN :units)
                    """,
            nativeQuery = true
    )
    Page<ItemWarehouseResponse> search(
            @Param("cid") Long cid,
            @Param("keyword") String keyword,
            @Param("itemCode") String itemCode,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("locationIds") Set<Long> locationIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("units") Set<String> units,
            Pageable pageable
    );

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
                        -- Warehouse
                        iw.warehouse_id     AS warehouseId,
                        w.code              AS warehouseCode,
                        w.name              AS warehouseName,
                        -- Location
                        iw.location_id      AS locationId,
                        l.code              AS locationCode,
                        l.name              AS locationName,
                        -- Site
                        iw.site_id          AS siteId,
                        s.code              AS siteCode,
                        s.name              AS siteName,
                        -- Item
                        iw.item_id          AS itemId,
                        i.code              AS itemCode,
                        i.name              AS itemName,
                        i.pricing_method    AS pricingMethod,

                        iw.unit             AS unit,
                        iw.on_hand          AS onHand,
                        iw.available        AS available,
                        iw.allocated        AS allocated,
                        iw.allocated_so     AS allocatedSo,
                        iw.allocated_gi     AS allocatedGi,
                        iw.quantity_po      AS quantityPo,
                        iw.quantity_pp      AS quantityPp,

                        isite.last_cost     AS lastCost,
                        isite.average_cost  AS averageCost,
                        COALESCE(isite.average_cost, 0) * COALESCE(iw.available, 0) AS totalAmount
                        
                    FROM {h-schema}item_warehouse iw
                    JOIN {h-schema}item i ON i.id = iw.item_id
                    JOIN {h-schema}site s ON s.id = iw.site_id
                    JOIN {h-schema}warehouse w ON w.id = iw.warehouse_id
                    LEFT JOIN {h-schema}warehouse l 
                        ON l.id = iw.location_id
                        AND l.id = iw.warehouse_id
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
                        AND (-1 IN :warehouseIds OR iw.warehouse_id IN (:warehouseIds))
                        AND (-1 IN :siteIds OR iw.site_id IN (:siteIds))
                        AND (-1 IN :itemIds OR iw.item_id IN (:itemIds))
                        AND (-1 IN :locationIds OR iw.location_id IN (:locationIds))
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
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("locationIds") Set<Long> locationIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("units") Set<String> units
    );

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
                        -- Warehouse
                        iw.warehouse_id     AS warehouseId,
                        w.code              AS warehouseCode,
                        w.name              AS warehouseName,
                        -- Location
                        iw.location_id      AS locationId,
                        l.code              AS locationCode,
                        l.name              AS locationName,
                        -- Site
                        iw.site_id          AS siteId,
                        s.code              AS siteCode,
                        s.name              AS siteName,
                        -- Item
                        iw.item_id          AS itemId,
                        i.code              AS itemCode,
                        i.name              AS itemName,
                        i.pricing_method    AS pricingMethod,

                        iw.unit             AS unit,
                        iw.on_hand          AS onHand,
                        iw.available        AS available,
                        iw.allocated        AS allocated,
                        iw.allocated_so     AS allocatedSo,
                        iw.allocated_gi     AS allocatedGi,
                        iw.quantity_po      AS quantityPo,
                        iw.quantity_pp      AS quantityPp,

                        isite.last_cost     AS lastCost,
                        isite.average_cost  AS averageCost,
                        COALESCE(isite.average_cost, 0) * COALESCE(iw.available, 0) AS totalAmount
                        
                    FROM {h-schema}item_warehouse iw
                    JOIN {h-schema}item i ON i.id = iw.item_id
                    JOIN {h-schema}site s ON s.id = iw.site_id
                    JOIN {h-schema}warehouse w ON w.id = iw.warehouse_id
                    LEFT JOIN {h-schema}warehouse l 
                        ON l.id = iw.location_id
                        AND l.id = iw.warehouse_id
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

    @Deprecated
    @Query("SELECT iw FROM ItemWarehouse iw WHERE iw.companyId = :companyId AND iw.siteId = :siteId AND " +
            "iw.warehouseId = :warehouseId AND iw.itemId = :itemId AND iw.unit = :unit")
    Optional<ItemWarehouse> findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndUnit(@Param("companyId") Long companyId,
                                                                                   @Param("siteId") Long siteId,
                                                                                   @Param("warehouseId") Long warehouseId,
                                                                                   @Param("itemId") Long itemId,
                                                                                   @Param("unit") String unit);

    @Query("SELECT iw FROM ItemWarehouse iw WHERE iw.companyId = :companyId AND iw.siteCode = :siteCode AND " +
            "iw.warehouseCode = :warehouseCode AND iw.itemCode = :itemCode AND iw.unit = :unit")
    Optional<ItemWarehouse> findByCompanyIdAndSiteCodeAndWarehouseCodeAndItemCodeAndUnit(@Param("companyId") Long companyId,
                                                                                         @Param("siteCode") String siteCode,
                                                                                         @Param("warehouseCode") String warehouseCode,
                                                                                         @Param("itemCode") String itemCode,
                                                                                         @Param("unit") String unit);

    /*@Query("SELECT i.id as id, iw.available as available,i.unit as unit,i.code as code,i.name as name, i.pricingMethod as pricingMethod " +
            " FROM ItemWarehouse iw inner join Item i on i.id = iw.itemId " +
            " WHERE iw.companyId = :companyId AND iw.warehouseId = :warehouseId AND iw.itemId = :itemId ")
    Optional<ItemWarehouseResponse> getItemWareHouseBy(@Param("companyId") Long companyId,
                                                       @Param("warehouseId") Long warehouseId,
                                                       @Param("itemId") Long itemId);*/

    @Query(
            value = """
                    SELECT
                        i.id                 AS id,
                        SUM(iw.available)    AS available,
                        i.unit               AS unit,
                        i.code               AS code,
                        i.name               AS name,
                        i.pricing_method     AS pricingMethod
                    FROM {h-schema}item_warehouse iw
                    INNER JOIN {h-schema}item i ON i.id = iw.item_id
                    WHERE iw.company_id   = :cid
                      AND iw.warehouse_id = :warehouseId
                      AND iw.item_id      = :itemId
                    GROUP BY
                        i.id,
                        i.unit,
                        i.code,
                        i.name,
                        i.pricing_method
                    """,
            nativeQuery = true
    )
    Optional<ItemWarehouseResponse> getItemWareHouseBy(
            @Param("cid") Long cid,
            @Param("warehouseId") Long warehouseId,
            @Param("itemId") Long itemId
    );

    @Query(
            value = """
                    SELECT
                        i.id                 AS id,
                        SUM(iw.available)    AS available,
                        i.unit               AS unit,
                        i.code               AS code,
                        i.name               AS name,
                        i.pricing_method     AS pricingMethod
                    FROM {h-schema}item_warehouse iw
                    INNER JOIN {h-schema}item i ON i.id = iw.item_id
                    WHERE iw.company_id = :cid
                      AND (-1 = :warehouseId OR iw.warehouse_id = :warehouseId)
                      AND iw.location_id = :locationId
                      AND iw.item_id = :itemId
                    GROUP BY
                        i.id,
                        i.unit,
                        i.code,
                        i.name,
                        i.pricing_method
                    """,
            nativeQuery = true
    )
    Optional<ItemWarehouseResponse> getItemWareHouseBy(
            @Param("cid") Long cid,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("itemId") Long itemId
    );

    @Query(value = """
            SELECT
                i.id                AS itemId,
                i.code              AS itemCode,
                i.name              AS itemName,
                i.unit,
                        
                s.id                AS siteId,
                s.code              AS siteCode,
                s.name              AS siteName,
                        
                w.id                AS warehouseId,
                w.code              AS warehouseCode,
                w.name              AS warehouseName,
                        
                base.available,
                base.allocated,
                base.allocated_gi   AS allocatedGi,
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
                    AND (-1 IN (:siteIds) OR wh.site_id IN (:siteIds))
                    AND (-1 IN (:warehouseIds) OR wh.warehouse_id IN (:warehouseIds))
                        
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
                        
            WHERE (-1 IN (:itemIds) OR i.id IN (:itemIds))
                        
            GROUP BY
                i.id, i.code, i.name, i.unit,
                s.id, s.code, s.name,
                w.id, w.code, w.name,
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
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("itemIds") Set<Long> itemIds
    );

    @Query("""
            SELECT iwh
            FROM ItemWarehouse iwh
            WHERE iwh.companyId   = :companyId
              AND (iwh.siteId IN :siteIds)
              AND (iwh.warehouseId IN :warehouseIds)
              AND (iwh.itemId IN :itemIds)
              AND (iwh.status = 1)
            """)
    Stream<ItemWarehouse> getItemWareHouseBy(
            @Param("companyId") Long companyId,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("itemIds") Set<Long> itemIds
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO(
                    iwh.id, iwh.warehouseId, iwh.locationId, iwh.locationType, iwh.siteId, iwh.itemId,
                    iwh.unit, iwh.available, iwh.onHand, iwh.allocated, iwh.allocatedSo, iwh.allocatedGi,
                    iwh.quantityPo, iwh.quantityPp,
                    iwh.companyId, iwh.createDate, iwh.createBy, iwh.modifiedDate,
                    iwh.updateBy, iwh.version, iwh.status
                )
            FROM ItemWarehouse iwh
            WHERE iwh.companyId = :companyId
              AND (iwh.siteId IN :siteIds)
              AND (iwh.warehouseId IN :warehouseIds)
              AND (iwh.itemId IN :itemIds)
              AND (iwh.status = 1)
            """)
    Stream<ItemWarehouseDTO> getItemWareHouseDTOsBy(
            @Param("companyId") Long companyId,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("itemIds") Set<Long> itemIds
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO(
                    iwh.id, iwh.warehouseId, wh.code, wh.name,
                    iwh.locationId, lc.code, lc.type, lc.name,
                    iwh.siteId, st.code, st.name, iwh.itemId, it.code, it.name,
                    iwh.unit, iwh.available, iwh.onHand, it.minOnHand, it.maxOnHand,
                    iwh.allocated, iwh.allocatedSo, iwh.allocatedGi,
                    iwh.quantityPo, iwh.quantityPp,
                    iwh.companyId, iwh.createDate, iwh.createBy, iwh.modifiedDate,
                    iwh.updateBy, iwh.version, iwh.status
                )
            FROM ItemWarehouse iwh
                LEFT JOIN Item it ON it.id = iwh.itemId
                LEFT JOIN Site st ON st.id = iwh.siteId
                LEFT JOIN Warehouse wh ON wh.id = iwh.warehouseId
                LEFT JOIN Warehouse lc ON lc.id = iwh.locationId
            WHERE iwh.companyId = :companyId
              AND (iwh.itemId = :itemId)
              AND (-1 = :status OR iwh.status = :status)
            """)
    Stream<ItemWarehouseDTO> getItemWareHouseDTOsBy(
            @Param("companyId") Long companyId,
            @Param("itemId") Long itemId,
            @Param("status") Integer status
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO(
                    iwh.id, iwh.warehouseId, wh.code, wh.name,
                    iwh.locationId, lc.code, lc.type, lc.name,
                    iwh.siteId, st.code, st.name, iwh.itemId, it.code, it.name,
                    iwh.unit, iwh.available, iwh.onHand, it.minOnHand, it.maxOnHand,
                    iwh.allocated, iwh.allocatedSo, iwh.allocatedGi,
                    iwh.quantityPo, iwh.quantityPp,
                    iwh.companyId, iwh.createDate, iwh.createBy, iwh.modifiedDate,
                    iwh.updateBy, iwh.version, iwh.status
                )
            FROM ItemWarehouse iwh
                LEFT JOIN Item it ON it.id = iwh.itemId
                LEFT JOIN Site st ON st.id = iwh.siteId
                LEFT JOIN Warehouse wh ON wh.id = iwh.warehouseId
                LEFT JOIN Warehouse lc ON lc.id = iwh.locationId
            WHERE iwh.companyId = :companyId
              AND (iwh.itemId IN :itemIds)
              AND (iwh.status = 1)
            """)
    Stream<ItemWarehouseDTO> getItemWareHouseDTOsBy(
            @Param("companyId") Long companyId,
            @Param("itemIds") Set<Long> itemIds
    );

    @Query("""
            SELECT iwh
            FROM ItemWarehouse iwh
            WHERE iwh.companyId   = :companyId
              AND (iwh.warehouseId IN :warehouseIds)
              AND (iwh.status = 1)
            """)
    List<ItemWarehouse> getItemWareHouse(
            @Param("companyId") Long companyId,
            @Param("warehouseIds") Set<Long> warehouseIds
    );

    @Query(value = """
            SELECT
                iw.id               AS id,
                iw.warehouse_id     AS warehouseId,
                NULL                AS warehouseCode,
                NULL                AS warehouseName,
                iw.location_id      AS locationId,
                NULL                AS locationCode,
                NULL                AS locationName,
                iw.site_id          AS siteId,
                NULL                AS siteCode,
                NULL                AS siteName,
                iw.item_id          AS itemId,
                i.code              AS itemCode,
                i.name              AS itemName,
                i.pricing_method    AS pricingMethod,
                iw.unit             AS unit,
                iw.available        AS available,
                iw.on_hand          AS onHand,
                iw.allocated        AS allocated,
                iw.allocated_so     AS allocatedSo,
                iw.allocated_gi     AS allocatedGi,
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
            WHERE iw.company_id = :cid
              AND iw.status = 1
              AND (-1 IN (:itemIds)       OR iw.item_id      IN (:itemIds))
              AND ('#' IN (:itemCodes)    OR i.code          IN (:itemCodes))
              AND (-1 IN (:warehouseIds)  OR iw.warehouse_id IN (:warehouseIds))
              AND (-1 IN (:siteIds)       OR iw.site_id      IN (:siteIds))
              AND (-1 IN (:locationIds)   OR iw.location_id  IN (:locationIds))
              AND (-1 IN (:goodsGroupIds) OR i.goods_group_id IN (:goodsGroupIds))
              AND (-1 IN (:goodsTypeIds)  OR i.goods_type_id  IN (:goodsTypeIds))
            """, nativeQuery = true)
    Stream<ItemWarehouseResponse> findByContext(
            @Param("cid") Long cid,
            @Param("itemIds") Set<Long> itemIds,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("locationIds") Set<Long> locationIds,
            @Param("goodsGroupIds") Set<Long> goodsGroupIds,
            @Param("goodsTypeIds") Set<Long> goodsTypeIds
    );

    @Query("""
            SELECT COUNT(iw) > 0
            FROM ItemWarehouse iw
            WHERE iw.companyId = :companyId
              AND iw.locationId = :locationId
              AND (iw.onHand > 0 OR iw.allocated > 0)
              AND iw.status = 1
            """)
    boolean existsActiveInventoryByLocation(
            @Param("companyId") Long companyId,
            @Param("locationId") Long locationId
    );
}