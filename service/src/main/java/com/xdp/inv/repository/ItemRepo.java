package com.xdp.inv.repository;

import com.xdp.inv.dto.projection.ItemLockIdentity;
import com.xdp.inv.dto.response.ItemStatisticResponse;
import com.xdp.inv.dto.response.ItemWarehouseSuggestResponse;
import com.xdp.inv.model.Item;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.response.ItemSuggestResponse;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
// Danh mục do MD sở hữu; giữ query legacy cho đến khi hoàn tất chuyển luồng và báo cáo.
@Deprecated(forRemoval = true)
public interface ItemRepo extends BaseRepo<Item, Long> {

    String TRANSLATE_I = "(LOWER(TRANSLATE(CONCAT(COALESCE(i.code, ''), ' ', COALESCE(i.name, '')), '" + ApplicationConstants.VIET_DIACRITICS + "', '" + ApplicationConstants.VIET_ALPHABETS + "')) LIKE CONCAT('%', LOWER(TRANSLATE(:keyword, '" + ApplicationConstants.VIET_DIACRITICS + "', '" + ApplicationConstants.VIET_ALPHABETS + "')), '%') OR :keyword = '#')";
    String TRANSLATE_IT = "(LOWER(TRANSLATE(CONCAT(COALESCE(it.code, ''), ' ', COALESCE(it.name, '')), '" + ApplicationConstants.VIET_DIACRITICS + "', '" + ApplicationConstants.VIET_ALPHABETS + "')) LIKE CONCAT('%', LOWER(TRANSLATE(:keyword, '" + ApplicationConstants.VIET_DIACRITICS + "', '" + ApplicationConstants.VIET_ALPHABETS + "')), '%') OR :keyword = '#')";

    Optional<Item> findByCompanyIdAndCode(Long cid, String code);

    @Query("""
            SELECT i.id AS id, i.code AS code FROM Item i
             WHERE i.companyId = :companyId
               AND i.code IN :codes
             ORDER BY i.id
            """)
    List<ItemLockIdentity> findLockIdentityByCompanyIdAndCodeIn(
            @Param("companyId") Long companyId,
            @Param("codes") Set<String> codes);

    @Query("""
            SELECT i.id AS id, i.code AS code FROM Item i
             WHERE i.companyId = :companyId
               AND i.goodsTypeId = :goodsTypeId
             ORDER BY i.id
            """)
    List<ItemLockIdentity> findLockIdentityByCompanyIdAndGoodsTypeId(
            @Param("companyId") Long companyId,
            @Param("goodsTypeId") Long goodsTypeId);

    @Query("""
            SELECT i.id AS id, i.code AS code FROM Item i
             WHERE i.companyId = :companyId AND i.id = :id
            """)
    Optional<ItemLockIdentity> findLockIdentityByCompanyIdAndId(
            @Param("companyId") Long companyId,
            @Param("id") Long id);

    List<Item> findByCompanyIdAndCodeIn(Long cid, Set<String> codes);

    @Query("SELECT i " +
            "  FROM Item i where i.companyId= :companyId and i.id = :id")
    Optional<Item> findByCompanyIdAndId(@Param("companyId") Long cid,
                                        @Param("id") Long id);

    @Query("SELECT i FROM Item i where i.companyId= :companyId and (i.id IN :ids) ")
    Stream<Item> findByCompanyIdAndIds(@Param("companyId") Long cid,
                                       @Param("ids") Set<Long> ids);

    @Query("""
            SELECT
                i.id AS id,
                i.code AS code,
                i.name AS name,
                i.unit AS unit,
                i.status AS status,
                COALESCE(i.useManualLot, FALSE) AS useManualLot,
                COALESCE(i.lotManaged, FALSE) AS lotManaged,
                COALESCE(i.serialRequired, FALSE) AS serialRequired,
                COALESCE(i.serialSupplierRequired, FALSE) AS serialSupplierRequired,
                i.expiryManaged AS expiryManaged,
                i.expiryCalculationMethod AS expiryCalculationMethod,
                i.expiryDays AS expiryDays,
                i.expiryPolicyVersion AS expiryPolicyVersion
            FROM Item i
            WHERE i.companyId = :companyId
                AND i.status = 1
                AND i.id IN :ids
            """)
    Stream<ItemSuggestResponse> getIdActiveByIds(@Param("companyId") Long cid, @Param("ids") Set<Long> ids);

    @Query("SELECT i FROM Item i where i.companyId= :companyId and i.code in :codes")
    Stream<Item> findItemByCodes(@Param("companyId") Long cid,
                                 @Param("codes") Set<String> codes);

    @Query("""
                SELECT it
                FROM Item it
                WHERE it.companyId = :cid
                AND it.goodsTypeId = :goodsTypeId
            """)
    Stream<Item> findItemByGoodsTypeId(@Param("cid") Long cid,
                                       @Param("goodsTypeId") Long goodsTypeId);

    @Query("""
                SELECT it
                FROM Item it
                WHERE it.companyId = :cid
                AND it.goodsGroupId = :goodsGroupId
            """)
    Stream<Item> findItemByGoodsGroupId(@Param("cid") Long cid,
                                        @Param("goodsGroupId") Long goodsGroupId);

    @Query("""
                SELECT MAX(it.modifiedDate)
                FROM Item it
                WHERE it.companyId = :cid
            """)
    Instant getMaxLastModifiedDate(@Param("cid") Long cid);

    @Query("""
            SELECT
                i.id as id,
                i.code as code,
                i.name as name,
                wh.unit as unit,
                i.pricingMethod as pricingMethod,
                i.companyId as companyId, warehouse.code as warehouseCode,
                SUM(wh.available) as available
            FROM Item i
                INNER JOIN ItemWarehouse wh ON i.id = wh.itemId
                INNER JOIN Warehouse warehouse ON warehouse.id = wh.warehouseId
            WHERE i.companyId = :companyId and i.status =1 and i.code = :itemCode AND ('#' = :warehouseCode OR warehouse.code = :warehouseCode)
              AND """ + TRANSLATE_I + """
            GROUP BY i.id, i.code, i.name, wh.unit, i.pricingMethod, i.companyId, warehouse.code
            ORDER BY i.name DESC
            """)
    Page<ItemStatisticResponse> getItemStatistic(@Param("companyId") Long cid,
                                                 @Param("warehouseCode") String warehouseCode,
                                                 @Param("itemCode") String itemCode,
                                                 @Param("keyword") String keyword, Pageable pageable);

