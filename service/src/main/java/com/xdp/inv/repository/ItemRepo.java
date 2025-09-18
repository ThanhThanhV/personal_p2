package com.xdp.inv.repository;

import com.xdp.inv.dto.response.ItemStatisticResponse;
import com.xdp.inv.dto.response.ItemSuggestResponse;
import com.xdp.inv.model.Item;
import com.xdp.lib.repo.BaseRepo;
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
            SELECT 
                i.id as id,
                i.code as code,
                i.name as name,
                wh.unit as unit,
                i.pricingMethod as pricingMethod,
                i.companyId as companyId,wh.warehouseId as warehouseId,
                SUM(wh.available) as available,
                CASE
                    WHEN UPPER(COALESCE(i.pricingMethod,'AVERAGE')) = 'FIFO' THEN (
                        SELECT lm.unitCost
                        FROM LotMaster lm
                        WHERE lm.companyId = i.companyId
                          AND lm.itemId = i.id
                          AND (:warehouseId = -1 OR lm.warehouseId = :warehouseId)
                          AND lm.status = 1
                          AND lm.receiverDate = (
                              SELECT MIN(lm2.receiverDate)
                              FROM LotMaster lm2
                              WHERE lm2.companyId = i.companyId 
                                AND lm2.itemId = i.id 
                                AND (:warehouseId = -1 OR lm2.warehouseId = :warehouseId)
                                AND lm2.status = 1
                          )
                    )
                    ELSE COALESCE(MAX(site.averageCost), 0)
                END as unitCost
            FROM Item i
                INNER JOIN ItemWareHouse wh ON i.id = wh.itemId AND (-1 = :warehouseId OR wh.warehouseId = :warehouseId)
                LEFT JOIN ItemSite site ON i.id = site.itemId AND site.siteId = wh.siteId and wh.unit=site.unit 
            WHERE i.companyId = :companyId and i.status =1 and i.id= :itemId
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
                i.unit as unit
            FROM Item i
                INNER JOIN ItemWareHouse wh ON i.id = wh.itemId 
            WHERE i.companyId = :companyId and i.status =1 AND (-1 = :warehouseId OR wh.warehouseId = :warehouseId)
              AND (LOWER(CONCAT(COALESCE(i.code, ''), COALESCE(i.name, ''))) LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')
            GROUP BY i.id, i.code, i.name, i.pricingMethod,i.companyId,wh.warehouseId
            ORDER BY i.name DESC
            """)
    Page<ItemSuggestResponse> searchItemWarehouse(@Param("companyId") Long cid,
                                                 @Param("warehouseId") Long warehouseId,
                                                 @Param("keyword") String keyword, Pageable pageable);



    @Query("""
            SELECT i FROM Item i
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
                ORDER BY i.createDate DESC
            """)
    Page<Item> findSearch(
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

    @Query("SELECT i.id as id, i.code as code, i.name as name, i.unit as unit,i.accountId as accountId FROM Item i" +
            "    WHERE i.companyId = :companyId " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(i.code, ''), " +
            "               COALESCE(i.name, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND i.status = 1  " +
            "    ORDER BY i.createDate DESC ")
    Page<ItemSuggestResponse> getSuggest(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            Pageable pageable
    );

}