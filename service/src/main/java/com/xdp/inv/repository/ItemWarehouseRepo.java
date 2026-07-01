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

    Stream<ItemWarehouse> findByCompanyIdAndItemCodeInAndWarehouseCodeInAndSiteCodeIn(
            Long cid, Set<String> itemCodes, Set<String> warehouseCodes, Set<String> siteCodes
    );

    List<ItemWarehouse> findByCompanyIdAndItemCodeAndWarehouseCode(Long companyId, String itemCode, String warehouseCode);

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
                        iw.quantity_po      AS quantityPo,
                        iw.quantity_pp      AS quantityPp,
                    
                        isite.last_cost     AS lastCost,
                        isite.average_cost  AS averageCost,
                        COALESCE(isite.average_cost, 0) * COALESCE(iw.available, 0) AS totalAmount
                    
                    FROM {h-schema}item_warehouse iw
                    JOIN {h-schema}item i ON i.code = iw.item_code
                    JOIN {h-schema}site s ON s.code = iw.site_code
                    JOIN {h-schema}warehouse w ON w.code = iw.warehouse_code
                    LEFT JOIN {h-schema}warehouse l 
                        ON l.code = iw.location_code
                        AND l.code = iw.warehouse_code
                    LEFT JOIN cfg ON TRUE
                    LEFT JOIN {h-schema}item_site isite
                        ON isite.item_code = iw.item_code
                        AND isite.site_code = (
                            CASE
                                WHEN cfg.pricing_type = 'COMPANY' THEN '0'
                                ELSE iw.site_code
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
                    JOIN {h-schema}item i ON i.code = iw.item_code
                    JOIN {h-schema}site s ON s.code = iw.site_code
                    JOIN {h-schema}warehouse w ON w.id = iw.warehouse_code
                    LEFT JOIN {h-schema}warehouse l ON l.id = iw.location_code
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
                        iw.quantity_po      AS quantityPo,
                        iw.quantity_pp      AS quantityPp,
                    
                        isite.last_cost     AS lastCost,
                        isite.average_cost  AS averageCost,
                        COALESCE(isite.average_cost, 0) * COALESCE(iw.available, 0) AS totalAmount
                    
                    FROM {h-schema}item_warehouse iw
                    JOIN {h-schema}item i ON i.code = iw.item_code
                    JOIN {h-schema}site s ON s.code = iw.site_code
                    JOIN {h-schema}warehouse w ON w.code = iw.warehouse_code
                    LEFT JOIN {h-schema}warehouse l 
                        ON l.code = iw.location_code
                        AND l.code = iw.warehouse_code
                    LEFT JOIN cfg ON TRUE
                    LEFT JOIN {h-schema}item_site isite
                        ON isite.item_code = iw.item_code
                        AND isite.site_code = (
                            CASE
                                WHEN cfg.pricing_type = 'COMPANY' THEN '0'
                                ELSE iw.site_code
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
                        AND ('#' IN :warehouseCodes OR iw.warehouse_code IN (:warehouseCodes))
                        AND ('#' IN :siteCodes OR iw.site_code IN (:siteCodes))
                        AND ('#' IN :itemCodes OR iw.item_code IN (:itemCodes))
                        AND ('#' IN :locationCodes OR iw.location_code IN (:locationCodes))
                        AND ('#' IN :units OR iw.unit IN :units)
                        AND (
                            iw.location_code IS NULL
                            OR iw.warehouse_code <> iw.location_code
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
                        iw.quantity_po      AS quantityPo,
                        iw.quantity_pp      AS quantityPp,
                    
                        isite.last_cost     AS lastCost,
                        isite.average_cost  AS averageCost,
                        COALESCE(isite.average_cost, 0) * COALESCE(iw.available, 0) AS totalAmount
                    
                    FROM {h-schema}item_warehouse iw
                    JOIN {h-schema}item i ON i.code = iw.item_code
                    JOIN {h-schema}site s ON s.code = iw.site_code
                    JOIN {h-schema}warehouse w ON w.code = iw.warehouse_code
                    LEFT JOIN {h-schema}warehouse l 
                        ON l.code = iw.location_code
                        AND l.code = iw.warehouse_code
                    LEFT JOIN cfg ON TRUE
                    LEFT JOIN {h-schema}item_site isite
                        ON isite.item_code = iw.item_code
                        AND isite.site_code = (
                            CASE
                                WHEN cfg.pricing_type = 'COMPANY' THEN '0'
                                ELSE iw.site_code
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

    @Query("SELECT iw FROM ItemWarehouse iw WHERE iw.companyId = :companyId AND iw.siteCode = :siteCode AND " +
            "iw.warehouseCode = :warehouseCode AND iw.itemCode = :itemCode AND iw.unit = :unit")
    Optional<ItemWarehouse> findByCompanyIdAndSiteCodeAndWarehouseCodeAndItemCodeAndUnit(@Param("companyId") Long companyId,
                                                                                         @Param("siteCode") String siteCode,
                                                                                         @Param("warehouseCode") String warehouseCode,
                                                                                         @Param("itemCode") String itemCode,
                                                                                         @Param("unit") String unit);

    @Query(
            value = """
                    SELECT
                        i.id                 AS id,
                        SUM(iw.available)    AS available,
                        i.unit               AS unit,
                        i.code               AS code,
                        i.code               AS itemCode,
                        i.name               AS name,
                        i.name               AS itemName,
                        iw.warehouse_code    AS warehouseCode,
                        i.pricing_method     AS pricingMethod
                    FROM {h-schema}item_warehouse iw
                    INNER JOIN {h-schema}item i ON i.code = iw.item_code
                    WHERE iw.company_id   = :cid
                      AND iw.warehouse_code = :warehouseCode
                      AND iw.item_code      = :itemCode
                    GROUP BY
                        i.id,
                        i.unit,
                        i.code,
                        i.name,
                        iw.warehouse_code,
                        i.pricing_method
                    """,
            nativeQuery = true
    )
    Optional<ItemWarehouseResponse> getItemWareHouseBy(
            @Param("cid") Long cid,
            @Param("warehouseCode") String warehouseCode,
            @Param("itemCode") String itemCode
    );

    @Query(
            value = """
                    SELECT
                        i.id                 AS id,
                        SUM(iw.available)    AS available,
                        i.unit               AS unit,
                        i.code               AS code,
                        i.code               AS itemCode,
                        i.name               AS name,
                        i.name               AS itemName,
                        iw.warehouse_code    AS warehouseCode,
                        i.pricing_method     AS pricingMethod
                    FROM {h-schema}item_warehouse iw
                    INNER JOIN {h-schema}item i ON i.code = iw.item_code
                    WHERE iw.company_id   = :cid
                      AND ('#' = :warehouseCode OR iw.warehouse_code = :warehouseCode)
                      AND iw.location_code  = :locationCode
                      AND iw.item_code      = :itemCode
                    GROUP BY
                        i.id,
                        i.unit,
                        i.code,
                        i.name,
                        iw.warehouse_code,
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

    @Query(value = """
            SELECT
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
                    wh.item_code,
                    wh.site_code,
                    wh.warehouse_code,
            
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
                    AND ('#' IN (:siteCodes) OR wh.site_code IN (:siteCodes))
                    AND ('#' IN (:warehouseCodes) OR wh.warehouse_code IN (:warehouseCodes))
            
                GROUP BY
                    wh.item_code,
                    wh.site_code,
                    wh.warehouse_code
            
            ) base
            
            JOIN {h-schema}item i
                ON i.code = base.item_code
                AND i.company_id = :cid
                AND i.status = 1
            
            LEFT JOIN {h-schema}site s
                ON s.code = base.site_code
            
            LEFT JOIN {h-schema}warehouse w
                ON w.code = base.warehouse_code
            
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
                        e.item_code = i.code
                        AND e.company_id = i.company_id
                ) x
                ORDER BY unit_key, priority
            
            ) u ON TRUE
            
            WHERE ('#' IN (:itemCodes) OR i.code IN (:itemCodes))
            
            GROUP BY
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

    @Query("""
            SELECT iwh
            FROM ItemWarehouse iwh
            WHERE iwh.companyId   = :companyId
              AND ('#' IN :siteCodes OR iwh.siteCode IN :siteCodes)
              AND ('#' IN :warehouseCodes OR iwh.warehouseCode IN :warehouseCodes)
              AND ('#' IN :itemCodes OR iwh.itemCode IN :itemCodes)
              AND (iwh.status = 1)
            """)
    Stream<ItemWarehouse> getItemWareHouseBy(
            @Param("companyId") Long companyId,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("itemCodes") Set<String> itemCodes
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO(
                    iwh.id, iwh.warehouseCode, iwh.locationCode, iwh.locationType, iwh.siteCode, iwh.itemCode,
                    iwh.unit, iwh.available, iwh.onHand, iwh.allocated, iwh.allocatedSo, iwh.allocatedGi,
                    iwh.quantityPo, iwh.quantityPp,
                    iwh.companyId, iwh.createDate, iwh.createBy, iwh.modifiedDate,
                    iwh.updateBy, iwh.version, iwh.status
                )
            FROM ItemWarehouse iwh
            WHERE iwh.companyId = :companyId
              AND ('#' IN :siteCodes OR iwh.siteCode IN :siteCodes)
              AND ('#' IN :warehouseCodes OR iwh.warehouseCode IN :warehouseCodes)
              AND ('#' IN :itemCodes OR iwh.itemCode IN :itemCodes)
              AND (iwh.status = 1)
            """)
    Stream<ItemWarehouseDTO> getItemWareHouseDTOsBy(
            @Param("companyId") Long companyId,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("itemCodes") Set<String> itemCodes
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO(
                    iwh.id, wh.code, wh.name,
                    lc.code, lc.type, lc.name,
                    st.code, st.name, it.code, it.name,
                    iwh.unit, iwh.available, iwh.onHand, it.minOnHand, it.maxOnHand,
                    iwh.allocated, iwh.allocatedSo, iwh.allocatedGi,
                    iwh.quantityPo, iwh.quantityPp,
                    iwh.companyId, iwh.createDate, iwh.createBy, iwh.modifiedDate,
                    iwh.updateBy, iwh.version, iwh.status
                )
            FROM ItemWarehouse iwh
                LEFT JOIN Item it ON it.code = iwh.itemCode
                LEFT JOIN Site st ON st.code = iwh.siteCode
                LEFT JOIN Warehouse wh ON wh.code = iwh.warehouseCode
                LEFT JOIN Warehouse lc ON lc.code = iwh.locationCode
            WHERE iwh.companyId = :companyId
              AND (iwh.itemCode = :itemCode)
              AND (-1 = :status OR iwh.status = :status)
            """)
    Stream<ItemWarehouseDTO> getItemWareHouseDTOsBy(
            @Param("companyId") Long companyId,
            @Param("itemCode") String itemCode,
            @Param("status") Integer status
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO(
                    iwh.id, wh.code, wh.name,
                    lc.code, lc.type, lc.name,
                    st.code, st.name, it.code, it.name,
                    iwh.unit, iwh.available, iwh.onHand, it.minOnHand, it.maxOnHand,
                    iwh.allocated, iwh.allocatedSo, iwh.allocatedGi,
                    iwh.quantityPo, iwh.quantityPp,
                    iwh.companyId, iwh.createDate, iwh.createBy, iwh.modifiedDate,
                    iwh.updateBy, iwh.version, iwh.status
                )
            FROM ItemWarehouse iwh
                LEFT JOIN Item it ON it.code = iwh.itemCode
                LEFT JOIN Site st ON st.code = iwh.siteCode
                LEFT JOIN Warehouse wh ON wh.code = iwh.warehouseCode
                LEFT JOIN Warehouse lc ON lc.code = iwh.locationCode
            WHERE iwh.companyId = :companyId
              AND (iwh.itemCode IN :itemCodes)
              AND (iwh.status = 1)
            """)
    Stream<ItemWarehouseDTO> getItemWareHouseDTOsBy(
            @Param("companyId") Long companyId,
            @Param("itemCodes") Set<String> itemCodes
    );

    @Query("""
            SELECT iwh
            FROM ItemWarehouse iwh
            WHERE iwh.companyId   = :companyId
              AND (iwh.warehouseCode IN :warehouseCodes)
              AND (iwh.status = 1)
            """)
    List<ItemWarehouse> getItemWareHouse(
            @Param("companyId") Long companyId,
            @Param("warehouseCodes") Set<String> warehouseCodes
    );

    @Query(value = """
            SELECT
                iw.id               AS id,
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
            LEFT JOIN {h-schema}item i ON i.code = iw.item_code AND i.company_id = iw.company_id
            WHERE iw.company_id = :cid
              AND iw.status = 1
              AND ('#' IN (:itemCodes)      OR iw.item_code         IN (:itemCodes))
              AND ('#' IN (:warehouseCodes) OR iw.warehouse_code    IN (:warehouseCodes))
              AND ('#' IN (:siteCodes)      OR iw.site_code         IN (:siteCodes))
              AND ('#' IN (:locationCodes)  OR iw.location_code     IN (:locationCodes))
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

    @Query("""
            SELECT COUNT(iw) > 0
            FROM ItemWarehouse iw
            WHERE iw.companyId = :companyId
              AND iw.locationCode = :locationCode
              AND (iw.onHand > 0 OR iw.allocated > 0)
              AND iw.status = 1
            """)
    boolean existsActiveInventoryByLocation(
            @Param("companyId") Long companyId,
            @Param("locationCode") String locationCode
    );

}