    @Query("""
            SELECT
                i.id AS id,
                i.pricingMethod AS pricingMethod,
                i.code AS code,
                i.name AS name,
                i.status AS status,
                i.unit AS unit,
                COALESCE(i.useManualLot, FALSE) AS useManualLot,
                COALESCE(i.lotManaged, FALSE) AS lotManaged,
                COALESCE(i.serialRequired, FALSE) AS serialRequired,
                COALESCE(i.serialSupplierRequired, FALSE) AS serialSupplierRequired,
                i.expiryManaged AS expiryManaged,
                i.expiryCalculationMethod AS expiryCalculationMethod,
                i.expiryDays AS expiryDays,
                i.expiryPolicyVersion AS expiryPolicyVersion,
                c.accountId AS accountId,
                c.revenueAccount AS revenueAccount,
                c.cogsAccount AS cogsAccount
            
            FROM Item i
                INNER JOIN ItemWarehouse wh ON i.id = wh.itemId
                INNER JOIN Category c ON c.id = i.goodsGroupId
            WHERE i.companyId = :companyId
                AND i.status = 1
                AND (-1L = :warehouseId OR wh.warehouseId = :warehouseId)
                AND """ + TRANSLATE_I + """
            GROUP BY i.id, i.status, i.code, i.name, i.unit, i.useManualLot, i.lotManaged,
                i.serialRequired, i.serialSupplierRequired,
                i.expiryManaged,
                i.expiryCalculationMethod,
                i.expiryDays,
                i.expiryPolicyVersion,
                i.pricingMethod, i.companyId, c.accountId, c.revenueAccount, c.cogsAccount
            ORDER BY i.name DESC
            """)
    Page<ItemSuggestResponse> searchItemWarehouse(@Param("companyId") Long cid,
                                                  @Param("warehouseId") Long warehouseId,
                                                  @Param("keyword") String keyword, Pageable pageable);

    @Query("""
            SELECT
                i.id AS id,
                i.pricingMethod AS pricingMethod,
                i.code AS code,
                i.name AS name,
                i.status AS status,
                i.unit AS unit,
                COALESCE(i.useManualLot, FALSE) AS useManualLot,
                COALESCE(i.lotManaged, FALSE) AS lotManaged,
                COALESCE(i.serialRequired, FALSE) AS serialRequired,
                COALESCE(i.serialSupplierRequired, FALSE) AS serialSupplierRequired,
                i.expiryManaged AS expiryManaged,
                i.expiryCalculationMethod AS expiryCalculationMethod,
                i.expiryDays AS expiryDays,
                i.expiryPolicyVersion AS expiryPolicyVersion
            FROM Item i
                INNER JOIN ItemWarehouse wh ON i.id = wh.itemId
            WHERE i.companyId = :companyId
                AND i.status = 1
                AND (-1L = :warehouseId OR wh.warehouseId = :warehouseId)
                AND """ + TRANSLATE_I + """
            GROUP BY i.id, i.status, i.code, i.name, i.unit, i.useManualLot, i.lotManaged,
                i.serialRequired, i.serialSupplierRequired,
                i.expiryManaged,
                i.expiryCalculationMethod,
                i.expiryDays,
                i.expiryPolicyVersion,
                i.pricingMethod, i.companyId
            ORDER BY i.name DESC
            """)
    List<ItemSuggestResponse> searchItemWarehouseNoPage(@Param("companyId") Long cid,
                                                        @Param("warehouseId") Long warehouseId,
                                                        @Param("keyword") String keyword);


    @Query("""
            SELECT NEW com.xdp.md.sdk.dto.ItemDTO(
                it.id, it.code, it.sku, it.name, it.description, it.unit, it.goodsTypeId,
                it.goodsOriginId, it.goodsGroupId, gg.code, it.goodsPropertyId, gt.itemType,
                it.pricingMethod, COALESCE(it.lotManaged, FALSE), COALESCE(it.useManualLot, FALSE),
                COALESCE(it.serialRequired, FALSE), COALESCE(it.serialSupplierRequired, FALSE),
                it.standardCost,
                it.leadTime, it.safetyStock, it.stock, it.shelfLife, it.minOnHand, it.maxOnHand,
                gg.accountId, gg.revenueAccount, gg.cogsAccount,
                it.vendorId, it.vendorItemCode, it.orgId,
                it.companyId, it.createDate, it.createBy, it.modifiedDate,
                it.updateBy, it.version, it.status,
                it.expiryManaged,
                it.expiryCalculationMethod,
                it.expiryDays,
                it.expiryPolicyVersion
            )
            FROM Item it
            INNER JOIN Category gg ON gg.id = it.goodsGroupId
            INNER JOIN Category gt ON gt.id = it.goodsTypeId
            WHERE it.companyId = :companyId
              AND """ + TRANSLATE_IT + """
                  AND (-1 IN :goodsTypeIds OR it.goodsTypeId IN :goodsTypeIds)
                  AND (-1 IN :goodsGroupIds OR it.goodsGroupId IN :goodsGroupIds)
                  AND (-1 IN :goodsOriginIds OR it.goodsOriginId IN :goodsOriginIds)
                  AND (-1 IN :goodsPropertyIds OR it.goodsPropertyId IN :goodsPropertyIds)
                  AND ('#' IN :pricingMethods OR it.pricingMethod IN :pricingMethods)
                  AND ('#' IN :units OR it.unit IN :units)
                  AND ('#' IN :accountIds OR it.accountId IN :accountIds)
                  AND (-1 = :status OR it.status = :status)
                ORDER BY it.createDate, it.code DESC
            """)
    Page<ItemDTO> findSearch(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("goodsTypeIds") Set<Long> goodsTypeIds,
            @Param("goodsGroupIds") Set<Long> goodsGroupIds,
            @Param("goodsOriginIds") Set<Long> goodsOriginIds,
            @Param("goodsPropertyIds") Set<Long> goodsPropertyIds,
            @Param("pricingMethods") Set<String> pricingMethods,
            @Param("units") Set<String> units,
            @Param("accountIds") Set<String> accountIds,
            @Param("status") Integer status,
            Pageable pageable
    );

    String ITEM_DTO_BY_IDS_QUERY = """
            SELECT DISTINCT NEW com.xdp.md.sdk.dto.ItemDTO(
                it.id, it.code, it.sku, it.name, it.description, it.unit, it.goodsTypeId,
                it.goodsOriginId, it.goodsGroupId, gg.code, it.goodsPropertyId, gt.itemType,
                it.pricingMethod, COALESCE(it.lotManaged, FALSE), COALESCE(it.useManualLot, FALSE),
                COALESCE(it.serialRequired, FALSE), COALESCE(it.serialSupplierRequired, FALSE),
                it.standardCost, it.leadTime, it.safetyStock, it.stock, it.shelfLife, it.minOnHand,
                it.maxOnHand, gg.accountId, gg.revenueAccount, gg.cogsAccount,
                it.grossWeight, it.weightUnit, it.size, it.netWeight, it.oldMaterialNumber,
                it.vendorId, it.vendorItemCode, it.orgId,
                it.companyId, it.createDate, it.createBy, it.modifiedDate,
                it.updateBy, it.version, it.status,
                it.expiryManaged,
                it.expiryCalculationMethod,
                it.expiryDays,
                it.expiryPolicyVersion
            )
            FROM Item it
            LEFT JOIN Category gg ON gg.id = it.goodsGroupId
            LEFT JOIN Category gt ON gt.id = it.goodsTypeId
            WHERE it.companyId = :companyId
              AND (it.id IN :ids)
            """;

    @Query(ITEM_DTO_BY_IDS_QUERY + """
            AND it.status = 1
            ORDER BY it.createDate DESC
            """)
    Stream<ItemDTO> getItemDTOByIds(
            @Param("companyId") Long companyId,
            @Param("ids") Set<Long> ids
    );

    // Validation must see inactive items without changing the active-only getter contract.
    @Query(ITEM_DTO_BY_IDS_QUERY + """
            ORDER BY it.createDate DESC
            """)
    Stream<ItemDTO> findItemDTOByIds(
            @Param("companyId") Long companyId,
            @Param("ids") Set<Long> ids
    );

