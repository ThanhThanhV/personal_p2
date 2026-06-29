package com.xdp.inv.repository;

import com.xdp.inv.model.ItemSite;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface ItemSiteRepo extends BaseRepo<ItemSite, Long> {

    @Deprecated
    @Query("SELECT itemSite FROM ItemSite itemSite WHERE itemSite.companyId = :companyId AND itemSite.siteId = :siteId AND itemSite.itemId = :itemId")
    Optional<ItemSite> findByCompanyIdAndSiteIdAndItemId(@Param("companyId") Long companyId,
                                                         @Param("siteId") Long siteId,
                                                         @Param("itemId") Long itemId);

    @Query("SELECT itemSite FROM ItemSite itemSite WHERE itemSite.companyId = :companyId AND itemSite.siteCode = :siteCode AND itemSite.itemCode = :itemCode")
    Optional<ItemSite> findByCompanyIdAndSiteCodeAndItemCode(@Param("companyId") Long companyId,
                                                             @Param("siteCode") String siteCode,
                                                             @Param("itemCode") String itemCode);

    @Deprecated
    @Query("SELECT itemSite FROM ItemSite itemSite WHERE itemSite.companyId = :companyId AND itemSite.siteId = :siteId AND itemSite.itemId = :itemId AND itemSite.unit = :unit")
    Optional<ItemSite> findByCompanyIdAndSiteIdAndItemIdAndUnit(@Param("companyId") Long companyId,
                                                                @Param("siteId") Long siteId,
                                                                @Param("itemId") Long itemId,
                                                                @Param("unit") String unit);

    @Query("SELECT itemSite FROM ItemSite itemSite WHERE itemSite.companyId = :companyId AND itemSite.siteCode = :siteCode AND itemSite.itemCode = :itemCode AND itemSite.unit = :unit")
    Optional<ItemSite> findByCompanyIdAndSiteCodeAndItemCodeAndUnit(@Param("companyId") Long companyId,
                                                                    @Param("siteCode") String siteCode,
                                                                    @Param("itemCode") String itemCode,
                                                                    @Param("unit") String unit);

    @Deprecated
    @Query("SELECT itemSite FROM ItemSite itemSite WHERE itemSite.companyId = :companyId AND itemSite.siteId = :siteId")
    List<ItemSite> findByCompanyIdAndSiteId(@Param("companyId") Long companyId, @Param("siteId") Long siteId);

    @Query("SELECT itemSite FROM ItemSite itemSite WHERE itemSite.companyId = :companyId AND itemSite.siteCode = :siteCode")
    List<ItemSite> findByCompanyIdAndSiteCode(@Param("companyId") Long companyId, @Param("siteCode") String siteCode);

    @Query("""
            SELECT is
            FROM ItemSite is
            WHERE is.companyId = :cid
              AND (-1 IN :siteIds OR is.siteId IN :siteIds)
              AND (is.itemId IN :itemIds)
              AND is.status = 1
            """)
    Stream<ItemSite> getItemSitesBy(
            @Param("cid") Long cid,
            @Param("siteIds") Set<Long> siteIds,
            @Param("itemIds") Set<Long> itemIds
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemSiteDTO(
                    is.id, is.siteId, is.itemId, is.type, is.unit,
                    is.available, is.lastCost, is.averageCost, is.standardCost, is.unitCost, is.description,
                    is.companyId, is.createDate, is.createBy, is.modifiedDate,
                    is.updateBy, is.version, is.status,
                    i.name, i.code, i.goodsGroupId, i.goodsTypeId
                )
            FROM ItemSite is
            LEFT JOIN Item i ON i.id = is.itemId AND i.companyId = is.companyId
            WHERE is.companyId   = :companyId
              AND (-1 IN :siteIds       OR is.siteId       IN :siteIds)
              AND (-1 IN :itemIds       OR is.itemId       IN :itemIds)
              AND ('#' IN :itemCodes    OR i.code     IN :itemCodes)
              AND (-1 IN :goodsGroupIds OR i.goodsGroupId  IN :goodsGroupIds)
              AND (-1 IN :goodsTypeIds  OR i.goodsTypeId   IN :goodsTypeIds)
              AND is.status = 1
            """)
    Stream<ItemSiteDTO> getItemSiteDTOsBy(
            @Param("companyId") Long companyId,
            @Param("siteIds") Set<Long> siteIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("goodsGroupIds") Set<Long> goodsGroupIds,
            @Param("goodsTypeIds") Set<Long> goodsTypeIds
    );

}
