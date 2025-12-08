package com.xdp.inv.repository;

import com.xdp.inv.dto.response.ItemStatisticResponse;
import com.xdp.inv.dto.response.ItemSuggestResponse;
import com.xdp.inv.dto.response.ItemWarehouseSuggestResponse;
import com.xdp.inv.model.Item;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface ItemRepo extends BaseRepo<Item, Long> {
    Optional<Item> findByCompanyIdAndCode(Long cid, String code);


    @Query("SELECT i " +
            "  FROM Item i where i.companyId= :companyId and i.id = :id")
    Optional<Item> findByCompanyIdAndId(@Param("companyId") Long cid,
                                        @Param("id") Long id);

    @Query("SELECT i FROM Item i where i.companyId= :companyId and (i.id IN :ids) ")
    Stream<Item> findByCompanyIdAndIds(@Param("companyId") Long cid,
                                       @Param("ids") Set<Long> ids);

    @Query("SELECT i.id as id, i.code as code, i.name as name, i.unit as unit FROM Item i where i.companyId= :companyId  and i.status = 1 and i.id in :ids")
    Stream<ItemSuggestResponse> getIdActiveByIds(@Param("companyId") Long cid, @Param("ids") Set<Long> ids);

    @Query("SELECT i FROM Item i where i.companyId= :companyId and i.code in :codes")
    Stream<Item> findItemByCodes(@Param("companyId") Long cid,
                                 @Param("codes") Set<String> codes);

    @Query("""
                SELECT MAX(it.modifiedDate)
                FROM Item it
                WHERE it.companyId = :cid
            """)
    Date getMaxLastModifiedDate(@Param("cid") Long cid);

    @Query("""
            SELECT 
                i.id as id,
                i.code as code,
                i.name as name,
                wh.unit as unit,
                i.pricingMethod as pricingMethod,
                i.companyId as companyId,wh.warehouseId as warehouseId,
                SUM(wh.available) as available
            FROM Item i
                INNER JOIN ItemWarehouse wh ON i.id = wh.itemId 
            WHERE i.companyId = :companyId and i.status =1 and i.id= :itemId AND (-1 = :warehouseId OR wh.warehouseId = :warehouseId)
              AND (LOWER(CONCAT(COALESCE(i.code, ''), COALESCE(i.name, ''))) LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')
            GROUP BY i.id, i.code, i.name, wh.unit, i.pricingMethod,i.companyId,wh.warehouseId
            ORDER BY i.name DESC
            """)
    Page<ItemStatisticResponse> getItemStatistic(@Param("companyId") Long cid,
                                                 @Param("warehouseId") Long warehouseId,
                                                 @Param("itemId") Long itemId,
                                                 @Param("keyword") String keyword, Pageable pageable);


    @Query("""
            SELECT 
                i.id as id,
                i.pricingMethod as pricingMethod,
                i.code as code,
                i.name as name,
                i.unit as unit,
                c.accountId as accountId,
                c.revenueAccount as revenueAccount,
                c.cogsAccount as cogsAccount
                
            FROM Item i
                INNER JOIN ItemWarehouse wh ON i.id = wh.itemId 
                inner join Category  c on c.id=i.goodsGroupId
            WHERE i.companyId = :companyId and i.status =1 AND (-1 = :warehouseId OR wh.warehouseId = :warehouseId)
              AND (LOWER(CONCAT(COALESCE(i.code, ''), COALESCE(i.name, ''))) LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')
            GROUP BY i.id, i.code, i.name, i.pricingMethod,i.companyId,wh.warehouseId
            ORDER BY i.name DESC
            """)
    Page<ItemSuggestResponse> searchItemWarehouse(@Param("companyId") Long cid,
                                                  @Param("warehouseId") Long warehouseId,
                                                  @Param("keyword") String keyword, Pageable pageable);

    @Query("""
            SELECT 
                i.id as id,
                i.pricingMethod as pricingMethod,
                i.code as code,
                i.name as name,
                i.unit as unit
            FROM Item i
                INNER JOIN ItemWarehouse wh ON i.id = wh.itemId 
            WHERE i.companyId = :companyId and i.status =1 AND (-1 = :warehouseId OR wh.warehouseId = :warehouseId)
              AND (LOWER(CONCAT(COALESCE(i.code, ''), COALESCE(i.name, ''))) LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')
            GROUP BY i.id, i.code, i.name, i.pricingMethod,i.companyId,wh.warehouseId
            ORDER BY i.name DESC
            """)
    List<ItemSuggestResponse> searchItemWarehouseNoPage(@Param("companyId") Long cid,
                                                        @Param("warehouseId") Long warehouseId,
                                                        @Param("keyword") String keyword);


    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.ItemDTO(
                     i.id, i.code, i.sku, i.name, i.description, i.unit, i.goodsTypeId,
                     i.goodsOriginId, i.goodsGroupId, c.code, i.goodsPropertyId, i.pricingMethod, i.standardCost, s.lastCost,
                     i.leadTime, i.safetyStock, i.stock, i.shelfLife, i.minOnHand, i.maxOnHand, c.accountId,c.revenueAccount,c.cogsAccount,
                     i.companyId, i.createDate, i.createBy, i.modifiedDate,
                     i.updateBy, i.version, i.status
                 )
            FROM Item i
            inner JOIN Category c ON c.id = i.goodsGroupId
            left join ItemSite s on i.id = s.itemId
                WHERE i.companyId = :companyId
                  AND (
                        LOWER(CONCAT(
                            COALESCE(i.code, ''),
                            COALESCE(i.name, '')
                        )) LIKE CONCAT('%', LOWER(:keyword), '%')
                        OR :keyword = '#'
                      )
                  AND (-1 IN :goodsTypeIds OR i.goodsTypeId IN :goodsTypeIds)
                  AND (-1 IN :goodsGroupIds OR i.goodsGroupId IN :goodsGroupIds)
                  AND (-1 IN :goodsOriginIds OR i.goodsOriginId IN :goodsOriginIds)
                  AND (-1 IN :goodsPropertyIds OR i.goodsPropertyId IN :goodsPropertyIds)
                  AND ('#' IN :pricingMethods OR i.pricingMethod IN :pricingMethods)
                  AND ('#' IN :units OR i.unit IN :units)
                  AND ('#' IN :accountIds OR i.accountId IN :accountIds)
                  AND (-1 = :status OR i.status = :status)
                ORDER BY i.code DESC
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

    @Query("""
             SELECT NEW com.xdp.scm_inv.sdk.dto.ItemDTO(
                    it.id, it.code, it.sku, it.name, it.description, it.unit, it.goodsTypeId,
                    it.goodsOriginId, it.goodsGroupId, c.code, it.goodsPropertyId, it.pricingMethod, it.standardCost,it.lastCost,
                    it.leadTime, it.safetyStock, it.stock, it.shelfLife, it.minOnHand, it.maxOnHand, c.accountId,c.revenueAccount,c.cogsAccount,
                    it.companyId, it.createDate, it.createBy, it.modifiedDate,
                    it.updateBy, it.version, it.status
                )
            FROM Item it
            LEFT JOIN Category c ON c.id = it.goodsGroupId
            WHERE it.companyId = :companyId
              AND (it.status = 1)
            ORDER BY it.createDate DESC
            """)
    List<ItemDTO> getAllItemDTO(@Param("companyId") Long companyId);

    @Query("""
             SELECT NEW com.xdp.scm_inv.sdk.dto.ItemDTO(
                    it.id, it.code, it.sku, it.name, it.description, it.unit, it.goodsTypeId,
                    it.goodsOriginId, it.goodsGroupId, c.code, it.goodsPropertyId, it.pricingMethod, it.standardCost,it.lastCost,
                    it.leadTime, it.safetyStock, it.stock, it.shelfLife, it.minOnHand, it.maxOnHand, c.accountId,c.revenueAccount,c.cogsAccount,
                    it.companyId, it.createDate, it.createBy, it.modifiedDate,
                    it.updateBy, it.version, it.status
                )
            FROM Item it
            LEFT JOIN Category c ON c.id = it.goodsGroupId
            WHERE it.companyId = :companyId
              AND (it.id IN :ids)
              AND (it.status = 1)
            ORDER BY it.createDate DESC
            """)
    Stream<ItemDTO> getItemDTOByIds(
            @Param("companyId") Long companyId,
            @Param("ids") Set<Long> ids
    );

    @Query("""
             SELECT NEW com.xdp.scm_inv.sdk.dto.ItemDTO(
                    it.id, it.code, it.sku, it.name, it.description, it.unit, it.goodsTypeId,
                    it.goodsOriginId, it.goodsGroupId, c.code, it.goodsPropertyId, it.pricingMethod, it.standardCost,it.lastCost,
                    it.leadTime, it.safetyStock, it.stock, it.shelfLife, it.minOnHand, it.maxOnHand, c.accountId,c.revenueAccount,c.cogsAccount,
                    it.companyId, it.createDate, it.createBy, it.modifiedDate,
                    it.updateBy, it.version, it.status
                )
            FROM Item it
            LEFT JOIN Category c ON c.id = it.goodsGroupId
            WHERE it.companyId = :companyId
              AND (it.code IN :codes)
              AND (it.status = 1)
            ORDER BY it.createDate DESC
            """)
    Stream<ItemDTO> getItemDTOByCodes(
            @Param("companyId") Long companyId,
            @Param("codes") Set<String> codes
    );

    @Query(value = """
            SELECT
                i.id                         AS id,
                i.pricing_method             AS pricingMethod,
                c.account_id                 AS accountId,
                c.cogs_account                as cogsAccount,
                c.revenue_account             as revenueAccount,
                i.code                       AS code,
                i.name                       AS name,
                i.unit                       AS unit,
                ARRAY(
                    SELECT DISTINCT u
                    FROM unnest(
                             COALESCE(
                                 ARRAY_AGG(e.from_unit) FILTER (WHERE e.from_unit IS NOT NULL),
                                 ARRAY[]::varchar[]
                             )
                             || ARRAY[i.unit]
                        ) AS t(u)
                )                            AS exchanges
            FROM {h-schema}item i
            Inner join {h-schema}category c on c.id = i.goods_group_id
            Inner join {h-schema}category ct on ct.id = i.goods_type_id
            LEFT JOIN {h-schema}item_exchange e ON e.company_id = i.company_id AND e.item_id = i.id
            WHERE i.company_id = :companyId
              AND (
                    LOWER(CONCAT(COALESCE(i.code, ''), COALESCE(i.name, '')))
                        LIKE CONCAT('%', LOWER(:keyword), '%')
                    OR :keyword = '#'
                  )
              AND i.status = 1
              AND (ct.item_type in :itemTypes or '#' in :itemTypes)
            GROUP BY i.id, i.pricing_method, c.account_id, c.cogs_account ,c.revenue_account , i.code, i.name, i.unit
            ORDER BY i.code DESC
            """,
            countQuery = """
                    SELECT COUNT(*)
                    FROM {h-schema}item i
                    Inner join {h-schema}category c on c.id = i.goods_group_id
                    Inner join {h-schema}category ct on ct.id = i.goods_type_id
                    WHERE i.company_id = :companyId
                      AND (
                            LOWER(CONCAT(COALESCE(i.code, ''), COALESCE(i.name, '')))
                                LIKE CONCAT('%', LOWER(:keyword), '%')
                            OR :keyword = '#'
                          )
                      AND i.status = 1
                      AND (ct.item_type in :itemTypes or '#' in :itemTypes)
                    """,
            nativeQuery = true)
    Page<ItemSuggestResponse> getSuggest(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("itemTypes") Set<String> itemTypes,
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
               i.max_on_hand                                           as maxOnHand,
               i.min_on_hand                                           as minOnHand,
               ARRAY(SELECT DISTINCT u FROM unnest(COALESCE(ARRAY_AGG(e.from_unit) FILTER (WHERE e.from_unit IS NOT NULL),ARRAY []::varchar[])|| ARRAY [i.unit]) AS t(u)) AS exchanges,
               warehouse.site as site, 
               COALESCE(warehouse.warehouse_availability, '{}'::jsonb) AS warehouses
            FROM {h-schema}item_warehouse wh
                
                Inner JOIN {h-schema}item  i ON 
                    wh.company_id = i.company_id AND wh.item_id = i.id and i.status=1 and wh.available > 0
                left join {h-schema}category c on c.id = i.goods_group_id
                LEFT JOIN LATERAL(
                    SELECT sum(iw.available) as site, jsonb_object_agg(iw.warehouse_id, iw.available) AS warehouse_availability
                    FROM {h-schema}item_warehouse iw where iw.item_id=i.id and iw.available>0 ) AS warehouse ON TRUE
                LEFT JOIN {h-schema}item_exchange e ON e.company_id = i.company_id AND e.item_id = i.id
            WHERE wh.company_id = :companyId   and i.status = 1 and site_id= :siteId  
              AND (:keyword = '#' or  LOWER(CONCAT(COALESCE(i.code, ''), COALESCE(i.name, ''))) LIKE CONCAT('%', LOWER(:keyword), '%'))
              AND (-1 in :itemIds or  i.id  in :itemIds )
            GROUP BY i.id,i.max_on_hand,i.min_on_hand, i.pricing_method, c.account_id,c.revenue_account, c.cogs_account , i.code, i.name, i.unit, warehouse.warehouse_availability,warehouse.site
            order by i.code desc
            """,
            countQuery = """
                    SELECT COUNT(*)
                    FROM {h-schema}item_warehouse wh 
                        inner join {h-schema}item  i ON wh.company_id = i.company_id AND wh.item_id = i.id and i.status=1
                    WHERE wh.company_id = :companyId   and i.status = 1 and wh.available>0 and wh.site_id= :siteId 
                      AND (
                            LOWER(CONCAT(COALESCE(i.code, ''), COALESCE(i.name, ''))) 
                                LIKE CONCAT('%', LOWER(:keyword), '%')
                            OR :keyword = '#' 
                          ) and (-1 in :itemIds or  i.id  in :itemIds )
                    """, nativeQuery = true)
    Page<ItemWarehouseSuggestResponse> getItemSiteSuggest(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("itemIds") Set<Long> itemIds,
            @Param("keyword") String keyword,
            Pageable pageable
    );

    @Query(value = """
            SELECT 
                i.id                         AS id,
                i.pricing_method             AS pricingMethod,
                 c.account_id                                            AS accountId,
               c.revenue_account                                       AS revenueAccount,
               c.cogs_account                                          AS cogsAccount,
                i.code                       AS code,
                i.name                       AS name,
                i.unit                       AS unit,
                ARRAY(
                    SELECT DISTINCT u
                    FROM unnest(
                             COALESCE(
                                 ARRAY_AGG(e.from_unit) FILTER (WHERE e.from_unit IS NOT NULL),
                                 ARRAY[]::varchar[]
                             )
                             || ARRAY[i.unit]
                        ) AS t(u)
                )                            AS exchanges
            FROM {h-schema}item i
            LEFT JOIN {h-schema}item_exchange e 
                ON e.company_id = i.company_id 
               AND e.item_id    = i.id
            left join {h-schema}category c on c.id = i.goods_group_id
            WHERE i.company_id = :companyId
              AND (
                    LOWER(CONCAT(COALESCE(i.code, ''), COALESCE(i.name, ''))) 
                        LIKE CONCAT('%', LOWER(:keyword), '%')
                    OR :keyword = '#'
                  )
              AND i.status = 1
            GROUP BY i.id, i.pricing_method, c.account_id, c.cogs_account ,c.revenue_account, i.code, i.name, i.unit
            ORDER BY i.code DESC
            """,
            countQuery = """
                    SELECT COUNT(*)
                    FROM {h-schema}item i
                    WHERE i.company_id = :companyId
                      AND (
                            LOWER(CONCAT(COALESCE(i.code, ''), COALESCE(i.name, ''))) 
                                LIKE CONCAT('%', LOWER(:keyword), '%')
                            OR :keyword = '#'
                          )
                      AND i.status = 1
                    """,
            nativeQuery = true)
    Stream<ItemSuggestResponse> getAll(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword
    );

}