    // Post-process fetch tagType + tags (List<String> không dùng được trong JPQL constructor projection)
    @Query("SELECT it FROM Item it WHERE it.companyId = :companyId AND it.id IN :ids")
    List<Item> findTagInfoByIds(
            @Param("companyId") Long companyId,
            @Param("ids") Set<Long> ids
    );

    String ITEM_DTO_BY_CODES_QUERY = """
            SELECT DISTINCT NEW com.xdp.md.sdk.dto.ItemDTO(
                it.id, it.code, it.sku, it.name, it.description, it.unit, it.goodsTypeId,
                it.goodsOriginId, it.goodsGroupId, gg.code, it.goodsPropertyId, gt.itemType,
                it.pricingMethod, COALESCE(it.lotManaged, FALSE), COALESCE(it.useManualLot, FALSE),
                COALESCE(it.serialRequired, FALSE), COALESCE(it.serialSupplierRequired, FALSE),
                it.standardCost,
                it.leadTime, it.safetyStock, it.stock, it.shelfLife, it.minOnHand, it.maxOnHand,
                gg.accountId, gg.revenueAccount, gg.cogsAccount,
                it.vendorId, it.vendorItemCode, it.orgId,
                it.companyId, it.createDate, it.createBy, it.modifiedDate,
                it.updateBy, it.version, it.status,
                it.expiryManaged,
                it.expiryCalculationMethod,
                it.expiryDays,
                it.expiryPolicyVersion
            )
            FROM Item it
            LEFT JOIN Category gg ON gg.id = it.goodsGroupId
            LEFT JOIN Category gt ON gt.id = it.goodsTypeId
            WHERE it.companyId = :companyId
              AND (it.code IN :codes)
            """;

    @Query(ITEM_DTO_BY_CODES_QUERY + """
            AND it.status = 1
            ORDER BY it.createDate DESC
            """)
    Stream<ItemDTO> getItemDTOByCodes(
            @Param("companyId") Long companyId,
            @Param("codes") Set<String> codes
    );

    // Validation must see inactive items without changing the active-only getter contract.
    @Query(ITEM_DTO_BY_CODES_QUERY + """
            ORDER BY it.createDate DESC
            """)
    Stream<ItemDTO> findItemDTOByCodes(
            @Param("companyId") Long companyId,
            @Param("codes") Set<String> codes
    );

