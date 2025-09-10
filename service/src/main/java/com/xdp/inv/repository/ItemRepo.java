package com.xdp.inv.repository;

import com.xdp.inv.dto.response.ItemSuggestResponse;
import com.xdp.inv.model.Item;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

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

    @Query("SELECT i.id as id, i.code as code, i.name as name, i.unit as unit FROM Item i where i.companyId= :companyId  and i.status = 1 and i.id in :ids")
    Stream<ItemSuggestResponse> getIdActiveByIds(@Param("companyId") Long cid, @Param("ids") Set<Long> ids);

    @Query("SELECT i FROM Item i where i.companyId= :companyId and i.code in :codes")
    Stream<Item> findItemByCodes(@Param("companyId") Long cid,
                                 @Param("codes") Set<String> codes);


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

    @Query("SELECT i.id as id, i.code as code, i.name as name, i.unit as unit FROM Item i" +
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