    @Query(value = """
            SELECT DISTINCT NEW com.xdp.md.sdk.dto.ItemDTO(
                it.id, it.code, it.sku, it.name, it.description, it.unit, it.goodsTypeId,
                it.goodsOriginId, it.goodsGroupId, gg.code, it.goodsPropertyId, gt.itemType,
                it.pricingMethod, it.standardCost, it.leadTime, it.safetyStock, it.stock, it.shelfLife, it.minOnHand,
                it.maxOnHand, gg.accountId, gg.revenueAccount, gg.cogsAccount,
                it.grossWeight, it.weightUnit, it.size, it.netWeight, it.oldMaterialNumber,
                it.vendorId, it.vendorItemCode, it.orgId,
                it.companyId, it.createDate, it.createBy, it.modifiedDate,
                it.updateBy, it.version, it.status
            )
            FROM Item it
            LEFT JOIN Category gg ON gg.id = it.goodsGroupId
            LEFT JOIN Category gt ON gt.id = it.goodsTypeId
            WHERE it.companyId = :companyId
              AND (-1 = :status OR it.status = :status)
              AND (
                  ('#' IN :codes AND -1L IN :ids)
                  OR (it.code IN :codes)
                  OR (it.id IN :ids)
              )
            ORDER BY it.createDate DESC
            """,
            countQuery = """
            SELECT COUNT(DISTINCT it.id)
            FROM Item it
            WHERE it.companyId = :companyId
              AND (-1 = :status OR it.status = :status)
              AND (
                  ('#' IN :codes AND -1L IN :ids)
                  OR (it.code IN :codes)
                  OR (it.id IN :ids)
              )
            """)
    Page<ItemDTO> searchByCodesOrIds(
            @Param("companyId") Long companyId,
            @Param("codes") Set<String> codes,
            @Param("ids") Set<Long> ids,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query(value = """
            SELECT
                i.id        AS id,
                i.code      AS code,
                i.name      AS name,
                i.status AS status,
                i.unit      AS unit,
                i.item_name_xml AS itemNameXML,
                COALESCE(i.use_manual_lot, FALSE) AS useManualLot,
                COALESCE(i.lot_managed, FALSE) AS lotManaged,
                COALESCE(i.serial_required, FALSE) AS serialRequired,
                COALESCE(i.serial_supplier_required, FALSE) AS serialSupplierRequired,
                i.expiry_managed AS expiryManaged,
                i.expiry_calculation_method AS expiryCalculationMethod,
                i.expiry_days AS expiryDays,
                i.expiry_policy_version AS expiryPolicyVersion,
            
                JSONB_AGG(
                    JSONB_BUILD_OBJECT(
                        'unit', u.unit_key,
                        'rate', u.rate
                    )
                    ORDER BY u.priority
                )::TEXT AS stockUnits
            
            FROM {h-schema}item i
            
            LEFT JOIN LATERAL (
            
                SELECT DISTINCT ON (unit_key)
                    unit_key,
                    rate,
                    priority
                FROM (
                    SELECT
                        i.unit AS unit_key,
                        1      AS rate,
                        1      AS priority
            
                    UNION ALL
                    SELECT
                        e.from_unit AS unit_key,
                        e.rate,
                        2 AS priority
                    FROM {h-schema}item_exchange e
                    WHERE
                        e.item_id = i.id
                        AND e.company_id = i.company_id
            
                ) x
                ORDER BY unit_key, priority
            
            ) u ON TRUE
            
            WHERE
                i.company_id = :cid
                AND i.status = 1
                AND (-1 IN (:itemIds) OR i.id IN (:itemIds))
            
            GROUP BY
                i.id, i.status, i.code, i.name, i.unit, i.item_name_xml, i.use_manual_lot, i.lot_managed,
                i.serial_required, i.serial_supplier_required,
                i.expiry_managed,
                i.expiry_calculation_method,
                i.expiry_days,
                i.expiry_policy_version
            
            ORDER BY i.code DESC;
            """,
            nativeQuery = true)
    Stream<ItemSuggestResponse> getItemWithInfoExchanges(
            @Param("cid") Long cid,
            @Param("itemIds") Set<Long> itemIds
    );

    @Query(value = """
            SELECT
                i.id                         AS id,
                i.pricing_method             AS pricingMethod,
                c.account_id                 AS accountId,
                c.cogs_account               AS cogsAccount,
                c.revenue_account            AS revenueAccount,
                i.code                       AS code,
                i.name                       AS name,
                i.status AS status,
                i.unit                       AS unit,
                COALESCE(i.use_manual_lot, FALSE) AS useManualLot,
                COALESCE(i.lot_managed, FALSE) AS lotManaged,
                COALESCE(i.serial_required, FALSE) AS serialRequired,
                COALESCE(i.serial_supplier_required, FALSE) AS serialSupplierRequired,
                i.expiry_managed AS expiryManaged,
                i.expiry_calculation_method AS expiryCalculationMethod,
                i.expiry_days AS expiryDays,
                i.expiry_policy_version AS expiryPolicyVersion,
                ct.item_type                 AS itemType,
                ARRAY(
                    SELECT DISTINCT u
                    FROM UNNEST(
                             COALESCE(
                                 ARRAY_AGG(e.from_unit) FILTER (WHERE e.from_unit IS NOT NULL),
                                 ARRAY[]::VARCHAR[]
                             )
                             || ARRAY[i.unit]
                        ) AS t(u)
                )                            AS exchanges
            FROM {h-schema}item i
            INNER JOIN {h-schema}category c ON c.id = i.goods_group_id
            INNER JOIN {h-schema}category ct ON ct.id = i.goods_type_id
            LEFT JOIN {h-schema}item_exchange e ON e.company_id = i.company_id AND e.item_id = i.id
            WHERE i.company_id = :companyId
              AND """ + TRANSLATE_I + """
              AND i.status = 1
              AND (i.id IN :itemIds OR -1 IN :itemIds)
              AND (ct.item_type IN :itemTypes OR '#' IN :itemTypes)
              AND (ct.item_type NOT IN :ignoreItemTypes OR '#' IN :ignoreItemTypes)
            GROUP BY i.id, i.status, i.pricing_method, c.account_id, c.cogs_account ,c.revenue_account , i.code, i.name,
                i.unit, i.use_manual_lot, i.lot_managed, i.serial_required,
                i.serial_supplier_required,
                i.expiry_managed,
                i.expiry_calculation_method,
                i.expiry_days,
                i.expiry_policy_version,
                ct.item_type
            ORDER BY i.code DESC
            """,
            countQuery = """
                    SELECT COUNT(*)
                    FROM {h-schema}item i
                    INNER JOIN {h-schema}category c ON c.id = i.goods_group_id
                    INNER JOIN {h-schema}category ct ON ct.id = i.goods_type_id
                    WHERE i.company_id = :companyId
                        AND """ + TRANSLATE_I + """
                        AND i.status = 1
                        AND (i.id IN :itemIds OR -1 IN :itemIds)
                        AND (ct.item_type IN :itemTypes OR '#' IN :itemTypes)
                        AND (ct.item_type NOT IN :ignoreItemTypes OR '#' IN :ignoreItemTypes)
                    """,
            nativeQuery = true)
    Page<ItemSuggestResponse> getSuggest(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("itemTypes") Set<String> itemTypes,
            @Param("ignoreItemTypes") Set<String> ignoreItemTypes,
            @Param("itemIds") Set<Long> itemIds,
            Pageable pageable
    );

    @Query(value = """
            SELECT i.id AS id,
               i.pricing_method                                        AS pricingMethod,
               c.account_id                                            AS accountId,
               c.revenue_account                                       AS revenueAccount,
               c.cogs_account                                          AS cogsAccount,
               i.code                                                  AS code,
               i.name                                                  AS name,
               i.unit                                                  AS unit,
               COALESCE(i.use_manual_lot, FALSE)                        AS useManualLot,
               COALESCE(i.lot_managed, FALSE)                           AS lotManaged,
               COALESCE(i.serial_required, FALSE)                       AS serialRequired,
               COALESCE(i.serial_supplier_required, FALSE)              AS serialSupplierRequired,
               i.expiry_managed                                        AS expiryManaged,
               i.expiry_calculation_method                             AS expiryCalculationMethod,
               i.expiry_days                                           AS expiryDays,
               i.expiry_policy_version                                 AS expiryPolicyVersion,
               ct.item_type                                            AS itemType,
               i.max_on_hand                                           AS maxOnHand,
               i.min_on_hand                                           AS minOnHand,
               ARRAY(
                   SELECT e.from_unit
                   FROM {h-schema}item_exchange e
                   WHERE e.company_id = i.company_id
                     AND e.item_id = i.id
                     AND e.from_unit IS NOT NULL
                   UNION
                   SELECT i.unit
               ) AS exchanges,
               JSONB_BUILD_OBJECT(
                   'id', :siteId,
                   'code', (SELECT s.code FROM {h-schema}site s WHERE s.company_id = :cid AND s.id = :siteId),
                   'name', (SELECT s.name FROM {h-schema}site s WHERE s.company_id = :cid AND s.id = :siteId),
                   'available', warehouse.site
               ) AS site,
               :siteId AS siteId,
               COALESCE(warehouse.warehouse_availability, '{}'::jsonb) AS warehouses,
               COALESCE(location.location_availability, '{}'::jsonb) AS locations,
               (
                   SELECT COALESCE(SUM(iw.available), 0)
                   FROM {h-schema}item_warehouse iw
                   WHERE iw.company_id = :cid
                     AND iw.item_id = i.id
                     AND (
                         (-1 = :warehouseId AND -1 = :locationId)
                         OR (:warehouseId <> -1 AND -1 = :locationId
                             AND iw.warehouse_id = :warehouseId
                             AND iw.location_id IS NULL)
                         OR (-1 = :warehouseId AND :locationId <> -1 AND iw.location_id = :locationId)
                         OR (:warehouseId <> -1 AND :locationId <> -1
                             AND iw.warehouse_id = :warehouseId
                             AND (
                                 (iw.location_id = :locationId AND EXISTS (
                                     SELECT 1
                                     FROM {h-schema}item_warehouse selected_location
                                     WHERE selected_location.company_id = iw.company_id
                                       AND selected_location.item_id = iw.item_id
                                       AND selected_location.warehouse_id = :warehouseId
                                       AND selected_location.location_id = :locationId
                                       AND selected_location.available > 0
                                 ))
                                 OR (iw.location_id IS NULL AND NOT EXISTS (
                                     SELECT 1
                                     FROM {h-schema}item_warehouse selected_location
                                     WHERE selected_location.company_id = iw.company_id
                                       AND selected_location.item_id = iw.item_id
                                       AND selected_location.warehouse_id = :warehouseId
                                       AND selected_location.location_id = :locationId
                                       AND selected_location.available > 0
                                 ))
                             ))
                     )
               ) AS available
            FROM {h-schema}item i
                LEFT JOIN {h-schema}category c ON c.id = i.goods_group_id
                LEFT JOIN {h-schema}category ct ON ct.id = i.goods_type_id
                 LEFT JOIN LATERAL (
                    SELECT
                        SUM(t.available) AS site,
                        JSONB_OBJECT_AGG(t.location_id, t.available) AS location_availability
                    FROM (
                        SELECT
                            wl.id AS location_id,
                            SUM(iw.available) AS available
                        FROM {h-schema}item_warehouse iw
                        INNER JOIN {h-schema}warehouse_location wl ON wl.company_id = iw.company_id
                            AND wl.id = iw.location_id
                            AND wl.warehouse_id = iw.warehouse_id
                            AND wl.status = 1
                        WHERE iw.item_id = i.id
                          AND iw.company_id = i.company_id
                          AND iw.available > 0
                          AND iw.location_id IS NOT NULL
                        GROUP BY wl.id
                    ) t
                ) AS location ON TRUE
                LEFT JOIN LATERAL (
                    SELECT
                        SUM(t.available) AS site,
                        JSONB_OBJECT_AGG(t.warehouse_id, t.available) AS warehouse_availability
                    FROM (
                        SELECT
                            w.id AS warehouse_id,
                            SUM(iw.available) AS available
                        FROM {h-schema}item_warehouse iw
                        INNER JOIN {h-schema}warehouse w ON w.company_id = iw.company_id
                            AND w.id = iw.warehouse_id
                            AND w.status = 1
                        WHERE iw.item_id = i.id
                          AND iw.company_id = i.company_id
                          AND iw.available > 0
                          AND iw.warehouse_id IS NOT NULL
                          AND iw.location_id IS NULL
                        GROUP BY w.id
                    ) t
                ) AS warehouse ON TRUE
            WHERE i.company_id = :cid
                AND i.status = 1
                AND EXISTS (
                    SELECT 1
                    FROM {h-schema}item_warehouse wh
                    WHERE wh.company_id = i.company_id
                      AND wh.item_id = i.id
                      AND wh.available > 0
                      AND (-1 = :siteId OR wh.site_id = :siteId)
                      AND (
                          (-1 = :warehouseId AND -1 = :locationId)
                          OR (:warehouseId <> -1 AND -1 = :locationId
                              AND wh.warehouse_id = :warehouseId
                              AND wh.location_id IS NULL)
                          OR (-1 = :warehouseId AND :locationId <> -1 AND wh.location_id = :locationId)
                          OR (:warehouseId <> -1 AND :locationId <> -1
                              AND wh.warehouse_id = :warehouseId
                              AND (
                                  wh.location_id = :locationId
                                  OR (wh.location_id IS NULL AND NOT EXISTS (
                                      SELECT 1
                                      FROM {h-schema}item_warehouse selected_location
                                      WHERE selected_location.company_id = wh.company_id
                                        AND selected_location.item_id = wh.item_id
                                        AND selected_location.warehouse_id = :warehouseId
                                        AND selected_location.location_id = :locationId
                                        AND selected_location.available > 0
                                  ))
                              ))
                      )
                )
                AND """ + TRANSLATE_I + """
                AND (:itemCode = '#' OR i.code = :itemCode)
                AND (-1 IN :itemIds OR i.id IN :itemIds)
            ORDER BY i.code DESC
            """,
            countQuery = """
                    SELECT COUNT(*)
                    FROM {h-schema}item i
                    WHERE i.company_id = :cid
                        AND i.status = 1
                        AND EXISTS (
                            SELECT 1
                            FROM {h-schema}item_warehouse wh
                            WHERE wh.company_id = i.company_id
                              AND wh.item_id = i.id
                              AND wh.available > 0
                              AND (-1 = :siteId OR wh.site_id = :siteId)
                              AND (
                                  (-1 = :warehouseId AND -1 = :locationId)
                                  OR (:warehouseId <> -1 AND -1 = :locationId
                                      AND wh.warehouse_id = :warehouseId
                                      AND wh.location_id IS NULL)
                                  OR (-1 = :warehouseId AND :locationId <> -1 AND wh.location_id = :locationId)
                                  OR (:warehouseId <> -1 AND :locationId <> -1
                                      AND wh.warehouse_id = :warehouseId
                                      AND (
                                          wh.location_id = :locationId
                                          OR (wh.location_id IS NULL AND NOT EXISTS (
                                              SELECT 1
                                              FROM {h-schema}item_warehouse selected_location
                                              WHERE selected_location.company_id = wh.company_id
                                                AND selected_location.item_id = wh.item_id
                                                AND selected_location.warehouse_id = :warehouseId
                                                AND selected_location.location_id = :locationId
                                                AND selected_location.available > 0
                                          ))
                                      ))
                              )
                        )
                        AND """ + TRANSLATE_I + """
                        AND (:itemCode = '#' OR i.code = :itemCode)
                        AND (-1 IN :itemIds OR i.id IN :itemIds)
                    """, nativeQuery = true)
    Page<ItemWarehouseSuggestResponse> getItemSiteSuggest(
            @Param("cid") Long cid,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("itemIds") Set<Long> itemIds,
            @Param("itemCode") String itemCode,
            @Param("keyword") String keyword,
            Pageable pageable
    );

    @Query(value = """
            SELECT i.id                                                    AS id,
               i.pricing_method                                        AS pricingMethod,
               c.account_id                                            AS accountId,
               c.revenue_account                                       AS revenueAccount,
               c.cogs_account                                          AS cogsAccount,
               i.code                                                  AS code,
               i.name                                                  AS name,
               i.unit                                                  AS unit,
               COALESCE(i.use_manual_lot, FALSE)                        AS useManualLot,
               COALESCE(i.lot_managed, FALSE)                           AS lotManaged,
               COALESCE(i.serial_required, FALSE)                       AS serialRequired,
               COALESCE(i.serial_supplier_required, FALSE)              AS serialSupplierRequired,
               i.expiry_managed                                        AS expiryManaged,
               i.expiry_calculation_method                             AS expiryCalculationMethod,
               i.expiry_days                                           AS expiryDays,
               i.expiry_policy_version                                 AS expiryPolicyVersion,
               ct.item_type                                            AS itemType,
               i.max_on_hand                                           AS maxOnHand,
               i.min_on_hand                                           AS minOnHand,
               ARRAY(
                   SELECT e.from_unit
                   FROM {h-schema}item_exchange e
                   WHERE e.company_id = i.company_id
                     AND e.item_id = i.id
                     AND e.from_unit IS NOT NULL
                   UNION
                   SELECT i.unit
               )                                                       AS exchanges,
               JSONB_BUILD_OBJECT('available', warehouse.site)           AS site,
               COALESCE(warehouse.warehouse_availability, '{}'::jsonb) AS warehouses,
               COALESCE(location.location_availability, '{}'::jsonb)  AS locations,
               (
                   SELECT COALESCE(SUM(iw.available), 0)
                   FROM {h-schema}item_warehouse iw
                   LEFT JOIN {h-schema}site s ON s.id = iw.site_id
                   LEFT JOIN {h-schema}warehouse w ON w.id = iw.warehouse_id
                   WHERE iw.company_id = :cid
                     AND iw.item_id = i.id
                     AND ('#' IN (:siteCodes) OR s.code IN (:siteCodes))
                     AND ('#' IN (:warehouseCodes) OR w.code IN (:warehouseCodes))
               )                                                       AS available
            FROM {h-schema}item i
                LEFT JOIN {h-schema}category c ON c.id = i.goods_group_id
                LEFT JOIN {h-schema}category ct ON ct.id = i.goods_type_id
                LEFT JOIN LATERAL (
                    SELECT
                        SUM(t.available) AS site,
                        JSONB_OBJECT_AGG(t.warehouse_code, t.available) AS warehouse_availability
                    FROM (
                        SELECT
                            w.code AS warehouse_code,
                            SUM(iw.available) AS available
                        FROM {h-schema}item_warehouse iw
                        INNER JOIN {h-schema}warehouse w ON w.company_id = iw.company_id
                            AND w.id = iw.warehouse_id
                            AND w.status = 1
                        INNER JOIN {h-schema}site s ON s.company_id = iw.company_id
                            AND s.id = iw.site_id
                        WHERE iw.item_id = i.id
                          AND iw.company_id = i.company_id
                          AND iw.available > 0
                          AND ('#' IN (:siteCodes) OR s.code IN (:siteCodes))
                          AND ('#' IN (:warehouseCodes) OR w.code IN (:warehouseCodes))
                        GROUP BY w.code
                    ) t
                ) AS warehouse ON TRUE
                LEFT JOIN LATERAL (
                    SELECT
                        SUM(t.available) AS site,
                        JSONB_OBJECT_AGG(t.location_code, t.available) AS location_availability
                    FROM (
                        SELECT
                            wl.code AS location_code,
                            SUM(iw.available) AS available
                        FROM {h-schema}item_warehouse iw
                        INNER JOIN {h-schema}warehouse_location wl ON wl.company_id = iw.company_id
                            AND wl.id = iw.location_id
                            AND wl.warehouse_id = iw.warehouse_id
                            AND wl.status = 1
                        INNER JOIN {h-schema}warehouse w ON w.company_id = iw.company_id
                            AND w.id = iw.warehouse_id
                        INNER JOIN {h-schema}site s ON s.company_id = iw.company_id
                            AND s.id = iw.site_id
                        WHERE iw.item_id = i.id
                          AND iw.company_id = i.company_id
                          AND iw.available > 0
                          AND ('#' IN (:siteCodes) OR s.code IN (:siteCodes))
                          AND ('#' IN (:warehouseCodes) OR w.code IN (:warehouseCodes))
                        GROUP BY wl.code
                    ) t
                ) AS location ON TRUE
            WHERE i.company_id = :cid
                AND i.status = 1
                AND ('#' IN (:itemCodes) OR i.code IN (:itemCodes))
            ORDER BY i.code DESC
            """, nativeQuery = true)
    Stream<ItemWarehouseSuggestResponse> getItemSiteSuggestByCodes(
            @Param("cid") Long cid,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("warehouseCodes") Set<String> warehouseCodes,
            @Param("itemCodes") Set<String> itemCodes
    );

    @Query(value = """
            SELECT i.id                                                    AS id,
               i.pricing_method                                        AS pricingMethod,
               c.account_id                                            AS accountId,
               c.revenue_account                                       AS revenueAccount,
               c.cogs_account                                          AS cogsAccount,
               i.code                                                  AS code,
               i.name                                                  AS name,
               i.unit                                                  AS unit,
               COALESCE(i.use_manual_lot, FALSE)                        AS useManualLot,
               COALESCE(i.lot_managed, FALSE)                           AS lotManaged,
               COALESCE(i.serial_required, FALSE)                       AS serialRequired,
               COALESCE(i.serial_supplier_required, FALSE)              AS serialSupplierRequired,
               i.expiry_managed                                        AS expiryManaged,
               i.expiry_calculation_method                             AS expiryCalculationMethod,
               i.expiry_days                                           AS expiryDays,
               i.expiry_policy_version                                 AS expiryPolicyVersion,
               ct.item_type                                            AS itemType,
               i.max_on_hand                                           AS maxOnHand,
               i.min_on_hand                                           AS minOnHand,
               ARRAY(
                   SELECT e.from_unit
                   FROM {h-schema}item_exchange e
                   WHERE e.company_id = i.company_id
                     AND e.item_id = i.id
                     AND e.from_unit IS NOT NULL
                   UNION
                   SELECT i.unit
               )                                                       AS exchanges,
               JSONB_BUILD_OBJECT('available', warehouse.site)           AS site,
               COALESCE(warehouse.warehouse_availability, '{}'::jsonb) AS warehouses,
               COALESCE(location.location_availability, '{}'::jsonb)  AS locations,
               (
                   SELECT COALESCE(SUM(iw.available), 0)
                   FROM {h-schema}item_warehouse iw
                   WHERE iw.company_id = :cid
                     AND iw.item_id = i.id
                     AND (-1 IN (:siteIds) OR iw.site_id IN (:siteIds))
                     AND (-1 IN (:warehouseIds) OR iw.warehouse_id IN (:warehouseIds))
               )                                                       AS available
            FROM {h-schema}item i
                LEFT JOIN {h-schema}category c ON c.id = i.goods_group_id
                LEFT JOIN {h-schema}category ct ON ct.id = i.goods_type_id
                LEFT JOIN LATERAL (
                    SELECT
                        SUM(t.available) AS site,
                        JSONB_OBJECT_AGG(t.warehouse_id, t.available) AS warehouse_availability
                    FROM (
                        SELECT
                            w.id AS warehouse_id,
                            SUM(iw.available) AS available
                        FROM {h-schema}item_warehouse iw
                        INNER JOIN {h-schema}warehouse w ON w.company_id = iw.company_id
                            AND w.id = iw.warehouse_id
                            AND w.status = 1
                        WHERE iw.item_id = i.id
                          AND iw.company_id = i.company_id
                          AND iw.available > 0
                          AND (-1 IN (:siteIds) OR iw.site_id IN (:siteIds))
                          AND (-1 IN (:warehouseIds) OR w.id IN (:warehouseIds))
                        GROUP BY w.id
                    ) t
                ) AS warehouse ON TRUE
                LEFT JOIN LATERAL (
                    SELECT
                        SUM(t.available) AS site,
                        JSONB_OBJECT_AGG(t.location_id, t.available) AS location_availability
                    FROM (
                        SELECT
                            wl.id AS location_id,
                            SUM(iw.available) AS available
                        FROM {h-schema}item_warehouse iw
                        INNER JOIN {h-schema}warehouse_location wl ON wl.company_id = iw.company_id
                            AND wl.id = iw.location_id
                            AND wl.warehouse_id = iw.warehouse_id
                            AND wl.status = 1
                        WHERE iw.item_id = i.id
                          AND iw.company_id = i.company_id
                          AND iw.available > 0
                          AND (-1 IN (:siteIds) OR iw.site_id IN (:siteIds))
                          AND (-1 IN (:warehouseIds) OR iw.warehouse_id IN (:warehouseIds))
                        GROUP BY wl.id
                    ) t
                ) AS location ON TRUE
            WHERE i.company_id = :cid
                AND i.status = 1
                AND (-1 IN (:itemIds) OR i.id IN (:itemIds))
            ORDER BY i.code DESC
            """, nativeQuery = true)
    Stream<ItemWarehouseSuggestResponse> getItemSiteSuggestByIds(
            @Param("cid") Long cid,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("itemIds") Set<Long> itemIds
    );

    @Query(value = """
            SELECT i.id AS id,
               i.pricing_method                                        AS pricingMethod,
               c.account_id                                            AS accountId,
               c.revenue_account                                       AS revenueAccount,
               c.cogs_account                                          AS cogsAccount,
               i.code                                                  AS code,
               i.name                                                  AS name,
               i.unit                                                  AS unit,
               COALESCE(i.use_manual_lot, FALSE)                        AS useManualLot,
               COALESCE(i.lot_managed, FALSE)                           AS lotManaged,
               COALESCE(i.serial_required, FALSE)                       AS serialRequired,
               COALESCE(i.serial_supplier_required, FALSE)              AS serialSupplierRequired,
               i.expiry_managed                                        AS expiryManaged,
               i.expiry_calculation_method                             AS expiryCalculationMethod,
               i.expiry_days                                           AS expiryDays,
               i.expiry_policy_version                                 AS expiryPolicyVersion,
               ct.item_type                                            AS itemType,
               i.max_on_hand                                           AS maxOnHand,
               i.min_on_hand                                           AS minOnHand,
               ARRAY(
                   SELECT e.from_unit
                   FROM {h-schema}item_exchange e
                   WHERE e.company_id = i.company_id
                     AND e.item_id = i.id
                     AND e.from_unit IS NOT NULL
                   UNION
                   SELECT i.unit
               ) AS exchanges,
               JSONB_BUILD_OBJECT('available', warehouse.site)            AS site,
               COALESCE(warehouse.warehouse_availability, '{}'::jsonb) AS warehouses,
               COALESCE(location.location_availability, '{}'::jsonb) AS locations
            FROM {h-schema}item i
                LEFT JOIN {h-schema}category c ON c.id = i.goods_group_id
                LEFT JOIN {h-schema}category ct ON ct.id = i.goods_type_id
                LEFT JOIN LATERAL (
                    SELECT
                        SUM(t.available) AS site,
                        JSONB_OBJECT_AGG(t.location_id, t.available) AS location_availability
                    FROM (
                        SELECT
                            wl.id AS location_id,
                            SUM(iw.available) AS available
                        FROM {h-schema}item_warehouse iw
                        INNER JOIN {h-schema}warehouse_location wl ON wl.company_id = iw.company_id 
                            AND wl.id = iw.location_id
                            AND wl.warehouse_id = iw.warehouse_id
                            AND wl.status = 1
                        WHERE iw.item_id = i.id
                          AND iw.company_id = i.company_id
                          AND iw.available > 0
                          AND iw.location_id IS NOT NULL
                        GROUP BY wl.id
                    ) t
                ) AS location ON TRUE
                LEFT JOIN LATERAL (
                    SELECT
                        SUM(t.available) AS site,
                        JSONB_OBJECT_AGG(t.warehouse_id, t.available) AS warehouse_availability
                    FROM (
                        SELECT
                            w.id AS warehouse_id,
                            SUM(iw.available) AS available
                        FROM {h-schema}item_warehouse iw
                        INNER JOIN {h-schema}warehouse w ON w.company_id = iw.company_id 
                            AND w.id = iw.warehouse_id
                            AND w.status = 1
                        WHERE iw.item_id = i.id
                          AND iw.company_id = i.company_id
                          AND iw.available > 0
                          AND iw.warehouse_id IS NOT NULL
                          AND iw.location_id IS NULL
                        GROUP BY w.id
                    ) t
                ) AS warehouse ON TRUE
            WHERE i.company_id = :cid
                AND i.status = 1
                AND EXISTS (
                    SELECT 1
                    FROM {h-schema}item_warehouse wh
                    WHERE wh.company_id = i.company_id
                      AND wh.item_id = i.id
                      AND wh.available > 0
                      AND (-1 = :siteId OR wh.site_id = :siteId)
                      AND (-1 = :warehouseId OR wh.warehouse_id = :warehouseId)
                )
                AND """ + TRANSLATE_I + """
                AND (-1 IN :itemIds OR i.id IN :itemIds)
            ORDER BY i.code DESC
            """,
            countQuery = """
                    SELECT COUNT(*)
                    FROM {h-schema}item i
                    WHERE i.company_id = :cid
                        AND i.status = 1
                        AND EXISTS (
                            SELECT 1
                            FROM {h-schema}item_warehouse wh
                            WHERE wh.company_id = i.company_id
                              AND wh.item_id = i.id
                              AND wh.available > 0
                              AND (-1 = :siteId OR wh.site_id = :siteId)
                              AND (-1 = :warehouseId OR wh.warehouse_id = :warehouseId)
                        )
                        AND """ + TRANSLATE_I + """
                        AND (-1 IN :itemIds OR i.id IN :itemIds)
                    """, nativeQuery = true)
    Page<ItemWarehouseSuggestResponse> getByWarehouseSuggest(
            @Param("cid") Long cid,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("itemIds") Set<Long> itemIds,
            @Param("keyword") String keyword,
            Pageable pageable);

    @Query(value = """
            SELECT
                i.id                         AS id,
                i.pricing_method             AS pricingMethod,
                c.account_id                 AS accountId,
                c.revenue_account            AS revenueAccount,
                c.cogs_account               AS cogsAccount,
                i.code                       AS code,
                i.name                       AS name,
                i.status AS status,
                i.unit                       AS unit,
                COALESCE(i.use_manual_lot, FALSE) AS useManualLot,
                COALESCE(i.lot_managed, FALSE) AS lotManaged,
                COALESCE(i.serial_required, FALSE) AS serialRequired,
                COALESCE(i.serial_supplier_required, FALSE) AS serialSupplierRequired,
                i.expiry_managed AS expiryManaged,
                i.expiry_calculation_method AS expiryCalculationMethod,
                i.expiry_days AS expiryDays,
                i.expiry_policy_version AS expiryPolicyVersion,
                ct.item_type                 AS itemType,
                c.code                       AS goodsGroupCode,
                i.sku                 AS sku,
                i.description         AS description,
                i.goods_type_id       AS goodsTypeId,
                i.goods_origin_id     AS goodsOriginId,
                i.goods_group_id      AS goodsGroupId,
                i.standard_cost       AS standardCost,
                i.lead_time           AS leadTime,
                i.safety_stock        AS safetyStock,
                i.stock               AS stock,
                i.shelf_life          AS shelfLife,
                i.min_on_hand         AS minOnHand,
                i.max_on_hand         AS maxOnHand,
                i.vendor_id           AS vendorId,
                i.vendor_item_code    AS vendorItemCode,
                i.org_id              AS orgId,
                i.company_id          AS companyId,
                i.create_date         AS createDate,
                i.create_by           AS createBy,
                i.modified_date       AS modifiedDate,
                i.update_by           AS updateBy,
                i.version             AS version,
                ARRAY(
                    SELECT DISTINCT u
                    FROM UNNEST(
                             COALESCE(
                                 ARRAY_AGG(e.from_unit) FILTER (WHERE e.from_unit IS NOT NULL),
                                 ARRAY[]::VARCHAR[]
                             )
                             || ARRAY[i.unit]
                        ) AS t(u)
                )                            AS exchanges
            FROM {h-schema}item i
            LEFT JOIN {h-schema}item_exchange e ON e.company_id = i.company_id 
                AND e.item_id = i.id
            LEFT JOIN {h-schema}category c ON c.id = i.goods_group_id
            LEFT JOIN {h-schema}category ct ON ct.id = i.goods_type_id
            WHERE i.company_id = :companyId
              AND """ + TRANSLATE_I + """
              AND i.status = 1
            GROUP BY i.id, i.pricing_method, c.account_id, c.cogs_account, c.revenue_account, i.code, i.name, i.unit, ct.item_type, c.code,
            i.sku,
            i.description,
            i.goods_type_id,
            i.goods_origin_id,
            i.goods_group_id,
            i.standard_cost,
            i.lead_time,
            i.safety_stock,
            i.stock,
            i.shelf_life,
            i.min_on_hand,
            i.max_on_hand,
            i.vendor_id,
            i.vendor_item_code,
            i.org_id,
            i.company_id,
            i.create_date,
            i.create_by,
            i.modified_date,
            i.update_by,
            i.version,
            i.status,
            i.use_manual_lot,
            i.lot_managed,
            i.serial_required,
            i.serial_supplier_required,
            i.expiry_managed,
            i.expiry_calculation_method,
            i.expiry_days,
            i.expiry_policy_version
            ORDER BY i.code DESC
            """, nativeQuery = true)
    Stream<ItemSuggestResponse> getAll(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword
    );

    @Query(value = "select new com.xdp.md.sdk.dto.ItemDTO(i.id,i.code,i.name,c.code,i.status) " +
            "from Item i " +
            "LEFT JOIN Category c on i.goodsGroupId = c.id " +
            "where i.companyId = :cid")
    List<ItemDTO> getListBaseItem(@Param("cid") Long cid);

    @Query("SELECT i FROM Item i " +
            "LEFT JOIN Category c ON i.goodsGroupId = c.id " +
            "WHERE i.companyId = :cid " +
            "  AND c.code = :goodsGroupCode " +
            "  AND (-1 = :goodsTypeId OR i.goodsTypeId = :goodsTypeId) " +
            "  AND ('#' = :pricingMethod OR i.pricingMethod = :pricingMethod) " +
            "  AND ('#' = :unit OR i.unit = :unit) " +
            "  AND (-1 = :status OR i.status = :status) " +
            "  AND " + TRANSLATE_I)
    Page<Item> findByCompanyIdAndGoodsGroupCode(@Param("cid") Long cid,
                                                @Param("goodsGroupCode") String goodsGroupCode,
                                                @Param("goodsTypeId") Long goodsTypeId,
                                                @Param("pricingMethod") String pricingMethod,
                                                @Param("unit") String unit,
                                                @Param("status") Integer status,
                                                @Param("keyword") String keyword,
                                                Pageable pageable);

    @Transactional(readOnly = true)
    @QueryHints(value = @QueryHint(name = org.hibernate.jpa.QueryHints.HINT_FETCH_SIZE, value = "1000"))
    @Query(value = """
            SELECT 
                i.id                         AS couchId,
                i.id                         AS id,
                i.pricing_method             AS pricingMethod,
                c.account_id                 AS accountId,
                c.revenue_account            AS revenueAccount,
                c.cogs_account               AS cogsAccount,
                i.code                       AS code,
                i.name                       AS name,
                i.unit                       AS unit,
                COALESCE(i.use_manual_lot, FALSE) AS useManualLot,
                COALESCE(i.lot_managed, FALSE) AS lotManaged,
                COALESCE(i.serial_required, FALSE) AS serialRequired,
                COALESCE(i.serial_supplier_required, FALSE) AS serialSupplierRequired,
                i.expiry_managed AS expiryManaged,
                i.expiry_calculation_method AS expiryCalculationMethod,
                i.expiry_days AS expiryDays,
                i.expiry_policy_version AS expiryPolicyVersion,
                ct.item_type                 AS itemType,
                c.code                       AS goodsGroupCode,
                i.status                     AS status,
                ARRAY(
                    SELECT DISTINCT u
                    FROM UNNEST(
                             COALESCE(
                                 ARRAY_AGG(e.from_unit) FILTER (WHERE e.from_unit IS NOT NULL),
                                 ARRAY[]::VARCHAR[]
                             )
                             || ARRAY[i.unit]
                        ) AS t(u)
                )                            AS exchanges
            FROM {h-schema}item i
            LEFT JOIN {h-schema}item_exchange e ON e.company_id = i.company_id 
                AND e.item_id = i.id
            LEFT JOIN {h-schema}category c ON c.id = i.goods_group_id
            LEFT JOIN {h-schema}category ct ON ct.id = i.goods_type_id
            WHERE i.company_id = :cid
            GROUP BY i.id, i.pricing_method, c.account_id, c.cogs_account, c.revenue_account, i.code,
                i.status, i.name, i.unit, i.use_manual_lot, i.lot_managed, i.serial_required,
                i.serial_supplier_required,
                i.expiry_managed,
                i.expiry_calculation_method,
                i.expiry_days,
                i.expiry_policy_version,
                ct.item_type, c.code
            ORDER BY i.code DESC
            """, nativeQuery = true)
    Stream<ItemSuggestResponse> streamAllByCompanyIdForSyncCouchDB(@Param("cid") Long cid);

    @Query(value = """
            SELECT 
                i.id                         AS couchId,
                i.id                         AS id,
                i.pricing_method             AS pricingMethod,
                c.account_id                 AS accountId,
                c.revenue_account            AS revenueAccount,
                c.cogs_account               AS cogsAccount,
                i.code                       AS code,
                i.name                       AS name,
                i.unit                       AS unit,
                COALESCE(i.use_manual_lot, FALSE) AS useManualLot,
                COALESCE(i.lot_managed, FALSE) AS lotManaged,
                COALESCE(i.serial_required, FALSE) AS serialRequired,
                COALESCE(i.serial_supplier_required, FALSE) AS serialSupplierRequired,
                i.expiry_managed AS expiryManaged,
                i.expiry_calculation_method AS expiryCalculationMethod,
                i.expiry_days AS expiryDays,
                i.expiry_policy_version AS expiryPolicyVersion,
                ct.item_type                 AS itemType,
                c.code                       AS goodsGroupCode,
                i.status                     AS status,
                ARRAY(
                    SELECT DISTINCT u
                    FROM UNNEST(
                             COALESCE(
                                 ARRAY_AGG(e.from_unit) FILTER (WHERE e.from_unit IS NOT NULL),
                                 ARRAY[]::VARCHAR[]
                             )
                             || ARRAY[i.unit]
                        ) AS t(u)
                )                            AS exchanges
            FROM {h-schema}item i
            LEFT JOIN {h-schema}item_exchange e ON e.company_id = i.company_id 
                AND e.item_id = i.id
            LEFT JOIN {h-schema}category c ON c.id = i.goods_group_id
            LEFT JOIN {h-schema}category ct ON ct.id = i.goods_type_id
            WHERE i.id = :id
            GROUP BY i.id, i.pricing_method, c.account_id, c.cogs_account, c.revenue_account, i.code,
                i.status, i.name, i.unit, i.use_manual_lot, i.lot_managed, i.serial_required,
                i.serial_supplier_required,
                i.expiry_managed,
                i.expiry_calculation_method,
                i.expiry_days,
                i.expiry_policy_version,
                ct.item_type, c.code
            """, nativeQuery = true)
    Optional<ItemSuggestResponse> getByIdForSyncCouchDB(@Param("id") Long id);

    Long id(Long id);

    List<Item> findAllByIdInAndCompanyId(Set<Long> ids, Long companyId);

    List<Item> findAllByCompanyIdAndIdIn(Long companyId, Set<Long> ids);

    Stream<Item> streamAllByCompanyIdAndIdIn(Long companyId, Set<Long> ids);

    List<Item> findAllByCompanyIdAndCodeIn(Long companyId, Set<String> codes);

    Stream<Item> streamAllByCompanyIdAndCodeIn(Long companyId, Set<String> codes);

    List<Item> findByCompanyId(Long companyId);

    List<Item> findByCompanyIdAndStockTrue(Long companyId);

    /** Cong ty co it nhat 1 NVL/hang hoa (stock=true, dang active) dang dung phuong phap gia von
     * truyen vao khong - dung cho MaterialCostingIntegrationService (gate B3.1 mrp-service): phuong
     * phap gia von gio cau hinh THEO TUNG ITEM, khong con 1 config chung cho ca company nua. */
    boolean existsByCompanyIdAndPricingMethodAndStockTrueAndStatus(Long companyId, String pricingMethod, Integer status);
}
